package com.wuyulbw.dimensionmanagement.content;

import com.wuyulbw.dimensionmanagement.quarantine.QuarantineStore;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ChargedProjectiles;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.access.ItemAccess;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.item.ItemUtil;
import net.neoforged.neoforge.transfer.transaction.Transaction;

public final class NestedItemSanitizer {
    public static final int MAX_DEPTH = 12; // 模组容器可能套多层，留 12 层够用

    private NestedItemSanitizer() {
    }

    public record Result(ItemStack stack, int removed) {
    }

    // 入仓副作用延迟投递，用来把"计算要清什么"和"真正写暂存区"拆开
    @FunctionalInterface
    interface QuarantineSink {
        void accept(ItemStack stack);
    }

    public static Result sanitizeStack(
            ServerLevel level,
            ServerPlayer owner,
            ItemStack stack,
            ContentPolicyService policy,
            QuarantineStore store,
            String reason,
            boolean playerOwned,
            int depth
    ) {
        return sanitizeStack(
                level, owner, stack, policy, store, reason, playerOwned, depth,
                immediateSink(level, owner, store, reason, playerOwned)
        );
    }

    static Result sanitizeStack(
            ServerLevel level,
            ServerPlayer owner,
            ItemStack stack,
            ContentPolicyService policy,
            QuarantineStore store,
            String reason,
            boolean playerOwned,
            int depth,
            QuarantineSink sink
    ) {
        if (stack.isEmpty()) {
            return new Result(ItemStack.EMPTY, 0);
        }
        Identifier id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (id != null && !policy.isAllowed(level, id, ContentPolicyService.CATEGORY_ITEMS)) {
            sink.accept(stack.copy());
            return new Result(ItemStack.EMPTY, 1);
        }
        if (depth <= 0) {
            // 超过深度上限的整件视为不可信，直接进暂存，避免更深层藏违禁品
            sink.accept(stack.copy());
            return new Result(ItemStack.EMPTY, 1);
        }

        ItemStack result = stack.copy();
        int removed = sanitizeContainerComponent(
                level, owner, result, policy, store, reason, playerOwned, depth, sink
        );
        removed += sanitizeBundleComponent(
                level, owner, result, policy, store, reason, playerOwned, depth, sink
        );
        removed += sanitizeChargedProjectiles(
                level, owner, result, policy, store, reason, playerOwned, depth, sink
        );
        removed += sanitizeItemCapability(
                level, owner, result, policy, store, reason, playerOwned, depth, sink
        );
        Identifier itemId = BuiltInRegistries.ITEM.getKey(result.getItem());
        if (itemId != null && policy.isDeclaredStorage(level, itemId)) {
            // 声明为存储容器的物品按组件 NBT 再扫一遍，覆盖模组自己的容器组件
            DeclaredContainerSanitizer.ItemResult declared = DeclaredContainerSanitizer.sanitizeItemComponents(
                    level, owner, result, policy, store, reason, playerOwned, depth, sink
            );
            result = declared.stack();
            removed += declared.removed();
        }
        return new Result(result, removed);
    }

