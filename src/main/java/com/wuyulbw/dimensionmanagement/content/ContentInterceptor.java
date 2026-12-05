package com.wuyulbw.dimensionmanagement.content;

import com.wuyulbw.dimensionmanagement.quarantine.QuarantineStore;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.TriState;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.FinalizeSpawnEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.block.BreakBlockEvent;

public final class ContentInterceptor {
    private static final long MESSAGE_COOLDOWN_TICKS = 20L;

    private final ContentPolicyService policy;
    private final Map<UUID, Long> lastMessageTick = new HashMap<>();

    public ContentInterceptor(ContentPolicyService policy) {
        this.policy = policy;
    }

    public void register() {
        NeoForge.EVENT_BUS.addListener(this::onBlockPlace);
        NeoForge.EVENT_BUS.addListener(this::onBlockBreak);
        NeoForge.EVENT_BUS.addListener(this::onRightClickBlock);
        NeoForge.EVENT_BUS.addListener(this::onRightClickItem);
        NeoForge.EVENT_BUS.addListener(this::onEntityInteract);
        NeoForge.EVENT_BUS.addListener(this::onEntityInteractSpecific);
        NeoForge.EVENT_BUS.addListener(this::onAttackEntity);
        NeoForge.EVENT_BUS.addListener(this::onFinalizeSpawn);
        NeoForge.EVENT_BUS.addListener(this::onLivingDrops);
        NeoForge.EVENT_BUS.addListener(this::onItemPickup);
    }

