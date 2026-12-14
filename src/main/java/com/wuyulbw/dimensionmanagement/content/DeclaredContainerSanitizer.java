package com.wuyulbw.dimensionmanagement.content;

import com.mojang.logging.LogUtils;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.wuyulbw.dimensionmanagement.quarantine.QuarantineStore;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import org.slf4j.Logger;

/**
 * 声明式存储容器深扫。
 *
 * <p>当维度 content.storage_scan 把某个物品、方块或实体 ID 声明为存储容器，
 * 这里把它的 NBT 整体读出来，凡是形状像 ItemStack 的节点都交给内容策略检查。
 * 命中违禁内容的物品提取进暂存区，然后从 NBT 删除；其余节点原样保留。
 *
 * <p>NBT 遍历只有节点预算没有深度限制，防止把物品藏在很深的复合结构里。
 * 物品嵌套仍然限制 12 层，超过就把整件放进暂存区。
 * 只认 id + count + components 形状的节点，模组自定义包装格式扫不到。
 */
public final class DeclaredContainerSanitizer {
    private static final Logger LOGGER = LogUtils.getLogger();
    // 正常方块实体 NBT 通常几百到几千个标签，5 万足够大机器，超了说明结构异常
    private static final int NODE_BUDGET = 50_000;

    public record Result(int removed, boolean changed) {
        static final Result NONE = new Result(0, false);
    }

    public record ItemResult(ItemStack stack, int removed) {
    }

    private record Scan(boolean changed, int removed, boolean exhausted) {
        static final Scan NONE = new Scan(false, 0, false);
    }

    private record ItemNode(boolean remove, Tag replacement, int removed) {
    }

    private static final class Budget {
        private int remaining = NODE_BUDGET;
        private boolean exhausted;

        boolean consume() {
            if (remaining <= 0) {
                exhausted = true;
                return false;
            }
            remaining--;
            return true;
        }
    }

    private DeclaredContainerSanitizer() {
    }

    // 物品自带容器（背包等）：组件 patch 编解码，回写只动组件，不碰模组自定义字段
    public static ItemResult sanitizeItemComponents(
            ServerLevel level,
            ServerPlayer owner,
            ItemStack stack,
            ContentPolicyService policy,
            QuarantineStore store,
            String reason,
            boolean playerOwned,
            int depth,
            NestedItemSanitizer.QuarantineSink sink
    ) {
        if (stack.isEmpty()) {
            return new ItemResult(stack, 0);
        }
        Identifier itemId = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (itemId == null || !policy.isDeclaredStorage(level, itemId)) {
            return new ItemResult(stack, 0);
        }
        if (depth <= 0) {
            sink.accept(stack.copy());
            return new ItemResult(ItemStack.EMPTY, 1);
        }
        RegistryOps<Tag> ops = RegistryOps.create(NbtOps.INSTANCE, level.registryAccess());
        Tag encoded = DataComponentPatch.CODEC.encodeStart(ops, stack.getComponentsPatch()).result().orElse(null);
        if (!(encoded instanceof CompoundTag patchTag)) {
            return new ItemResult(stack, 0);
        }
        // 回写成功前只暂存条目，避免解码失败时物品同时留在原处和暂存区
        List<ItemStack> pending = new ArrayList<>();
        Scan scan = scanCompound(
                ops, level, owner, patchTag, policy, store, reason, playerOwned,
                new Budget(), depth - 1, pending::add
        );
        if (scan.exhausted()) {
            // 没扫完就不能信任，整件入仓，已提取的条目随之作废避免重复
            LOGGER.warn("声明为存储容器的物品 {} NBT 超过预算，整件进暂存", itemId);
            sink.accept(stack.copy());
            return new ItemResult(ItemStack.EMPTY, scan.removed() + 1);
        }
        if (!scan.changed()) {
            return new ItemResult(stack, 0);
        }
        DataComponentPatch patch = DataComponentPatch.CODEC.parse(ops, patchTag).result().orElse(null);
        if (patch == null) {
            LOGGER.warn("声明为存储容器的物品 {} 组件回读失败，保留原样", itemId);
            return new ItemResult(stack, 0);
        }
        // 用默认组件的新物品套修改后的 patch，删掉的组件才真的会消失
        ItemStack result = new ItemStack(stack.getItem(), stack.getCount());
        result.applyComponents(patch);
        pending.forEach(sink::accept);
        return new ItemResult(result, scan.removed());
    }

