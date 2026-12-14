package com.wuyulbw.dimensionmanagement.player;

import com.wuyulbw.dimensionmanagement.config.ConfigService;
import com.wuyulbw.dimensionmanagement.config.DimensionConfig;
import com.wuyulbw.dimensionmanagement.config.PlayerStatePolicy;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.MobEffectEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

public final class PlayerStateService {
    private static final int SWEEP_INTERVAL_TICKS = 20;

    private final ConfigService configService;
    private int tickCounter;

    public PlayerStateService(ConfigService configService) {
        this.configService = configService;
    }

    public void register() {
        NeoForge.EVENT_BUS.addListener(this::onLoggedIn);
        // 低于 PlayerVitalsService：先让它套目标维度状态，再按本维度规则剔除被禁效果
        NeoForge.EVENT_BUS.addListener(EventPriority.LOW, this::onChangedDimension);
        NeoForge.EVENT_BUS.addListener(this::onEffectApplicable);
        NeoForge.EVENT_BUS.addListener(this::onServerTick);
    }

    private void onLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            stripDenied(player);
        }
    }

    private void onChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            stripDenied(player);
        }
    }

    private void onEffectApplicable(MobEffectEvent.Applicable event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        PlayerStatePolicy policy = policyFor(player);
        if (policy == null) {
            return;
        }
        Identifier effectId = BuiltInRegistries.MOB_EFFECT.getKey(
                event.getEffectInstance().getEffect().value()
        );
        if (effectId != null && !policy.effectAllowed(effectId)) {
            event.setResult(MobEffectEvent.Applicable.Result.DO_NOT_APPLY);
        }
    }

    private void onServerTick(ServerTickEvent.Post event) {
        if (++tickCounter % SWEEP_INTERVAL_TICKS != 0) {
            return;
        }
        MinecraftServer server = event.getServer();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            stripDenied(player);
        }
    }

    private void stripDenied(ServerPlayer player) {
        PlayerStatePolicy policy = policyFor(player);
        if (policy == null || (policy.effectAllow().isEmpty() && policy.effectDeny().isEmpty())) {
            return;
        }
        for (MobEffectInstance effect : List.copyOf(player.getActiveEffects())) {
            Identifier effectId = BuiltInRegistries.MOB_EFFECT.getKey(effect.getEffect().value());
            if (effectId != null && !policy.effectAllowed(effectId)) {
                player.removeEffect(effect.getEffect());
            }
        }
    }

    private PlayerStatePolicy policyFor(ServerPlayer player) {
        if (configService.isSafeMode()) {
            return null;
        }
        DimensionConfig config = configService.result().dimensions().get(
                player.level().dimension().identifier()
        );
        return config == null ? null : config.state();
    }
}
