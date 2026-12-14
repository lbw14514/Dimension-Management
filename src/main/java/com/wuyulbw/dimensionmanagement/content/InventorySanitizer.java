package com.wuyulbw.dimensionmanagement.content;

import com.wuyulbw.dimensionmanagement.quarantine.QuarantineStore;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MerchantResultSlot;
import net.minecraft.world.inventory.ResultSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.TradeWithVillagerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

public final class InventorySanitizer {
    private static final long MESSAGE_COOLDOWN_TICKS = 20L;
    private static final int SCAN_INTERVAL_TICKS = 20;

    private final ContentPolicyService policy;
    private final Map<UUID, Long> lastMessageTick = new HashMap<>();

    public InventorySanitizer(ContentPolicyService policy) {
        this.policy = policy;
    }

    public void register() {
        NeoForge.EVENT_BUS.addListener(this::onPlayerTick);
        // 登录和切维度必须先让 InventoryIsolationService 换成目标状态，再清洗和返还
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, this::onChangedDimension);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, this::onLoggedIn);
        NeoForge.EVENT_BUS.addListener(this::onCrafted);
        NeoForge.EVENT_BUS.addListener(this::onTrade);
        NeoForge.EVENT_BUS.addListener(this::onContainerOpen);
        NeoForge.EVENT_BUS.addListener(this::onContainerClose);
    }

    private void onPlayerTick(PlayerTickEvent.Post event) {
        if (event.getEntity() instanceof ServerPlayer player && player.tickCount % SCAN_INTERVAL_TICKS == 0) {
            if (policy.isScanExempt(player)) {
                return;
            }
            sanitize(player);
            releaseAllowed(player);
        }
    }

    private void onChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            if (policy.isScanExempt(player)) {
                return;
            }
            sanitize(player);
            releaseAllowed(player);
        }
    }

    private void onLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            if (policy.isScanExempt(player)) {
                return;
            }
            sanitize(player);
            releaseAllowed(player);
        }
    }

    private void onCrafted(PlayerEvent.ItemCraftedEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            if (policy.isScanExempt(player)) {
                return;
            }
            sanitize(player);
        }
    }

    private void onTrade(TradeWithVillagerEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            if (policy.isScanExempt(player)) {
                return;
            }
            sanitize(player);
        }
    }

    private void onContainerOpen(PlayerContainerEvent.Open event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            sanitizeMenu(player, event.getContainer(), "container");
        }
    }

    private void onContainerClose(PlayerContainerEvent.Close event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            sanitizeMenu(player, event.getContainer(), "container");
        }
    }

    private int sanitizeMenu(ServerPlayer player, AbstractContainerMenu menu, String reason) {
        // 安全模式下策略不可信 不能据此移动玩家物品
        if (policy.isSafeMode()) {
            return 0;
        }
        MinecraftServer server = player.level().getServer();
        if (server == null) {
            return 0;
        }

        QuarantineStore store = QuarantineStore.get(server);
        int moved = 0;

        boolean exempt = policy.isScanExempt(player);
        for (Slot slot : menu.slots) {
            if (slot instanceof ResultSlot || slot instanceof MerchantResultSlot) {
                continue;
            }
            ItemStack stack = slot.getItem();
            if (stack.isEmpty()) {
                continue;
            }
            boolean playerOwned = slot.container == player.getInventory()
                    || slot.container == player.getEnderChestInventory();
            // 豁免只管玩家自己的物品，打开的容器照常扫
            if (exempt && playerOwned) {
                continue;
            }
            NestedItemSanitizer.Result result = NestedItemSanitizer.sanitizeStack(
                    player.level(),
                    player,
                    stack,
                    policy,
                    store,
                    reason,
                    playerOwned,
                    NestedItemSanitizer.MAX_DEPTH
            );
            if (result.stack().isEmpty()) {
                slot.set(ItemStack.EMPTY);
                slot.setChanged();
                moved += result.removed();
            } else if (!ItemStack.matches(result.stack(), stack)) {
                slot.set(result.stack());
                slot.setChanged();
                moved += result.removed();
            }
        }

        if (moved > 0) {
            notify(player, "dimensionmanagement.message.content_quarantined", moved);
        }
        return moved;
    }

    public int sanitize(ServerPlayer player) {
        if (policy.isScanExempt(player)) {
            return 0;
        }
        int moved = sanitizeContainer(player, player.getInventory(), "inventory");
        moved += sanitizeNearbyInventories(player);
        if (player.tickCount % 100 == 0) {
            moved += sanitizeRemoteOwnedEntities(player);
        }
        return moved;
    }

    private int sanitizeRemoteOwnedEntities(ServerPlayer player) {
        if (policy.isSafeMode() || !(player.level() instanceof net.minecraft.server.level.ServerLevel level)) {
            return 0;
        }
        MinecraftServer server = level.getServer();
        if (server == null) {
            return 0;
        }
        QuarantineStore store = QuarantineStore.get(server);
        UUID playerId = player.getUUID();
        int moved = 0;
        int processed = 0;
        // 只扫已加载实体，不主动加载远处区块
        for (Entity entity : level.getAllEntities()) {
            if (entity == player || entity == player.getVehicle()) {
                continue;
            }
            if (player.distanceToSqr(entity) <= 256.0) {
                continue;
            }
            if (!(entity instanceof OwnableEntity ownable)) {
                continue;
            }
            LivingEntity owner = ownable.getRootOwner();
            if (owner == null || !playerId.equals(owner.getUUID())) {
                continue;
            }
            if (processed++ >= 64) {
                break;
            }
            moved += NestedItemSanitizer.sanitizeEntity(
                    level,
                    entity,
                    policy,
                    store,
                    "entity_inventory_remote"
            );
        }
        if (moved > 0) {
            notify(player, "dimensionmanagement.message.content_quarantined", moved);
        }
        return moved;
    }

    public int sanitizeContainer(ServerPlayer player, Container container, String reason) {
        if (policy.isSafeMode()) {
            return 0;
        }
        MinecraftServer server = player.level().getServer();
        if (server == null) {
            return 0;
        }

        int moved = NestedItemSanitizer.sanitizeContainer(
                player.level(),
                player,
                container,
                policy,
                QuarantineStore.get(server),
                reason,
                true
        );
        if (moved > 0) {
            notify(player, "dimensionmanagement.message.content_quarantined", moved);
        }
        return moved;
    }

    private int sanitizeNearbyInventories(ServerPlayer player) {
        if (policy.isSafeMode()) {
            return 0;
        }
        MinecraftServer server = player.level().getServer();
        if (server == null) {
            return 0;
        }
        QuarantineStore store = QuarantineStore.get(server);
        int moved = 0;
        Entity vehicle = player.getVehicle();
        if (vehicle != null) {
            moved += NestedItemSanitizer.sanitizeEntity(
                    player.level(),
                    vehicle,
                    policy,
                    store,
                    "entity_inventory"
            );
        }
        for (Entity entity : player.level().getEntities(
                player,
                player.getBoundingBox().inflate(16.0),
                candidate -> candidate != player
                        && candidate != vehicle
                        && ownedOrVehicle(candidate, player)
        )) {
            moved += NestedItemSanitizer.sanitizeEntity(
                    player.level(),
                    entity,
                    policy,
                    store,
                    "entity_inventory"
            );
        }
        if (moved > 0) {
            notify(player, "dimensionmanagement.message.content_quarantined", moved);
        }
        return moved;
    }

    private static boolean ownedOrVehicle(Entity entity, ServerPlayer player) {
        if (entity == player.getVehicle()) {
            return true;
        }
        if (entity instanceof OwnableEntity ownable) {
            LivingEntity owner = ownable.getRootOwner();
            return owner != null && player.getUUID().equals(owner.getUUID());
        }
        return false;
    }

    private void releaseAllowed(ServerPlayer player) {
        if (policy.isSafeMode()) {
            return;
        }
        // 死亡界面和死亡动画期间返还，复活时背包会被清空或掉落，等于丢物品
        if (!player.isAlive() || player.isDeadOrDying()) {
            return;
        }
        MinecraftServer server = player.level().getServer();
        if (server == null) {
            return;
        }
        int released = QuarantineStore.get(server).releaseAllowed(player, policy);
        if (released > 0) {
            notify(player, "dimensionmanagement.message.content_released", released);
        }
    }

    private void notify(ServerPlayer player, String key, int count) {
        long now = player.level().getGameTime();
        Long last = lastMessageTick.get(player.getUUID());
        if (last != null && now - last < MESSAGE_COOLDOWN_TICKS) {
            return;
        }
        lastMessageTick.put(player.getUUID(), now);
        player.sendOverlayMessage(Component.translatable(key, count));
    }
}