    public static int sanitizeContainer(
            ServerLevel level,
            ServerPlayer owner,
            Container container,
            ContentPolicyService policy,
            QuarantineStore store,
            String reason,
            boolean playerOwned
    ) {
        int removed = 0;
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            ItemStack original = container.getItem(slot);
            if (original.isEmpty()) {
                continue;
            }
            Result result = sanitizeStack(
                    level, owner, original, policy, store, reason, playerOwned, MAX_DEPTH
            );
            if (result.stack().isEmpty()) {
                container.setItem(slot, ItemStack.EMPTY);
                container.setChanged();
                removed += result.removed();
            } else if (!ItemStack.matches(result.stack(), original)) {
                container.setItem(slot, result.stack());
                container.setChanged();
                removed += result.removed();
            }
        }
        return removed;
    }

    public static int sanitizeEntity(
            ServerLevel level,
            Entity entity,
            ContentPolicyService policy,
            QuarantineStore store,
            String reason
    ) {
        int removed = 0;
        // 展示框不是容器 也不走物品能力 单独扫它挂的物品
        if (entity instanceof ItemFrame frame) {
            ItemStack held = frame.getItem();
            if (!held.isEmpty()) {
                Result result = sanitizeStack(
                        level, null, held, policy, store, reason, false, MAX_DEPTH
                );
                if (result.removed() > 0) {
                    frame.setItem(result.stack().isEmpty() ? ItemStack.EMPTY : result.stack(), false);
                    removed += result.removed();
                }
            }
        }
        // 盔甲架装备不一定有物品能力 逐个槽位扫
        if (entity instanceof ArmorStand stand) {
            for (EquipmentSlot slot : EquipmentSlot.values()) {
                ItemStack held = stand.getItemBySlot(slot);
                if (held.isEmpty()) {
                    continue;
                }
                Result result = sanitizeStack(
                        level, null, held, policy, store, reason, false, MAX_DEPTH
                );
                if (result.removed() > 0) {
                    stand.setItemSlot(slot, result.stack(), false);
                    removed += result.removed();
                }
            }
        }
        if (entity instanceof Container container) {
            removed += sanitizeContainer(level, null, container, policy, store, reason, false);
        }
        var handler = entity.getCapability(Capabilities.Item.ENTITY);
        if (handler != null) {
            removed += sanitizeHandler(level, handler, policy, store, reason);
        }
        var automationHandler = entity.getCapability(Capabilities.Item.ENTITY_AUTOMATION, null);
        if (automationHandler != null) {
            removed += sanitizeHandler(level, automationHandler, policy, store, reason);
        }
        // 声明为存储实体的类型按整体 NBT 深扫，覆盖不走 Container 或能力的自定义存储
        removed += DeclaredContainerSanitizer.sanitizeEntityNbt(
                level, entity, policy, store, reason
        ).removed();
        return removed;
    }

    public static int sanitizeItemEntity(
            ServerLevel level,
            ItemEntity entity,
            ContentPolicyService policy,
            QuarantineStore store,
            String reason
    ) {
        ItemStack stack = entity.getItem();
        if (stack.isEmpty()) {
            return 0;
        }
        Result result = sanitizeStack(level, null, stack, policy, store, reason, false, MAX_DEPTH);
        if (result.stack().isEmpty()) {
            entity.discard();
            return result.removed();
        }
        if (!ItemStack.matches(result.stack(), stack)) {
            entity.setItem(result.stack());
        }
        return result.removed();
    }

    public static int sanitizeHandler(
            ServerLevel level,
            net.neoforged.neoforge.transfer.ResourceHandler<ItemResource> handler,
            ContentPolicyService policy,
            QuarantineStore store,
            String reason
    ) {
        QuarantineSink sink = immediateSink(level, null, store, reason, false);
        int removed = 0;
        for (int slot = 0; slot < handler.size(); slot++) {
            removed += sanitizeHandlerSlot(
                    level,
                    null,
                    handler,
                    slot,
                    policy,
                    store,
                    reason,
                    false,
                    MAX_DEPTH,
                    sink
            );
        }
        return removed;
    }

    private static int sanitizeItemCapability(
            ServerLevel level,
            ServerPlayer owner,
            ItemStack stack,
            ContentPolicyService policy,
            QuarantineStore store,
            String reason,
            boolean playerOwned,
            int depth,
            QuarantineSink sink
    ) {
        if (stack.isEmpty() || depth <= 0) {
            return 0;
        }
        ResourceHandler<ItemResource> handler = stack.getCapability(
                Capabilities.Item.ITEM,
                ItemAccess.forStack(stack)
        );
        if (handler == null) {
            return 0;
        }
        int removed = 0;
        for (int slot = 0; slot < handler.size(); slot++) {
            removed += sanitizeHandlerSlot(
                    level,
                    owner,
                    handler,
                    slot,
                    policy,
                    store,
                    reason,
                    playerOwned,
                    depth - 1,
                    sink
            );
        }
        return removed;
    }

    private static int sanitizeHandlerSlot(
            ServerLevel level,
            ServerPlayer owner,
            ResourceHandler<ItemResource> handler,
            int slot,
            ContentPolicyService policy,
            QuarantineStore store,
            String reason,
            boolean playerOwned,
            int depth,
            QuarantineSink sink
    ) {
        ItemStack nested = ItemUtil.getStack(handler, slot);
        if (nested.isEmpty()) {
            return 0;
        }
        // 先无副作用计算要清什么，提取成功后才把条目投递给暂存区，避免提取失败时重复入仓
        List<ItemStack> pending = new ArrayList<>();
        Result result = sanitizeStack(
                level, owner, nested, policy, store, reason, playerOwned, depth, pending::add
        );
        if (result.removed() == 0) {
            return 0;
        }
        ItemResource resource = ItemResource.of(nested);
        try (Transaction transaction = Transaction.openRoot()) {
            int extracted = handler.extract(slot, resource, nested.getCount(), transaction);
            if (extracted != nested.getCount()) {
                // 提取不完整：直接放弃，关闭事务自动回滚，不写暂存区，下一次再试
                return 0;
            }
            if (!result.stack().isEmpty()) {
                pending.add(result.stack());
            }
            for (ItemStack stack : pending) {
                sink.accept(stack);
            }
            transaction.commit();
        }
        return Math.max(1, result.removed());
    }

    private static int sanitizeContainerComponent(
            ServerLevel level,
            ServerPlayer owner,
            ItemStack stack,
            ContentPolicyService policy,
            QuarantineStore store,
            String reason,
            boolean playerOwned,
            int depth,
            QuarantineSink sink
    ) {
        ItemContainerContents contents = stack.get(DataComponents.CONTAINER);
        if (contents == null) {
            return 0;
        }
        List<ItemStack> items = contents.allItemsCopyStream()
                .collect(Collectors.toCollection(ArrayList::new));
        int removed = 0;
        boolean changed = false;
        for (int index = 0; index < items.size(); index++) {
            ItemStack nested = items.get(index);
            if (nested.isEmpty()) {
                continue;
            }
            Result result = sanitizeStack(
                    level, owner, nested, policy, store, reason, playerOwned, depth - 1, sink
            );
            if (result.stack().isEmpty()) {
                items.set(index, ItemStack.EMPTY);
                removed += result.removed();
                changed = true;
            } else if (!ItemStack.matches(result.stack(), nested)) {
                items.set(index, result.stack());
                removed += result.removed();
                changed = true;
            }
        }
        if (changed) {
            stack.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(items));
        }
        return removed;
    }

    private static int sanitizeBundleComponent(
            ServerLevel level,
            ServerPlayer owner,
            ItemStack stack,
            ContentPolicyService policy,
            QuarantineStore store,
            String reason,
            boolean playerOwned,
            int depth,
            QuarantineSink sink
    ) {
        BundleContents bundle = stack.get(DataComponents.BUNDLE_CONTENTS);
        if (bundle == null) {
            return 0;
        }
        List<ItemStack> items = bundle.itemCopyStream().collect(Collectors.toCollection(ArrayList::new));
        List<ItemStackTemplate> kept = new ArrayList<>();
        int removed = 0;
        boolean changed = false;
        for (ItemStack nested : items) {
            Result result = sanitizeStack(
                    level, owner, nested, policy, store, reason, playerOwned, depth - 1, sink
            );
            if (result.stack().isEmpty()) {
                removed += result.removed();
                changed = true;
                continue;
            }
            if (!ItemStack.matches(result.stack(), nested)) {
                changed = true;
                removed += result.removed();
            }
            kept.add(ItemStackTemplate.fromNonEmptyStack(result.stack()));
        }
        if (changed) {
            stack.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(kept));
        }
        return removed;
    }

    // 弩的已装填弹药是独立组件，不扫就能夹带违禁投射物
    private static int sanitizeChargedProjectiles(
            ServerLevel level,
            ServerPlayer owner,
            ItemStack stack,
            ContentPolicyService policy,
            QuarantineStore store,
            String reason,
            boolean playerOwned,
            int depth,
            QuarantineSink sink
    ) {
        ChargedProjectiles projectiles = stack.get(DataComponents.CHARGED_PROJECTILES);
        if (projectiles == null || projectiles.isEmpty()) {
            return 0;
        }
        List<ItemStack> items = projectiles.itemCopies();
        List<ItemStack> kept = new ArrayList<>();
        int removed = 0;
        boolean changed = false;
        for (ItemStack nested : items) {
            Result result = sanitizeStack(
                    level, owner, nested, policy, store, reason, playerOwned, depth - 1, sink
            );
            if (result.stack().isEmpty()) {
                removed += result.removed();
                changed = true;
                continue;
            }
            if (!ItemStack.matches(result.stack(), nested)) {
                changed = true;
                removed += result.removed();
            }
            kept.add(result.stack());
        }
        if (changed) {
            if (kept.isEmpty()) {
                stack.remove(DataComponents.CHARGED_PROJECTILES);
            } else {
                stack.set(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.ofNonEmpty(kept));
            }
        }
        return removed;
    }

    private static QuarantineSink immediateSink(
            ServerLevel level,
            ServerPlayer owner,
            QuarantineStore store,
            String reason,
            boolean playerOwned
    ) {
        return stack -> quarantine(level, owner, store, stack, reason, playerOwned);
    }

    private static void quarantine(
            ServerLevel level,
            ServerPlayer owner,
            QuarantineStore store,
            ItemStack stack,
            String reason,
            boolean playerOwned
    ) {
        if (playerOwned && owner != null) {
            store.quarantine(owner, level.dimension().identifier(), stack, reason);
        } else {
            store.quarantineSystem(level.dimension().identifier(), stack, reason);
        }
    }
}
