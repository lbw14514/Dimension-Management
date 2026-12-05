package com.wuyulbw.dimensionmanagement.compat.mekanism;

import com.wuyulbw.dimensionmanagement.compat.network.NetworkPolicy;
import java.util.Locale;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

public final class MekanismCompat {
    public void register() {
        NeoForge.EVENT_BUS.addListener(this::onRightClickBlock);
        NeoForge.EVENT_BUS.addListener(this::onRightClickItem);
    }

    private void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        Identifier blockId = BuiltInRegistries.BLOCK.getKey(event.getLevel().getBlockState(event.getPos()).getBlock());
        if (isQio(blockId) && !NetworkPolicy.allowsNetwork(player.level(), "items")) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.FAIL);
        }
    }

    private void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        Identifier itemId = BuiltInRegistries.ITEM.getKey(event.getItemStack().getItem());
        if (isQio(itemId) && !NetworkPolicy.allowsNetwork(player.level(), "items")) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.FAIL);
        }
    }

    private boolean isQio(Identifier id) {
        return id != null
                && "mekanism".equals(id.getNamespace())
                && id.getPath().toLowerCase(Locale.ROOT).contains("qio");
    }
}
