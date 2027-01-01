package com.wuyulbw.dimensionmanagement.compat.travel;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.wuyulbw.dimensionmanagement.config.ContentPolicy;
import com.wuyulbw.dimensionmanagement.config.DimensionConfig;
import com.wuyulbw.dimensionmanagement.runtime.RuntimeProfileService;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.Set;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;

public final class DimensionTravelGuard {
    // Waystones 的 teleportEntity 同步先发 Pre 再 teleportTo 最后发 Post 用线程标记区分来源
    private static final ThreadLocal<Set<Entity>> WAYSTONE_TRAVEL = ThreadLocal.withInitial(
            () -> Collections.newSetFromMap(new IdentityHashMap<Entity, Boolean>())
    );

    public static void markWaystoneTravel(Entity entity) {
        WAYSTONE_TRAVEL.get().add(entity);
    }

    public static void unmarkWaystoneTravel(Entity entity) {
        Set<Entity> entities = WAYSTONE_TRAVEL.get();
        entities.remove(entity);
        if (entities.isEmpty()) {
            WAYSTONE_TRAVEL.remove();
        }
    }

    public void register() {
        NeoForge.EVENT_BUS.addListener(this::onTravel);
    }

    // 权限等级 4 的管理员跳过全部跨维度传送拦截
    public static boolean isTravelExempt(ServerPlayer player) {
        return player.permissions().hasPermission(Permissions.COMMANDS_OWNER);
    }

    private void onTravel(EntityTravelToDimensionEvent event) {
        Entity entity = event.getEntity();
        if (RuntimeProfileService.isSafeMode()) {
            return;
        }
        Identifier source = entity.level().dimension().identifier();
        Identifier target = event.getDimension().identifier();
        // 同维度传送不套用跨维度进出开关
        if (source.equals(target)) {
            return;
        }
        if (!(entity instanceof ServerPlayer player)) {
            // 非玩家实体：目标维度拒绝该类型、乘客、载具或掉落物顶层物品就拦
            if (partyDeniedInTarget(entity, target)) {
                event.setCanceled(true);
            }
            return;
        }
        // Waystones 传送只走 waystones 开关 other_mods 不参与
        boolean waystone = consumeWaystoneTravel(entity);
        // OP 4 管理员免禁 标记先消费避免残留
        if (isTravelExempt(player)) {
            return;
        }
        if (!allowed(source, target, waystone)) {
            event.setCanceled(true);
            player.sendOverlayMessage(Component.translatable("dimensionmanagement.message.travel_blocked"));
            return;
        }
        // 玩家带着目标维度拒绝的载具或乘客也不允许进
        if (partyDeniedInTarget(entity, target)) {
            event.setCanceled(true);
            player.sendOverlayMessage(Component.translatable("dimensionmanagement.message.travel_blocked"));
        }
    }

    // 递归检查实体本身、乘客、载具；掉落物再看顶层物品是否被目标维度拒绝
    private static boolean partyDeniedInTarget(Entity entity, Identifier target) {
        DimensionConfig config = RuntimeProfileService.dimension(target);
        if (config == null || config.content() == null) {
            return false;
        }
        Set<Entity> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        Deque<Entity> pending = new ArrayDeque<>();
        pending.add(entity);
        while (!pending.isEmpty()) {
            Entity current = pending.poll();
            if (!visited.add(current)) {
                continue;
            }
            Identifier typeId = BuiltInRegistries.ENTITY_TYPE.getKey(current.getType());
            if (typeId != null && !allowedContent(config, typeId, "entities")) {
                return true;
            }
            if (current instanceof ItemEntity itemEntity && !itemEntity.getItem().isEmpty()) {
                Identifier itemId = BuiltInRegistries.ITEM.getKey(itemEntity.getItem().getItem());
                if (itemId != null && !allowedContent(config, itemId, "items")) {
                    return true;
                }
            }
            pending.addAll(current.getPassengers());
            Entity vehicle = current.getVehicle();
            if (vehicle != null) {
                pending.add(vehicle);
            }
        }
        return false;
    }

    private static boolean allowedContent(DimensionConfig config, Identifier id, String category) {
        return config.content().resolve(id, category).rule() == ContentPolicy.Rule.ALLOW;
    }

    private boolean allowed(Identifier source, Identifier target, boolean waystone) {
        DimensionConfig sourceConfig = RuntimeProfileService.dimension(source);
        DimensionConfig targetConfig = RuntimeProfileService.dimension(target);
        if (sourceConfig != null && !outgoingAllowed(sourceConfig.travel(), waystone)) {
            return false;
        }
        return targetConfig == null || incomingAllowed(targetConfig.travel(), waystone);
    }

    private boolean outgoingAllowed(JsonObject travel, boolean waystone) {
        if (!flag(travel, "allow_outgoing", true)) {
            return false;
        }
        return waystone ? waystonesEnabled(travel) : flag(travel, "other_mods", true);
    }

    private boolean incomingAllowed(JsonObject travel, boolean waystone) {
        if (!flag(travel, "allow_incoming", true)) {
            return false;
        }
        return waystone ? waystonesEnabled(travel) : flag(travel, "other_mods", true);
    }

    private boolean flag(JsonObject travel, String key, boolean fallback) {
        if (travel == null) {
            return fallback;
        }
        JsonElement element = travel.get(key);
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isBoolean()) {
            return fallback;
        }
        return element.getAsBoolean();
    }

    private boolean waystonesEnabled(JsonObject travel) {
        if (travel == null) {
            return true;
        }
        JsonElement element = travel.get("waystones");
        if (element == null) {
            return true;
        }
        if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isBoolean()) {
            return element.getAsBoolean();
        }
        if (element.isJsonObject()) {
            JsonElement enabled = element.getAsJsonObject().get("enabled");
            if (enabled != null && enabled.isJsonPrimitive() && enabled.getAsJsonPrimitive().isBoolean()) {
                return enabled.getAsBoolean();
            }
        }
        return true;
    }

    private static boolean consumeWaystoneTravel(Entity entity) {
        Set<Entity> entities = WAYSTONE_TRAVEL.get();
        boolean marked = entities.remove(entity);
        if (entities.isEmpty()) {
            WAYSTONE_TRAVEL.remove();
        }
        return marked;
    }
}
