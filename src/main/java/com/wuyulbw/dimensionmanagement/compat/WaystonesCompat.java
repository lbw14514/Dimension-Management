package com.wuyulbw.dimensionmanagement.compat;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.wuyulbw.dimensionmanagement.config.ConfigService;
import com.wuyulbw.dimensionmanagement.config.DimensionConfig;
import java.util.List;
import net.blay09.mods.waystones.api.Waystone;
import net.blay09.mods.waystones.api.event.BuildWaystoneSelectionMenuEvent;
import net.blay09.mods.waystones.api.event.WaystoneTeleportEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

public final class WaystonesCompat {
    private static ConfigService configService;

    private WaystonesCompat() {
    }

    public static void register(ConfigService service) {
        configService = service;
        BuildWaystoneSelectionMenuEvent.EVENT.register(WaystonesCompat::onBuildSelection);
        WaystoneTeleportEvent.Before.EVENT.register(WaystonesCompat::onBeforeTeleport);
    }

    private static void onBuildSelection(BuildWaystoneSelectionMenuEvent event) {
        if (!(event.getPlayer() instanceof ServerPlayer player)) {
            return;
        }
        Identifier source = player.level().dimension().identifier();
        List<? extends Waystone> waystones = event.getWaystones();
        waystones.removeIf(waystone -> !isAllowed(source, waystone.getDimension().identifier()));
    }

    private static void onBeforeTeleport(WaystoneTeleportEvent.Before event) {
        Entity entity = event.getContext().getEntity();
        if (!(entity instanceof ServerPlayer player)) {
            return;
        }
        Identifier source = player.level().dimension().identifier();
        Identifier target = event.getContext().getTargetWaystone().getDimension().identifier();
        if (!isAllowed(source, target)) {
            event.setCanceled(true);
            player.sendOverlayMessage(Component.translatable(
                    "dimensionmanagement.message.waystone_blocked"
            ));
        }
    }

    private static boolean isAllowed(Identifier source, Identifier target) {
        DimensionConfig sourceConfig = configService.result().dimensions().get(source);
        DimensionConfig targetConfig = configService.result().dimensions().get(target);

        if (sourceConfig != null) {
            if (!allow(sourceConfig.travel(), "allow_outgoing") || !waystonesEnabled(sourceConfig.travel())) {
                return false;
            }
        }
        if (targetConfig != null) {
            if (!allow(targetConfig.travel(), "allow_incoming") || !waystonesEnabled(targetConfig.travel())) {
                return false;
            }
        }
        return true;
    }

    private static boolean allow(JsonObject travel, String key) {
        JsonElement element = travel.get(key);
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isBoolean()) {
            return true;
        }
        return element.getAsBoolean();
    }

    private static boolean waystonesEnabled(JsonObject travel) {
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
}
