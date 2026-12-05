package com.wuyulbw.dimensionmanagement.compat.travel;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.wuyulbw.dimensionmanagement.config.DimensionConfig;
import com.wuyulbw.dimensionmanagement.runtime.RuntimeProfileService;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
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

    private void onTravel(EntityTravelToDimensionEvent event) {
        Entity entity = event.getEntity();
        if (!(entity instanceof ServerPlayer player)) {
            return;
        }
        if (RuntimeProfileService.isSafeMode()) {
            return;
        }
        Identifier source = player.level().dimension().identifier();
        Identifier target = event.getDimension().identifier();
        // 同维度传送不套用跨维度进出开关
        if (source.equals(target)) {
            return;
        }
        // Waystones 传送只走 waystones 开关 other_mods 不参与
        boolean waystone = consumeWaystoneTravel(entity);
        if (allowed(source, target, waystone)) {
            return;
        }
        event.setCanceled(true);
        player.sendOverlayMessage(Component.translatable("dimensionmanagement.message.travel_blocked"));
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
