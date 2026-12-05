package com.wuyulbw.dimensionmanagement.audit;

import com.wuyulbw.dimensionmanagement.content.ContentPolicyService;
import com.wuyulbw.dimensionmanagement.quarantine.QuarantineStore;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.item.ItemUtil;
import net.neoforged.neoforge.transfer.transaction.Transaction;

public final class ContentAuditService {
    private static final int AUDIT_INTERVAL_TICKS = 20;
    private static final int MAX_CHUNKS_PER_RUN = 8;
    private static final int PLAYER_CHUNK_RADIUS = 2;

    private final ContentPolicyService policy;
    private int tickCounter;
    private int playerOffset;

    public ContentAuditService(ContentPolicyService policy) {
        this.policy = policy;
    }

    public void register() {
        NeoForge.EVENT_BUS.addListener(this::onServerTick);
    }

    private void onServerTick(ServerTickEvent.Post event) {
        if (++tickCounter % AUDIT_INTERVAL_TICKS != 0) {
            return;
        }

        MinecraftServer server = event.getServer();
        var players = server.getPlayerList().getPlayers();
        if (players.isEmpty()) {
            return;
        }

        Set<ChunkPos> visited = new HashSet<>();
        int scanned = 0;
        int start = playerOffset++ % players.size();

        for (int index = 0; index < players.size(); index++) {
            ServerPlayer player = players.get((start + index) % players.size());
            if (!(player.level() instanceof ServerLevel level)) {
                continue;
            }
            int centerX = player.blockPosition().getX() >> 4;
            int centerZ = player.blockPosition().getZ() >> 4;
            for (int dx = -PLAYER_CHUNK_RADIUS; dx <= PLAYER_CHUNK_RADIUS; dx++) {
                for (int dz = -PLAYER_CHUNK_RADIUS; dz <= PLAYER_CHUNK_RADIUS; dz++) {
                    if (scanned >= MAX_CHUNKS_PER_RUN) {
                        return;
                    }
                    ChunkPos pos = new ChunkPos(centerX + dx, centerZ + dz);
                    if (!visited.add(pos)) {
                        continue;
                    }
                    LevelChunk chunk = level.getChunkSource().getChunkNow(pos.x(), pos.z());
                    if (chunk == null) {
                        continue;
                    }
                    scanned++;
                    auditChunk(level, chunk);
                }
            }
        }
    }

    private void auditChunk(ServerLevel level, LevelChunk chunk) {
        QuarantineStore store = QuarantineStore.get(level.getServer());
        Identifier sourceDimension = level.dimension().identifier();

        for (BlockEntity blockEntity : chunk.getBlockEntities().values()) {
            if (blockEntity instanceof Container container) {
                auditContainer(level, container, store, sourceDimension);
            } else {
                auditItemHandler(level, blockEntity, store, sourceDimension);
            }
        }
    }

    private void auditContainer(
            ServerLevel level,
            Container container,
            QuarantineStore store,
            Identifier sourceDimension
    ) {
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            ItemStack stack = container.getItem(slot);
            if (!denied(level, stack)) {
                continue;
            }
            container.setItem(slot, ItemStack.EMPTY);
            container.setChanged();
            store.quarantineSystem(sourceDimension, stack.copy(), "audit");
        }
    }

    private void auditItemHandler(
            ServerLevel level,
            BlockEntity blockEntity,
            QuarantineStore store,
            Identifier sourceDimension
    ) {
        ResourceHandler<ItemResource> handler = level.getCapability(
                Capabilities.Item.BLOCK,
                blockEntity.getBlockPos(),
                blockEntity.getBlockState(),
                blockEntity,
                null
        );
        if (handler == null) {
            return;
        }

        for (int slot = 0; slot < handler.size(); slot++) {
            ItemStack stack = ItemUtil.getStack(handler, slot);
            if (!denied(level, stack)) {
                continue;
            }

            ItemResource resource = ItemResource.of(stack);
            try (Transaction transaction = Transaction.openRoot()) {
                int extracted = handler.extract(slot, resource, stack.getCount(), transaction);
                if (extracted <= 0) {
                    continue;
                }
                transaction.commit();
                store.quarantineSystem(
                        sourceDimension,
                        resource.toStack(extracted),
                        "audit"
                );
            }
        }
    }

    private boolean denied(ServerLevel level, ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        Identifier id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return id != null && !policy.isAllowed(level, id, ContentPolicyService.CATEGORY_ITEMS);
    }
}
