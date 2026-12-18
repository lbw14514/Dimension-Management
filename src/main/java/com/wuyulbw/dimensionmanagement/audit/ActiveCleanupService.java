package com.wuyulbw.dimensionmanagement.audit;

import com.mojang.logging.LogUtils;
import com.google.gson.JsonElement;
import com.wuyulbw.dimensionmanagement.config.ConfigService;
import com.wuyulbw.dimensionmanagement.config.DimensionConfig;
import com.wuyulbw.dimensionmanagement.content.ContentPolicyService;
import com.wuyulbw.dimensionmanagement.content.DeclaredContainerSanitizer;
import com.wuyulbw.dimensionmanagement.content.NestedItemSanitizer;
import com.wuyulbw.dimensionmanagement.quarantine.QuarantineStore;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.energy.EnergyHandler;
import net.neoforged.neoforge.transfer.fluid.FluidResource;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.item.ItemUtil;
import net.neoforged.neoforge.transfer.transaction.Transaction;
import org.slf4j.Logger;

public final class ActiveCleanupService {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int MAX_QUEUE = 512;
    private static final int MAX_SECTIONS_PER_TICK = 8;
    private static final int MAX_BLOCK_CHECKS_PER_TICK = 4096;
    // keep 模式也要限流，否则一次加载 512 区块会在同一 tick 全扫完卡服
    private static final int MAX_CHUNKS_PER_TICK = MAX_SECTIONS_PER_TICK;

    private final ConfigService configService;
    private final ContentPolicyService policy;
    private final ArrayDeque<ChunkTask> queue = new ArrayDeque<>();
    private final Set<ChunkKey> enqueued = new HashSet<>();

    public ActiveCleanupService(ConfigService configService, ContentPolicyService policy) {
        this.configService = configService;
        this.policy = policy;
    }

    public void register() {
        NeoForge.EVENT_BUS.addListener(this::onBlockPlaced);
        NeoForge.EVENT_BUS.addListener(this::onEntityJoin);
        NeoForge.EVENT_BUS.addListener(this::onChunkLoad);
        NeoForge.EVENT_BUS.addListener(this::onServerTick);
        NeoForge.EVENT_BUS.addListener(this::onServerStopped);
    }

