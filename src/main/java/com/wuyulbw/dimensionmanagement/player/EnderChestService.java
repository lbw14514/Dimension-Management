package com.wuyulbw.dimensionmanagement.player;

import com.wuyulbw.dimensionmanagement.content.ContentPolicyService;
import com.wuyulbw.dimensionmanagement.content.NestedItemSanitizer;
import com.wuyulbw.dimensionmanagement.quarantine.QuarantineStore;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

public final class EnderChestService {
    private final ContentPolicyService policy;

    public EnderChestService(ContentPolicyService policy) {
        this.policy = policy;
    }

    public void register() {
        // 末影箱也要在 InventorySanitizer 清洗前换成目标维度状态
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, this::onLoggedIn);
        NeoForge.EVENT_BUS.addListener(this::onLoggedOut);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, this::onChangedDimension);
        NeoForge.EVENT_BUS.addListener(this::onClone);
        NeoForge.EVENT_BUS.addListener(this::onContainerOpen);
    }

    private void onContainerOpen(PlayerContainerEvent.Open event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        for (Slot slot : event.getContainer().slots) {
            if (slot.container == player.getEnderChestInventory()) {
                int moved = sanitizeCurrent(player);
                if (moved > 0) {
                    event.getContainer().broadcastChanges();
                }
                return;
            }
        }
    }

    private int sanitizeCurrent(ServerPlayer player) {
        // 安全模式下内容策略不可信，按策略清洗会把整箱物品误入仓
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
                player.getEnderChestInventory(),
                policy,
                QuarantineStore.get(server),
                "ender_chest",
                true
        );
        if (moved > 0) {
            player.getEnderChestInventory().setChanged();
        }
        saveCurrent(player, player.level().dimension().identifier());
        return moved;
    }

    private void onLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            ensureLoaded(player);
        }
    }

    private void onLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            saveCurrent(player, player.level().dimension().identifier());
        }
    }

    private void onChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        MinecraftServer server = player.level().getServer();
        if (server == null) {
            return;
        }

        EnderChestStore store = EnderChestStore.get(server);
        Identifier from = event.getFrom().identifier();
        Identifier to = event.getTo().identifier();

        List<ItemStack> source = snapshot(player);
        store.save(player.getUUID(), from, source);
        PlayerStateCrashStore.saveEnderChest(server, player.getUUID(), from, source);

        List<ItemStack> crash = PlayerStateCrashStore.loadEnderChest(
                server,
                player.getUUID(),
                to
        );
        if (crash != null) {
            store.save(player.getUUID(), to, crash);
            apply(player, crash);
        } else if (store.contains(player.getUUID(), to)) {
            apply(player, store.load(player.getUUID(), to));
        } else {
            clear(player);
        }
    }

    // 死亡复活和首次离开末地走 restoreFrom 而不是 PlayerChangedDimensionEvent
    private void onClone(PlayerEvent.Clone event) {
        if (!(event.getOriginal() instanceof ServerPlayer original) || !(event.getEntity() instanceof ServerPlayer target)) {
            return;
        }
        MinecraftServer server = target.level().getServer();
        if (server == null) {
            return;
        }

        EnderChestStore store = EnderChestStore.get(server);
        Identifier from = original.level().dimension().identifier();
        Identifier to = target.level().dimension().identifier();
        // restoreFrom 会让新旧玩家共用同一个末影箱对象，先把来源存成副本再覆盖目标
        List<ItemStack> source = snapshot(original);
        store.save(target.getUUID(), from, source);
        PlayerStateCrashStore.saveEnderChest(server, target.getUUID(), from, source);

        List<ItemStack> crash = PlayerStateCrashStore.loadEnderChest(
                server,
                target.getUUID(),
                to
        );
        if (crash != null) {
            store.save(target.getUUID(), to, crash);
            apply(target, crash);
        } else if (store.contains(target.getUUID(), to)) {
            apply(target, store.load(target.getUUID(), to));
        } else {
            clear(target);
        }
    }

    private void ensureLoaded(ServerPlayer player) {
        MinecraftServer server = player.level().getServer();
        if (server == null) {
            return;
        }
        EnderChestStore store = EnderChestStore.get(server);
        Identifier dimension = player.level().dimension().identifier();
        List<ItemStack> crash = PlayerStateCrashStore.loadEnderChest(
                server,
                player.getUUID(),
                dimension
        );
        if (crash != null) {
            store.save(player.getUUID(), dimension, crash);
            apply(player, crash);
        } else if (store.contains(player.getUUID(), dimension)) {
            apply(player, store.load(player.getUUID(), dimension));
        } else if (store.hasAny(player.getUUID())) {
            // 只保留首次装模组时当前维度的原末影箱，之后新维度默认空
            clear(player);
        } else {
            List<ItemStack> snapshot = snapshot(player);
            store.save(player.getUUID(), dimension, snapshot);
            PlayerStateCrashStore.saveEnderChest(server, player.getUUID(), dimension, snapshot);
        }
    }

    private void saveCurrent(ServerPlayer player, Identifier dimension) {
        MinecraftServer server = player.level().getServer();
        if (server != null) {
            List<ItemStack> snapshot = snapshot(player);
            EnderChestStore.get(server).save(player.getUUID(), dimension, snapshot);
            PlayerStateCrashStore.saveEnderChest(server, player.getUUID(), dimension, snapshot);
        }
    }

    private List<ItemStack> snapshot(ServerPlayer player) {
        var inventory = player.getEnderChestInventory();
        List<ItemStack> stacks = new ArrayList<>(inventory.getContainerSize());
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            stacks.add(inventory.getItem(slot).copy());
        }
        return stacks;
    }

    private void apply(ServerPlayer player, List<ItemStack> stacks) {
        var inventory = player.getEnderChestInventory();
        MinecraftServer server = player.level().getServer();
        QuarantineStore store = server == null ? null : QuarantineStore.get(server);
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            ItemStack stack = slot < stacks.size() ? stacks.get(slot).copy() : ItemStack.EMPTY;
            // 安全模式跳过清洗，和 InventorySanitizer、CuriosCompat 保持一致
            if (store != null && !stack.isEmpty()
                    && !policy.isSafeMode() && !policy.isScanExempt(player)) {
                NestedItemSanitizer.Result result = NestedItemSanitizer.sanitizeStack(
                        player.level(),
                        player,
                        stack,
                        policy,
                        store,
                        "ender_chest",
                        true,
                        NestedItemSanitizer.MAX_DEPTH
                );
                stack = result.stack();
            }
            inventory.setItem(slot, stack);
        }
        inventory.setChanged();
        saveCurrent(player, player.level().dimension().identifier());
    }

    private void clear(ServerPlayer player) {
        apply(player, List.of());
    }
}