    public static Result sanitizeBlockEntity(
            ServerLevel level,
            BlockEntity blockEntity,
            ContentPolicyService policy,
            QuarantineStore store,
            String reason
    ) {
        Identifier blockId = BuiltInRegistries.BLOCK.getKey(blockEntity.getBlockState().getBlock());
        if (blockId == null || !policy.isDeclaredStorage(level, blockId)) {
            return Result.NONE;
        }
        CompoundTag tag;
        try {
            tag = blockEntity.saveWithFullMetadata(level.registryAccess());
        } catch (RuntimeException exception) {
            LOGGER.warn("读取声明的存储方块 {} 的 NBT 失败: {}", blockId, exception.getMessage());
            return Result.NONE;
        }
        CompoundTag original = tag.copy();
        RegistryOps<Tag> ops = RegistryOps.create(NbtOps.INSTANCE, level.registryAccess());
        List<ItemStack> pending = new ArrayList<>();
        Scan scan = scanCompound(
                ops, level, null, tag, policy, store, reason, false,
                new Budget(), NestedItemSanitizer.MAX_DEPTH, pending::add
        );
        if (scan.exhausted()) {
            LOGGER.warn("声明的存储方块 {} NBT 超过预算，只处理了已扫到的部分", blockId);
        }
        if (!scan.changed()) {
            return Result.NONE;
        }
        try {
            blockEntity.loadWithComponents(
                    TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), tag)
            );
            blockEntity.setChanged();
            var state = blockEntity.getBlockState();
            level.sendBlockUpdated(blockEntity.getBlockPos(), state, state, 3);
        } catch (RuntimeException exception) {
            LOGGER.warn("声明的存储方块 {} 回写 NBT 失败，回滚原数据: {}", blockId, exception.getMessage());
            try {
                blockEntity.loadWithComponents(
                        TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), original)
                );
            } catch (RuntimeException rollback) {
                LOGGER.error("存储方块 {} 回滚也失败，数据可能已被改动", blockId, rollback);
            }
            return Result.NONE;
        }
        pending.forEach(stack -> store.quarantineSystem(level.dimension().identifier(), stack, reason));
        return new Result(scan.removed(), true);
    }

    public static Result sanitizeEntityNbt(
            ServerLevel level,
            Entity entity,
            ContentPolicyService policy,
            QuarantineStore store,
            String reason
    ) {
        Identifier typeId = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
        if (typeId == null || !policy.isDeclaredStorage(level, typeId)) {
            return Result.NONE;
        }
        CompoundTag tag;
        try {
            TagValueOutput output = TagValueOutput.createWithContext(
                    ProblemReporter.DISCARDING,
                    level.registryAccess()
            );
            entity.saveWithoutId(output);
            tag = output.buildResult();
        } catch (RuntimeException exception) {
            LOGGER.warn("读取声明的存储实体 {} 的 NBT 失败: {}", typeId, exception.getMessage());
            return Result.NONE;
        }
        CompoundTag original = tag.copy();
        RegistryOps<Tag> ops = RegistryOps.create(NbtOps.INSTANCE, level.registryAccess());
        List<ItemStack> pending = new ArrayList<>();
        Scan scan = scanCompound(
                ops, level, null, tag, policy, store, reason, false,
                new Budget(), NestedItemSanitizer.MAX_DEPTH, pending::add
        );
        if (scan.exhausted()) {
            LOGGER.warn("声明的存储实体 {} NBT 超过预算，只处理了已扫到的部分", typeId);
        }
        if (!scan.changed()) {
            return Result.NONE;
        }
        try {
            entity.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), tag));
        } catch (RuntimeException exception) {
            LOGGER.warn("声明的存储实体 {} 回写 NBT 失败，回滚原数据: {}", typeId, exception.getMessage());
            try {
                entity.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), original));
            } catch (RuntimeException rollback) {
                LOGGER.error("存储实体 {} 回滚也失败，数据可能已被改动", typeId, rollback);
            }
            return Result.NONE;
        }
        pending.forEach(stack -> store.quarantineSystem(level.dimension().identifier(), stack, reason));
        return new Result(scan.removed(), true);
    }

    private static Scan scanCompound(
            DynamicOps<Tag> ops,
            ServerLevel level,
            ServerPlayer owner,
            CompoundTag compound,
            ContentPolicyService policy,
            QuarantineStore store,
            String reason,
            boolean playerOwned,
            Budget budget,
            int itemDepth,
            NestedItemSanitizer.QuarantineSink sink
    ) {
        boolean changed = false;
        int removed = 0;
        for (String key : List.copyOf(compound.keySet())) {
            if (!budget.consume()) {
                return new Scan(changed, removed, true);
            }
            Tag child = compound.get(key);
            if (child == null) {
                continue;
            }
            if (child instanceof CompoundTag childCompound) {
                ItemNode node = processItemNode(
                        ops, level, owner, childCompound, policy, store, reason, playerOwned, itemDepth, sink
                );
                if (node != null) {
                    if (node.remove()) {
                        compound.remove(key);
                        changed = true;
                        removed += node.removed();
                    } else if (node.replacement() != null) {
                        compound.put(key, node.replacement());
                        changed = true;
                        removed += node.removed();
                    }
                    continue;
                }
                Scan nested = scanCompound(
                        ops, level, owner, childCompound, policy, store, reason, playerOwned,
                        budget, itemDepth, sink
                );
                changed |= nested.changed();
                removed += nested.removed();
                if (nested.exhausted()) {
                    return new Scan(changed, removed, true);
                }
            } else if (child instanceof ListTag childList) {
                Scan nested = scanList(
                        ops, level, owner, childList, policy, store, reason, playerOwned,
                        budget, itemDepth, sink
                );
                changed |= nested.changed();
                removed += nested.removed();
                if (nested.exhausted()) {
                    return new Scan(changed, removed, true);
                }
            }
        }
        return new Scan(changed, removed, false);
    }

    private static Scan scanList(
            DynamicOps<Tag> ops,
            ServerLevel level,
            ServerPlayer owner,
            ListTag list,
            ContentPolicyService policy,
            QuarantineStore store,
            String reason,
            boolean playerOwned,
            Budget budget,
            int itemDepth,
            NestedItemSanitizer.QuarantineSink sink
    ) {
        boolean changed = false;
        int removed = 0;
        // 倒序遍历，删除元素不影响后面的下标
        for (int index = list.size() - 1; index >= 0; index--) {
            if (!budget.consume()) {
                return new Scan(changed, removed, true);
            }
            Tag element = list.get(index);
            if (element instanceof CompoundTag elementCompound) {
                ItemNode node = processItemNode(
                        ops, level, owner, elementCompound, policy, store, reason, playerOwned, itemDepth, sink
                );
                if (node != null) {
                    if (node.remove()) {
                        list.remove(index);
                        changed = true;
                        removed += node.removed();
                    } else if (node.replacement() != null) {
                        list.set(index, node.replacement());
                        changed = true;
                        removed += node.removed();
                    }
                    continue;
                }
                Scan nested = scanCompound(
                        ops, level, owner, elementCompound, policy, store, reason, playerOwned,
                        budget, itemDepth, sink
                );
                changed |= nested.changed();
                removed += nested.removed();
                if (nested.exhausted()) {
                    return new Scan(changed, removed, true);
                }
            } else if (element instanceof ListTag elementList) {
                Scan nested = scanList(
                        ops, level, owner, elementList, policy, store, reason, playerOwned,
                        budget, itemDepth, sink
                );
                changed |= nested.changed();
                removed += nested.removed();
                if (nested.exhausted()) {
                    return new Scan(changed, removed, true);
                }
            }
        }
        return new Scan(changed, removed, false);
    }

    // 返回 null 表示这个节点不是物品，交给调用方继续往下递归
    private static ItemNode processItemNode(
            DynamicOps<Tag> ops,
            ServerLevel level,
            ServerPlayer owner,
            CompoundTag node,
            ContentPolicyService policy,
            QuarantineStore store,
            String reason,
            boolean playerOwned,
            int itemDepth,
            NestedItemSanitizer.QuarantineSink sink
    ) {
        ItemStack parsed = parseItem(ops, node);
        if (parsed == null) {
            return null;
        }
        Identifier itemId = BuiltInRegistries.ITEM.getKey(parsed.getItem());
        if (itemId == null) {
            return null;
        }
        if (!policy.isAllowed(level, itemId, ContentPolicyService.CATEGORY_ITEMS)) {
            sink.accept(parsed.copy());
            return new ItemNode(true, null, 1);
        }
        if (itemDepth <= 0) {
            // 嵌套超过上限的整件视为不可信，不再递归
            sink.accept(parsed.copy());
            return new ItemNode(true, null, 1);
        }
        // 先攒在本节点里，回写失败就整批丢弃，避免物品留在原处又被入仓
        List<ItemStack> local = new ArrayList<>();
        NestedItemSanitizer.Result nested = NestedItemSanitizer.sanitizeStack(
                level, owner, parsed, policy, store, reason, playerOwned, itemDepth, local::add
        );
        if (nested.removed() == 0 || ItemStack.matches(nested.stack(), parsed)) {
            return new ItemNode(false, null, 0);
        }
        if (nested.stack().isEmpty()) {
            local.forEach(sink::accept);
            return new ItemNode(true, null, nested.removed());
        }
        Tag replacement = ItemStack.CODEC.encodeStart(ops, nested.stack()).result().orElse(null);
        if (replacement == null) {
            LOGGER.warn("声明的存储容器里物品 {} 回写失败，保留原样", itemId);
            return new ItemNode(false, null, 0);
        }
        local.forEach(sink::accept);
        return new ItemNode(false, replacement, nested.removed());
    }

    // id/count 是原版物品编码的必需字段，靠它避免把方块实体根节点误当物品
    private static ItemStack parseItem(DynamicOps<Tag> ops, CompoundTag node) {
        Tag id = node.get("id");
        if (id == null || id.getId() != Tag.TAG_STRING) {
            return null;
        }
        Tag count = node.get("count");
        if (count == null || count.getId() != Tag.TAG_INT) {
            return null;
        }
        DataResult<ItemStack> parsed = ItemStack.CODEC.parse(ops, node);
        ItemStack stack = parsed.result().orElse(null);
        return stack == null || stack.isEmpty() ? null : stack;
    }
}
