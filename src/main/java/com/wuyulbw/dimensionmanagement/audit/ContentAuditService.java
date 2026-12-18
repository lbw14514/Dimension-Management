package com.wuyulbw.dimensionmanagement.audit;

import com.wuyulbw.dimensionmanagement.content.ContentPolicyService;
import com.wuyulbw.dimensionmanagement.content.DeclaredContainerSanitizer;
import com.wuyulbw.dimensionmanagement.content.NestedItemSanitizer;
import com.wuyulbw.dimensionmanagement.quarantine.QuarantineStore;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.item.ItemResource;

public final class ContentAuditService {
    private static final int AUDIT_INTERVAL_TICKS = 20;
    private static final int MAX_CHUNKS_PER_RUN = 8;
    private static final int PLAYER_CHUNK_RADIUS = 2;
    private static final int PLAYER_CHUNK_WIDTH = PLAYER_CHUNK_RADIUS * 2 + 1;
    private static final int PLAYER_CHUNK_AREA = PLAYER_CHUNK_WIDTH * PLAYER_CHUNK_WIDTH;

    private final ContentPolicyService policy;
    // 每玩家记住 5x5 内下一次要扫的相对区块序号，避免总从左上角开始
    private final Map<UUID, Integer> chunkCursors = new HashMap<>();
    private int tickCounter;
    private int playerOffset;

    public ContentAuditService(ContentPolicyService policy) {
        this.policy = policy;
    }

    public void register() {
        NeoForge.EVENT_BUS.addListener(this::onServerTick);
    }

    private void onServerTick(ServerTickEvent.Post event) {
        // 安全模式下 isAllowed 全拒，继续审计会把容器物品全部转进暂存，等同二次事故
        if (policy.isSafeMode()) {
            return;
        }
        if (++tickCounter % AUDIT_INTERVAL_TICKS != 0) {
            return;
        }

        MinecraftServer server = event.getServer();
        var players = server.getPlayerList().getPlayers();
        if (players.isEmpty()) {
            chunkCursors.clear();
            return;
        }

        // 清理已离线玩家的游标，避免长期运行积累
        Set<UUID> online = new HashSet<>();
        for (ServerPlayer player : players) {
            online.add(player.getUUID());
        }
        chunkCursors.keySet().retainAll(online);

        Set<ChunkKey> visited = new HashSet<>();
        int start = playerOffset++ % players.size();
        int budget = MAX_CHUNKS_PER_RUN;

        for (int index = 0; index < players.size() && budget > 0; index++) {
            ServerPlayer player = players.get((start + index) % players.size());
            if (!(player.level() instanceof ServerLevel)) {
                continue;
            }
            int playersLeft = players.size() - index;
            // 剩余预算均分给还没轮到的玩家，至少 1 个且不超过剩余预算
            int attempts = Math.min(budget, Math.max(1, budget / playersLeft));
            scanPlayer(player, attempts, visited);
            budget -= attempts;
        }
    }

    private void scanPlayer(ServerPlayer player, int maxAttempts, Set<ChunkKey> visited) {
        if (!(player.level() instanceof ServerLevel level)) {
            return;
        }
        UUID playerId = player.getUUID();
        int cursor = chunkCursors.getOrDefault(playerId, 0);
        int centerX = player.blockPosition().getX() >> 4;
        int centerZ = player.blockPosition().getZ() >> 4;

        for (int attempt = 0; attempt < maxAttempts; attempt++) {
            int relative = cursor % PLAYER_CHUNK_AREA;
            cursor++;
            int dx = relative / PLAYER_CHUNK_WIDTH - PLAYER_CHUNK_RADIUS;
            int dz = relative % PLAYER_CHUNK_WIDTH - PLAYER_CHUNK_RADIUS;
            ChunkPos pos = new ChunkPos(centerX + dx, centerZ + dz);
            // 同维度同坐标算一次，维度不同则各自独立
            if (!visited.add(new ChunkKey(level.dimension().identifier(), pos))) {
                continue;
            }
            LevelChunk chunk = level.getChunkSource().getChunkNow(pos.x(), pos.z());
            if (chunk == null) {
                continue;
            }
            auditChunk(level, chunk);
        }

        chunkCursors.put(playerId, cursor % PLAYER_CHUNK_AREA);
    }

    private void auditChunk(ServerLevel level, LevelChunk chunk) {
        QuarantineStore store = QuarantineStore.get(level.getServer());

        for (BlockEntity blockEntity : chunk.getBlockEntities().values()) {
            if (blockEntity instanceof Container container) {
                NestedItemSanitizer.sanitizeContainer(
                        level, null, container, policy, store, "audit", false
                );
            }
            ResourceHandler<ItemResource> handler = level.getCapability(
                    Capabilities.Item.BLOCK,
                    blockEntity.getBlockPos(),
                    blockEntity.getBlockState(),
                    blockEntity,
                    null
            );
            if (handler != null) {
                NestedItemSanitizer.sanitizeHandler(level, handler, policy, store, "audit");
            }
            DeclaredContainerSanitizer.sanitizeBlockEntity(level, blockEntity, policy, store, "audit");
        }
        auditEntities(level, chunk, store);
    }

    private void auditEntities(ServerLevel level, LevelChunk chunk, QuarantineStore store) {
        AABB box = new AABB(
                chunk.getPos().getMinBlockX(),
                level.getMinY(),
                chunk.getPos().getMinBlockZ(),
                chunk.getPos().getMaxBlockX() + 1,
                level.getMaxY() + 1,
                chunk.getPos().getMaxBlockZ() + 1
        );
        for (Entity entity : level.getEntitiesOfClass(Entity.class, box)) {
            if (entity instanceof ServerPlayer) {
                continue;
            }
            // 被拒实体不该存在，审计兜底清掉，不受 cleanup 模式影响
            Identifier entityType = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
            if (entityType != null
                    && !policy.isAllowed(level, entityType, ContentPolicyService.CATEGORY_ENTITIES)) {
                ActiveCleanupService.quarantineEntityItems(level, entity, store);
                entity.discard();
                continue;
            }
            if (entity instanceof ItemEntity itemEntity) {
                NestedItemSanitizer.sanitizeItemEntity(
                        level,
                        itemEntity,
                        policy,
                        store,
                        "audit_item_entity"
                );
                continue;
            }
            NestedItemSanitizer.sanitizeEntity(level, entity, policy, store, "audit");
        }
    }

    // 维度 ID 必须一起参与判重，否则不同维度同坐标区块会互相跳过
    private record ChunkKey(Identifier dimension, ChunkPos pos) {
    }
}
