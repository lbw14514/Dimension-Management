package com.wuyulbw.dimensionmanagement.player;

import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

public final class PlayerVitalsService {
    public void register() {
        NeoForge.EVENT_BUS.addListener(this::onLoggedIn);
        NeoForge.EVENT_BUS.addListener(this::onLoggedOut);
        NeoForge.EVENT_BUS.addListener(this::onChangedDimension);
        NeoForge.EVENT_BUS.addListener(this::onClone);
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
        Identifier from = event.getFrom().identifier();
        Identifier to = event.getTo().identifier();
        PlayerVitalsStore.save(player, from, PlayerVitalsStore.snapshot(player));
        applyTarget(player, to);
    }

    private void onClone(PlayerEvent.Clone event) {
        if (!(event.getOriginal() instanceof ServerPlayer original)
                || !(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }

        Identifier from = original.level().dimension().identifier();
        Identifier to = player.level().dimension().identifier();

        PlayerVitalsCodecs.PlayerVitals sourceVitals;
        if (event.isWasDeath()) {
            sourceVitals = PlayerVitalsStore.snapshot(player);
        } else {
            sourceVitals = PlayerVitalsStore.snapshot(original);
        }
        PlayerVitalsStore.save(original, from, sourceVitals);
        PlayerVitalsStore.save(player, from, sourceVitals);
        applyTarget(player, to);
    }

    private void ensureLoaded(ServerPlayer player) {
        Identifier dimension = player.level().dimension().identifier();
        if (PlayerVitalsStore.contains(player, dimension)) {
            PlayerVitalsStore.apply(player, PlayerVitalsStore.load(player, dimension));
        } else {
            PlayerVitalsStore.save(player, dimension, PlayerVitalsStore.snapshot(player));
        }
    }

    private void applyTarget(ServerPlayer player, Identifier target) {
        if (PlayerVitalsStore.contains(player, target)) {
            PlayerVitalsStore.apply(player, PlayerVitalsStore.load(player, target));
        } else {
            PlayerVitalsStore.apply(player, PlayerVitalsStore.defaultVitals(player));
        }
    }

    private void saveCurrent(ServerPlayer player, Identifier dimension) {
        PlayerVitalsStore.save(player, dimension, PlayerVitalsStore.snapshot(player));
    }
}
