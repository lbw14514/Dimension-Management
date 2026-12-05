package com.wuyulbw.dimensionmanagement.player;

import com.wuyulbw.dimensionmanagement.content.ContentPolicyService;
import com.wuyulbw.dimensionmanagement.quarantine.QuarantineStore;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import top.theillusivec4.curios.api.CuriosApi;
import top.theillusivec4.curios.api.type.capability.ICuriosItemHandler;
import top.theillusivec4.curios.api.type.inventory.ICurioStacksHandler;
import top.theillusivec4.curios.api.type.inventory.IDynamicStackHandler;

public final class CuriosCompat {
    // 坑：崩溃可能回滚到上次周期保存，最长约 5 秒。
    private static final int SAVE_INTERVAL_TICKS = 100;

    private static ContentPolicyService policy;

    private CuriosCompat() {
    }

    public static void register(ContentPolicyService contentPolicyService) {
        policy = contentPolicyService;
        NeoForge.EVENT_BUS.addListener(CuriosCompat::onLoggedIn);
        NeoForge.EVENT_BUS.addListener(CuriosCompat::onLoggedOut);
        NeoForge.EVENT_BUS.addListener(CuriosCompat::onChangedDimension);
        // 必须晚于附件复制，否则克隆事件里读到的还是复制前的空背包
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, CuriosCompat::onClone);
        NeoForge.EVENT_BUS.addListener(CuriosCompat::onServerTick);
    }

    private static void onLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        MinecraftServer server = player.level().getServer();
        if (server == null) {
            return;
        }
        ICuriosItemHandler handler = curiosHandler(player);
        if (handler == null) {
            return;
        }
        Identifier dimension = player.level().dimension().identifier();
        CuriosStateStore store = CuriosStateStore.get(server);
        ListTag state = store.load(player.getUUID(), dimension);
        if (state != null) {
            clear(handler);
            handler.loadInventory(state);
        }
        // 恢复后按当前维度清洗，存档里旧的被禁饰品不能继续生效
        sanitize(player, dimension, handler);
        // 回写清洗后的状态，否则下次登录会重新加载同一批被禁饰品并重复暂存
        save(store, player, dimension, handler);
    }

    private static void onLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        MinecraftServer server = player.level().getServer();
        if (server != null) {
            saveCurrent(server, player, player.level().dimension().identifier());
        }
    }

    private static void onChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        MinecraftServer server = player.level().getServer();
        if (server == null) {
            return;
        }
        ICuriosItemHandler handler = curiosHandler(player);
        if (handler == null) {
            return;
        }
        CuriosStateStore store = CuriosStateStore.get(server);
        Identifier from = event.getFrom().identifier();
        Identifier to = event.getTo().identifier();
        save(store, player, from, handler);
        clear(handler);
        applyOrInit(store, player, to, handler);
    }

    private static void onClone(PlayerEvent.Clone event) {
        if (!(event.getOriginal() instanceof ServerPlayer original)
                || !(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        MinecraftServer server = player.level().getServer();
        if (server == null) {
            return;
        }
        ICuriosItemHandler oldHandler = curiosHandler(original);
        ICuriosItemHandler newHandler = curiosHandler(player);
        if (oldHandler == null || newHandler == null) {
            return;
        }
        CuriosStateStore store = CuriosStateStore.get(server);
        Identifier from = original.level().dimension().identifier();
        Identifier to = player.level().dimension().identifier();
        save(store, player, from, oldHandler);
        clear(newHandler);
        applyOrInit(store, player, to, newHandler);
    }

    private static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server.getTickCount() % SAVE_INTERVAL_TICKS != 0) {
            return;
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            saveCurrent(server, player, player.level().dimension().identifier());
        }
    }

    private static void saveCurrent(MinecraftServer server, ServerPlayer player, Identifier dimension) {
        ICuriosItemHandler handler = curiosHandler(player);
        if (handler == null) {
            return;
        }
        // 周期保存和退出前也扫描一次，避免绕过入口获得的被禁饰品一直挂在槽位
        sanitize(player, dimension, handler);
        save(CuriosStateStore.get(server), player, dimension, handler);
    }

    private static void save(CuriosStateStore store, ServerPlayer player, Identifier dimension, ICuriosItemHandler handler) {
        store.save(player.getUUID(), dimension, handler.saveInventory(false));
    }

    private static void applyOrInit(CuriosStateStore store, ServerPlayer player, Identifier dimension, ICuriosItemHandler handler) {
        ListTag state = store.load(player.getUUID(), dimension);
        if (state != null) {
            handler.loadInventory(state);
        }
        // 应用后清洗并回写，首次进入也落一份空状态，下一次保存不会继续引用旧条目
        sanitize(player, dimension, handler);
        store.save(player.getUUID(), dimension, handler.saveInventory(false));
    }

    private static int sanitize(ServerPlayer player, Identifier dimension, ICuriosItemHandler handler) {
        // 安全模式说明配置不可信，此时按策略移动玩家饰品会把全部饰品误暂存
        if (policy == null || policy.isSafeMode()) {
            return 0;
        }
        MinecraftServer server = player.level().getServer();
        if (server == null) {
            return 0;
        }
        QuarantineStore quarantine = QuarantineStore.get(server);
        int moved = 0;
        for (ICurioStacksHandler stacksHandler : handler.getCurios().values()) {
            moved += sanitizeStacks(player, dimension, quarantine, stacksHandler.getStacks());
            moved += sanitizeStacks(player, dimension, quarantine, stacksHandler.getCosmeticStacks());
        }
        if (moved > 0) {
            player.sendOverlayMessage(Component.translatable(
                    "dimensionmanagement.message.content_quarantined", moved));
        }
        return moved;
    }

    private static int sanitizeStacks(ServerPlayer player, Identifier dimension, QuarantineStore quarantine,
                                      IDynamicStackHandler stacks) {
        int moved = 0;
        for (int slot = 0; slot < stacks.getSlots(); slot++) {
            ItemStack stack = stacks.getStackInSlot(slot);
            if (stack.isEmpty()) {
                continue;
            }
            Identifier id = BuiltInRegistries.ITEM.getKey(stack.getItem());
            if (id == null || policy.isAllowed(player.level(), id, ContentPolicyService.CATEGORY_ITEMS)) {
                continue;
            }
            stacks.setStackInSlot(slot, ItemStack.EMPTY);
            quarantine.quarantine(player, dimension, stack.copy(), "curios");
            moved++;
        }
        return moved;
    }

    private static ICuriosItemHandler curiosHandler(ServerPlayer player) {
        return CuriosApi.getCuriosInventory(player).orElse(null);
    }

    // 整体恢复只填充空槽，先清空当前槽位，避免来源维度饰品带入目标维度
    private static void clear(ICuriosItemHandler handler) {
        for (ICurioStacksHandler stacksHandler : handler.getCurios().values()) {
            var stacks = stacksHandler.getStacks();
            for (int slot = 0; slot < stacks.getSlots(); slot++) {
                stacks.setStackInSlot(slot, ItemStack.EMPTY);
            }
            var cosmetics = stacksHandler.getCosmeticStacks();
            for (int slot = 0; slot < cosmetics.getSlots(); slot++) {
                cosmetics.setStackInSlot(slot, ItemStack.EMPTY);
            }
        }
    }
}
