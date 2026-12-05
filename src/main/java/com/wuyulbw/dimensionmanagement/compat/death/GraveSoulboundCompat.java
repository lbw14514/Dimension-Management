package com.wuyulbw.dimensionmanagement.compat.death;

import com.wuyulbw.dimensionmanagement.content.InventorySanitizer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

public final class GraveSoulboundCompat {
    private final InventorySanitizer sanitizer;

    public GraveSoulboundCompat(InventorySanitizer sanitizer) {
        this.sanitizer = sanitizer;
    }

    public void register() {
        // 墓碑和灵魂绑定会在 Clone 里搬物品，最后再按目标维度清一遍
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, this::onClone);
    }

    private void onClone(PlayerEvent.Clone event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            sanitizer.sanitize(player);
        }
    }
}