    private void onBlockPlaced(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)
                || !"remove".equals(cleanupMode(level))) {
            return;
        }
        BlockState state = event.getPlacedBlock();
        Identifier id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        if (id != null && policy.explicitlyDenied(
                level,
                id,
                ContentPolicyService.CATEGORY_BLOCKS
        )) {
            event.setCanceled(true);
            LOGGER.warn("主动清理阻止放置方块 {} @ {}", id, level.dimension().identifier());
        }
    }

    // 被拒实体不允许出现在维度里 不受 cleanup 模式限制
    private void onEntityJoin(EntityJoinLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || policy.isSafeMode()) {
            return;
        }
        Entity entity = event.getEntity();
        if (entity instanceof ServerPlayer) {
            return;
        }
        Identifier id = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
        if (id == null || policy.isAllowed(level, id, ContentPolicyService.CATEGORY_ENTITIES)) {
            return;
        }
        // 先隔离背包再取消加入，直接取消会让实体带的东西一起消失
        quarantineEntityItems(level, entity, QuarantineStore.get(level.getServer()));
        event.setCanceled(true);
        if (policy.explicitlyDenied(level, id, ContentPolicyService.CATEGORY_ENTITIES)) {
            LOGGER.warn("阻止被拒实体加入 {} @ {}", id, level.dimension().identifier());
        } else {
            LOGGER.debug("阻止被拒实体加入 {} @ {}", id, level.dimension().identifier());
        }
    }

    private void onChunkLoad(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        if ("off".equals(cleanupMode(level))) {
            return;
        }
        ChunkKey key = new ChunkKey(level.dimension().identifier(), event.getChunk().getPos());
        if (!enqueued.add(key)) {
            return;
        }
        if (queue.size() >= MAX_QUEUE) {
            ChunkTask dropped = queue.poll();
            if (dropped != null) {
                enqueued.remove(new ChunkKey(
                        dropped.level.dimension().identifier(),
                        dropped.chunk.getPos()
                ));
            }
        }
        queue.add(new ChunkTask(level, event.getChunk()));
    }

    private void onServerTick(ServerTickEvent.Post event) {
        int sections = 0;
        int checks = 0;
        int sanitizedChunks = 0;
        while (!queue.isEmpty()
                && sections < MAX_SECTIONS_PER_TICK
                && checks < MAX_BLOCK_CHECKS_PER_TICK
                && sanitizedChunks < MAX_CHUNKS_PER_TICK) {
            ChunkTask task = queue.peek();
            String mode = cleanupMode(task.level);
            if ("off".equals(mode)) {
                finish(task);
                continue;
            }
            if (!task.sanitized) {
                sanitizeChunk(task, mode);
                task.sanitized = true;
                sanitizedChunks++;
            }
            if (!"remove".equals(mode)) {
                finish(task);
                continue;
            }
            checks += processNextSection(task, MAX_BLOCK_CHECKS_PER_TICK - checks);
            sections++;
            if (task.nextSection >= task.chunk.getSections().length) {
                finish(task);
            }
        }
    }

    private void onServerStopped(ServerStoppedEvent event) {
        queue.clear();
        enqueued.clear();
    }

    private void finish(ChunkTask task) {
        queue.poll();
        enqueued.remove(new ChunkKey(task.level.dimension().identifier(), task.chunk.getPos()));
    }

    private void sanitizeChunk(ChunkTask task, String mode) {
        QuarantineStore store = QuarantineStore.get(task.level.getServer());
        for (BlockEntity blockEntity : task.chunk.getBlockEntities().values()) {
            if (blockEntity instanceof Container container) {
                NestedItemSanitizer.sanitizeContainer(
                        task.level, null, container, policy, store, "cleanup", false
                );
            }
            ResourceHandler<ItemResource> handler = task.level.getCapability(
                    Capabilities.Item.BLOCK,
                    blockEntity.getBlockPos(),
                    blockEntity.getBlockState(),
                    blockEntity,
                    null
            );
            if (handler != null) {
                NestedItemSanitizer.sanitizeHandler(task.level, handler, policy, store, "cleanup");
            }
            DeclaredContainerSanitizer.sanitizeBlockEntity(
                    task.level, blockEntity, policy, store, "cleanup"
            );
        }

        for (Entity entity : entitiesInChunk(task.level, task.chunk)) {
            if (entity instanceof ServerPlayer) {
                continue;
            }
            if (entity instanceof ItemEntity itemEntity) {
                Identifier itemEntityType = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
                boolean itemEntityDenied = itemEntityType != null
                        && !policy.isAllowed(
                                task.level,
                                itemEntityType,
                                ContentPolicyService.CATEGORY_ENTITIES
                        );
                if (itemEntityDenied) {
                    quarantineEntityItems(task.level, itemEntity, store);
                    itemEntity.discard();
                } else {
                    NestedItemSanitizer.sanitizeItemEntity(
                            task.level,
                            itemEntity,
                            policy,
                            store,
                            "cleanup_item_entity"
                    );
                }
                continue;
            }
            Identifier type = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
            boolean denied = type != null
                    && !policy.isAllowed(
                            task.level,
                            type,
                            ContentPolicyService.CATEGORY_ENTITIES
                    );
            if (!denied) {
                NestedItemSanitizer.sanitizeEntity(task.level, entity, policy, store, "cleanup");
                continue;
            }
            quarantineEntityItems(task.level, entity, store);
            if (policy.explicitlyDenied(task.level, type, ContentPolicyService.CATEGORY_ENTITIES)) {
                LOGGER.warn(
                        "主动清理实体 {} @ {} {}",
                        type,
                        task.level.dimension().identifier(),
                        entity.position()
                );
            } else {
                LOGGER.debug(
                        "主动清理实体 {} @ {} {}",
                        type,
                        task.level.dimension().identifier(),
                        entity.position()
                );
            }
            entity.discard();
        }
    }

    private int processNextSection(ChunkTask task, int budget) {
        LevelChunkSection[] sections = task.chunk.getSections();
        if (task.nextSection >= sections.length || budget <= 0) {
            return 0;
        }
        LevelChunkSection section = sections[task.nextSection];
        if (section == null
                || section.hasOnlyAir()
                || !section.maybeHas(deniedBlock(task.level))) {
            task.nextSection++;
            task.nextBlock = 0;
            return 0;
        }

        int checks = 0;
        int index = task.nextBlock;
        for (; index < 4096 && checks < budget; index++, checks++) {
            int x = index & 15;
            int z = (index >> 4) & 15;
            int y = (index >> 8) & 15;
            BlockState state = section.getBlockState(x, y, z);
            if (state.isAir()) {
                continue;
            }
            Identifier id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
            if (id == null || !policy.explicitlyDenied(
                    task.level,
                    id,
                    ContentPolicyService.CATEGORY_BLOCKS
            )) {
                continue;
            }
            BlockPos pos = new BlockPos(
                    task.chunk.getPos().getMinBlockX() + x,
                    SectionPos.sectionToBlockCoord(
                            task.chunk.getSectionYFromSectionIndex(task.nextSection)
                    ) + y,
                    task.chunk.getPos().getMinBlockZ() + z
            );
            logBlock(task.level, pos, id);
            task.level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
        }
        task.nextBlock = index;
        if (index >= 4096) {
            task.nextSection++;
            task.nextBlock = 0;
        }
        return checks;
    }

    private java.util.function.Predicate<BlockState> deniedBlock(ServerLevel level) {
        return state -> {
            if (state.isAir()) {
                return false;
            }
            Identifier id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
            return id != null && policy.explicitlyDenied(
                    level,
                    id,
                    ContentPolicyService.CATEGORY_BLOCKS
            );
        };
    }

    private List<Entity> entitiesInChunk(ServerLevel level, LevelChunk chunk) {
        AABB box = new AABB(
                chunk.getPos().getMinBlockX(),
                level.getMinY(),
                chunk.getPos().getMinBlockZ(),
                chunk.getPos().getMaxBlockX() + 1,
                level.getMaxY() + 1,
                chunk.getPos().getMaxBlockZ() + 1
        );
        return level.getEntitiesOfClass(Entity.class, box);
    }

    static void quarantineEntityItems(ServerLevel level, Entity entity, QuarantineStore store) {
        Identifier dimension = level.dimension().identifier();
        if (entity instanceof ItemEntity itemEntity && !itemEntity.getItem().isEmpty()) {
            // ItemEntity 不暴露 Container/Item.ENTITY，取消前必须单独保住掉落物
            store.quarantineSystem(dimension, itemEntity.getItem().copy(), "cleanup_entity");
            itemEntity.setItem(ItemStack.EMPTY);
        }
        if (entity instanceof Container container) {
            for (int slot = 0; slot < container.getContainerSize(); slot++) {
                ItemStack stack = container.getItem(slot);
                if (stack.isEmpty()) {
                    continue;
                }
                store.quarantineSystem(dimension, stack.copy(), "cleanup_entity");
                container.setItem(slot, ItemStack.EMPTY);
            }
            container.setChanged();
        }

        quarantineHandler(level, entity.getCapability(Capabilities.Item.ENTITY), store);
        quarantineHandler(level, entity.getCapability(Capabilities.Item.ENTITY_AUTOMATION, null), store);
    }

    private static void quarantineHandler(
            ServerLevel level,
            ResourceHandler<ItemResource> handler,
            QuarantineStore store
    ) {
        if (handler == null) {
            return;
        }
        Identifier dimension = level.dimension().identifier();
        for (int slot = 0; slot < handler.size(); slot++) {
            ItemStack stack = ItemUtil.getStack(handler, slot);
            if (stack.isEmpty()) {
                continue;
            }
            ItemResource resource = ItemResource.of(stack);
            try (Transaction transaction = Transaction.openRoot()) {
                int extracted = handler.extract(slot, resource, stack.getCount(), transaction);
                if (extracted != stack.getCount()) {
                    // 部分提取不能提交，否则剩余物品会随实体取消一起消失
                    continue;
                }
                transaction.commit();
                store.quarantineSystem(dimension, resource.toStack(extracted), "cleanup_entity");
            }
        }
    }

    private void logBlock(ServerLevel level, BlockPos pos, Identifier id) {
        String nbt = "";
        BlockEntity blockEntity = level.getBlockEntity(pos);
        if (blockEntity != null) {
            try {
                String text = blockEntity.saveWithFullMetadata(level.registryAccess()).toString();
                nbt = text.length() > 2000 ? text.substring(0, 2000) + "..." : text;
            } catch (RuntimeException exception) {
                nbt = "NBT读取失败: " + exception.getMessage();
            }
        }

        BlockState state = level.getBlockState(pos);
        String energyText = "";
        try {
            EnergyHandler energy = level.getCapability(
                    Capabilities.Energy.BLOCK,
                    pos,
                    state,
                    blockEntity,
                    null
            );
            if (energy != null) {
                energyText = " energy=" + energy.getAmountAsLong() + "/" + energy.getCapacityAsLong();
            }
        } catch (RuntimeException exception) {
            energyText = " energy读取失败: " + exception.getMessage();
        }

        String fluidText = "";
        try {
            ResourceHandler<FluidResource> fluids = level.getCapability(
                    Capabilities.Fluid.BLOCK,
                    pos,
                    state,
                    blockEntity,
                    null
            );
            if (fluids != null) {
                StringBuilder builder = new StringBuilder();
                for (int slot = 0; slot < fluids.size(); slot++) {
                    long amount = fluids.getAmountAsLong(slot);
                    if (amount <= 0) {
                        continue;
                    }
                    FluidResource resource = fluids.getResource(slot);
                    Identifier fluidId = BuiltInRegistries.FLUID.getKey(resource.getFluid());
                    if (builder.length() > 0) {
                        builder.append(", ");
                    }
                    builder.append(fluidId).append('=').append(amount);
                }
                if (builder.length() > 0) {
                    fluidText = " fluids=[" + builder + ']';
                }
            }
        } catch (RuntimeException exception) {
            fluidText = " fluids读取失败: " + exception.getMessage();
        }

        LOGGER.warn(
                "主动清理方块 {} @ {} {}{}{} {}",
                id,
                level.dimension().identifier(),
                pos,
                energyText,
                fluidText,
                nbt
        );
    }

    private String cleanupMode(ServerLevel level) {
        if (policy.isSafeMode()) {
            return "off";
        }
        DimensionConfig config = configService.result().dimensions().get(
                level.dimension().identifier()
        );
        if (config == null || (config.content() != null && config.content().isAllowAll())) {
            // 只声明了 storage_scan、没有 allow/deny 规则的维度走 keep：扫容器但不扫方块
            if (config != null && config.content() != null && !config.content().scan().isEmpty()) {
                return "keep";
            }
            return "off";
        }
        JsonElement cleanup = config.rules().get("cleanup");
        if (cleanup != null && cleanup.isJsonPrimitive() && cleanup.getAsJsonPrimitive().isString()) {
            return switch (cleanup.getAsString()) {
                case "remove", "keep", "off" -> cleanup.getAsString();
                default -> "remove";
            };
        }
        return "remove";
    }

    private static final class ChunkTask {
        private final ServerLevel level;
        private final LevelChunk chunk;
        private int nextSection;
        private int nextBlock;
        private boolean sanitized;

        private ChunkTask(ServerLevel level, LevelChunk chunk) {
            this.level = level;
            this.chunk = chunk;
        }
    }

    private record ChunkKey(Identifier dimension, ChunkPos pos) {
    }
}
