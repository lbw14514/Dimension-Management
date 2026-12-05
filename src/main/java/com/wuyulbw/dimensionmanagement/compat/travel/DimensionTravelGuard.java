package com.wuyulbw.dimensionmanagement.compat.travel;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.wuyulbw.dimensionmanagement.config.DimensionConfig;
import com.wuyulbw.dimensionmanagement.runtime.RuntimeProfileService;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;

public final class DimensionTravelGuard {
    public void register() {
        NeoForge.EVENT_BUS.addListener(this::onTravel);
    }

    private void onTravel(EntityTravelToDimensionEvent event) {
        Entity entity = event.getEntity();
        if (!(entity instanceof ServerPlayer player)) {
            return;
        }
        Identifier source = player.level().dimension().identifier();
        Identifier target = event.getDimension().identifier();
        if (allowed(source, target)) {
            return;
        }
        event.setCanceled(true);
        player.sendOverlayMessage(Component.translatable("dimensionmanagement.message.travel_blocked"));
    }

    private boolean allowed(Identifier source, Identifier target) {
        DimensionConfig sourceConfig = RuntimeProfileService.dimension(source);
        DimensionConfig targetConfig = RuntimeProfileService.dimension(target);
        if (sourceConfig != null && (!flag(sourceConfig.travel(), "allow_outgoing", true)
                || !flag(sourceConfig.travel(), "other_mods", true))) {
            return false;
        }
        return targetConfig == null || (flag(targetConfig.travel(), "allow_incoming", true)
                && flag(targetConfig.travel(), "other_mods", true));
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
}