    private void onBlockPlace(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getLevel() instanceof Level level) || level.isClientSide()) {
            return;
        }
        Identifier placedId = blockId(event.getPlacedBlock().getBlock());
        boolean placedDenied = denied(level, placedId, ContentPolicyService.CATEGORY_BLOCKS);

        Player player = event.getEntity() instanceof Player source ? source : null;
        Identifier mainId = player != null ? itemId(player.getMainHandItem()) : null;
        Identifier offId = player != null ? itemId(player.getOffhandItem()) : null;
        boolean mainDenied = player != null && denied(level, mainId, ContentPolicyService.CATEGORY_ITEMS);
        boolean offDenied = player != null && denied(level, offId, ContentPolicyService.CATEGORY_ITEMS);

        if (!placedDenied && !mainDenied && !offDenied) {
            return;
        }
        event.setCanceled(true);
        if (player != null) {
            deny(player, placedDenied ? placedId : (mainDenied ? mainId : offId));
        }
    }

    private void onBlockBreak(BreakBlockEvent event) {
        if (!(event.getLevel() instanceof Level level) || level.isClientSide()) {
            return;
        }
        Player player = event.getPlayer();
        Identifier blockId = blockId(event.getState().getBlock());
        Identifier heldId = player != null ? itemId(player.getMainHandItem()) : null;
        boolean blockDenied = denied(level, blockId, ContentPolicyService.CATEGORY_BLOCKS);
        boolean heldDenied = player != null && denied(level, heldId, ContentPolicyService.CATEGORY_ITEMS);
        if (!blockDenied && !heldDenied) {
            return;
        }
        event.setCanceled(true);
        event.setNotifyClient(true);
        deny(player, blockDenied ? blockId : heldId);
    }

    private void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        Level level = event.getLevel();
        if (level.isClientSide()) {
            return;
        }

        Identifier blockId = blockId(level.getBlockState(event.getPos()).getBlock());
        if (denied(level, blockId, ContentPolicyService.CATEGORY_BLOCKS)) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.FAIL);
            deny(event.getEntity(), blockId);
            return;
        }

        Identifier itemId = itemId(event.getItemStack());
        if (denied(level, itemId, ContentPolicyService.CATEGORY_ITEMS)) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.FAIL);
            deny(event.getEntity(), itemId);
        }
    }

    private void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        Level level = event.getLevel();
        if (level.isClientSide()) {
            return;
        }
        Identifier itemId = itemId(event.getItemStack());
        if (!denied(level, itemId, ContentPolicyService.CATEGORY_ITEMS)) {
            return;
        }
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.FAIL);
        deny(event.getEntity(), itemId);
    }

    private void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        if (event.getLevel().isClientSide()) {
            return;
        }
        denyEntityInteraction(event.getLevel(), event.getEntity(), event.getTarget(), event.getItemStack());
        if (denied(event.getLevel(), entityId(event.getTarget()), ContentPolicyService.CATEGORY_ENTITIES)
                || denied(event.getLevel(), itemId(event.getItemStack()), ContentPolicyService.CATEGORY_ITEMS)) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.FAIL);
        }
    }

    private void onEntityInteractSpecific(PlayerInteractEvent.EntityInteractSpecific event) {
        if (event.getLevel().isClientSide()) {
            return;
        }
        denyEntityInteraction(event.getLevel(), event.getEntity(), event.getTarget(), event.getItemStack());
        if (denied(event.getLevel(), entityId(event.getTarget()), ContentPolicyService.CATEGORY_ENTITIES)
                || denied(event.getLevel(), itemId(event.getItemStack()), ContentPolicyService.CATEGORY_ITEMS)) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.FAIL);
        }
    }

    private void onAttackEntity(AttackEntityEvent event) {
        Level level = event.getEntity().level();
        if (level.isClientSide()) {
            return;
        }
        Identifier targetId = entityId(event.getTarget());
        Identifier itemId = itemId(event.getEntity().getMainHandItem());
        if (denied(level, targetId, ContentPolicyService.CATEGORY_ENTITIES)
                || denied(level, itemId, ContentPolicyService.CATEGORY_ITEMS)) {
            event.setCanceled(true);
            deny(event.getEntity(), targetId != null ? targetId : itemId);
        }
    }

    private void onFinalizeSpawn(FinalizeSpawnEvent event) {
        Mob mob = event.getEntity();
        Level level = mob.level();
        if (level.isClientSide()) {
            return;
        }
        Identifier id = entityId(mob);
        if (denied(level, id, ContentPolicyService.CATEGORY_ENTITIES)) {
            event.setSpawnCancelled(true);
        }
    }

    private void onLivingDrops(LivingDropsEvent event) {
        Level level = event.getEntity().level();
        if (level.isClientSide()) {
            return;
        }
        // 安全模式把所有内容当拒绝，掉落入口若照常入仓会把每次死亡清成二次事故
        if (policy.isSafeMode()) {
            return;
        }
        MinecraftServer server = level.getServer();
        if (server == null) {
            return;
        }
        QuarantineStore store = QuarantineStore.get(server);
        Identifier dimension = level.dimension().identifier();
        event.getDrops().removeIf(drop -> {
            Identifier id = itemId(drop.getItem());
            if (!denied(level, id, ContentPolicyService.CATEGORY_ITEMS)) {
                return false;
            }
            store.quarantineSystem(dimension, drop.getItem().copy(), "drops");
            return true;
        });
    }

    private void onItemPickup(ItemEntityPickupEvent.Pre event) {
        Level level = event.getItemEntity().level();
        if (level.isClientSide()) {
            return;
        }
        // 安全模式把所有内容当拒绝，拾取入口若照常入仓会把玩家捡到的东西全清掉
        if (policy.isSafeMode()) {
            return;
        }
        Identifier id = itemId(event.getItemEntity().getItem());
        if (denied(level, id, ContentPolicyService.CATEGORY_ITEMS)) {
            if (event.getPlayer() instanceof ServerPlayer player && player.level().getServer() != null) {
                QuarantineStore.get(player.level().getServer()).quarantine(
                        player,
                        level.dimension().identifier(),
                        event.getItemEntity().getItem().copy(),
                        "pickup"
                );
                event.getItemEntity().discard();
            }
            event.setCanPickup(TriState.FALSE);
            deny(event.getPlayer(), id);
        }
    }

    private void denyEntityInteraction(Level level, Player player, Entity target, ItemStack stack) {
        Identifier targetId = entityId(target);
        Identifier itemId = itemId(stack);
        if (denied(level, targetId, ContentPolicyService.CATEGORY_ENTITIES)) {
            deny(player, targetId);
        } else if (denied(level, itemId, ContentPolicyService.CATEGORY_ITEMS)) {
            deny(player, itemId);
        }
    }

    private boolean denied(Level level, Identifier id, String category) {
        return id != null && !policy.isAllowed(level, id, category);
    }

    private void deny(Player player, Identifier id) {
        if (!(player instanceof ServerPlayer serverPlayer) || id == null) {
            return;
        }
        long now = serverPlayer.level().getGameTime();
        Long last = lastMessageTick.get(serverPlayer.getUUID());
        if (last != null && now - last < MESSAGE_COOLDOWN_TICKS) {
            return;
        }
        lastMessageTick.put(serverPlayer.getUUID(), now);
        serverPlayer.sendOverlayMessage(
                Component.translatable("dimensionmanagement.message.content_blocked", id.toString())
        );
    }

    private static Identifier blockId(net.minecraft.world.level.block.Block block) {
        return BuiltInRegistries.BLOCK.getKey(block);
    }

    private static Identifier itemId(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        return BuiltInRegistries.ITEM.getKey(stack.getItem());
    }

    private static Identifier entityId(Entity entity) {
        if (entity == null) {
            return null;
        }
        return BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
    }
}
