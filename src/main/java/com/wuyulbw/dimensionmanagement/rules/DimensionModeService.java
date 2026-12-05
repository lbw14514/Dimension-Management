package com.wuyulbw.dimensionmanagement.rules;

import com.google.gson.JsonElement;
import com.wuyulbw.dimensionmanagement.config.ConfigService;
import com.wuyulbw.dimensionmanagement.config.DimensionConfig;
import com.wuyulbw.dimensionmanagement.runtime.RuntimeProfileService;
import java.util.Locale;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

public final class DimensionModeService {
    private final ConfigService configService;

    public DimensionModeService(ConfigService configService) {
        this.configService = configService;
    }

    public void register() {
        NeoForge.EVENT_BUS.addListener(this::onLoggedIn);
        NeoForge.EVENT_BUS.addListener(this::onChangedDimension);
    }

    private void onLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            apply(player);
        }
    }

    private void onChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            apply(player);
        }
    }

    private void apply(ServerPlayer player) {
        if (RuntimeProfileService.isSafeMode()) {
            return;
        }
        DimensionConfig config = configService.result().dimensions().get(
                player.level().dimension().identifier()
        );
        if (config == null) {
            return;
        }
        // 禁用的维度不切换游戏模式
        if (!config.enabled()) {
            return;
        }
        JsonElement element = config.rules().get("game_mode");
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
            return;
        }
        GameType mode = switch (element.getAsString().toLowerCase(Locale.ROOT)) {
            case "survival" -> GameType.SURVIVAL;
            case "creative" -> GameType.CREATIVE;
            case "adventure" -> GameType.ADVENTURE;
            case "spectator" -> GameType.SPECTATOR;
            default -> null;
        };
        if (mode != null) {
            player.setGameMode(mode);
        }
    }
}
