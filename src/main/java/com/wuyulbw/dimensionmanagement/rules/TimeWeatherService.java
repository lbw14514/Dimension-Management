package com.wuyulbw.dimensionmanagement.rules;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.wuyulbw.dimensionmanagement.config.ConfigService;
import com.wuyulbw.dimensionmanagement.config.DimensionConfig;
import com.wuyulbw.dimensionmanagement.runtime.RuntimeProfileService;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.WeatherData;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

public final class TimeWeatherService {
    private static final Map<Identifier, WeatherData> WEATHER = new ConcurrentHashMap<>();
    private static volatile ConfigService configService;

    public TimeWeatherService(ConfigService configService) {
        TimeWeatherService.configService = configService;
    }

    public void register() {
        NeoForge.EVENT_BUS.addListener(this::onLevelTick);
        NeoForge.EVENT_BUS.addListener(this::onServerStopped);
    }

    private void onLevelTick(LevelTickEvent.Post event) {
        if (RuntimeProfileService.isSafeMode()) {
            return;
        }
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        DimensionConfig config = configService.result().dimensions().get(level.dimension().identifier());
        if (config == null) {
            return;
        }
        // 禁用的维度不强制时间
        if (!config.enabled()) {
            return;
        }
        JsonElement time = config.rules().get("time");
        if (time == null || !time.isJsonPrimitive() || !time.getAsJsonPrimitive().isNumber()) {
            return;
        }
        long value = time.getAsLong();
        if (value < 0 || value > 24000) {
            return;
        }
        var clock = level.dimensionTypeRegistration().value().defaultClock().orElse(null);
        if (clock != null) {
            // 坑：维度类型共享时钟时这里会同时改动同钟维度 26.1.2 没有逐维度独立时钟 API
            level.getServer().clockManager().setTotalTicks(clock, value);
        }
    }

    private void onServerStopped(ServerStoppedEvent event) {
        WEATHER.clear();
    }

    public static WeatherData weatherFor(ServerLevel level) {
        ConfigService service = configService;
        if (service == null || RuntimeProfileService.isSafeMode()) {
            return null;
        }
        DimensionConfig config = service.result().dimensions().get(level.dimension().identifier());
        if (config == null || !config.enabled()) {
            WEATHER.remove(level.dimension().identifier());
            return null;
        }
        String mode = weatherMode(config.rules());
        if (mode == null) {
            WEATHER.remove(level.dimension().identifier());
            return null;
        }
        WeatherData data = WEATHER.computeIfAbsent(
                level.dimension().identifier(),
                key -> new WeatherData()
        );
        applyWeather(data, mode);
        return data;
    }

    private static String weatherMode(JsonObject rules) {
        JsonElement weather = rules.get("weather");
        if (weather == null || !weather.isJsonPrimitive() || !weather.getAsJsonPrimitive().isString()) {
            return null;
        }
        String mode = weather.getAsString();
        return switch (mode) {
            case "clear", "rain", "thunder" -> mode;
            default -> null;
        };
    }

    private static void applyWeather(WeatherData data, String mode) {
        switch (mode) {
            case "clear" -> {
                data.setClearWeatherTime(6000);
                data.setRainTime(0);
                data.setThunderTime(0);
                data.setRaining(false);
                data.setThundering(false);
            }
            case "rain" -> {
                data.setClearWeatherTime(0);
                data.setRainTime(6000);
                data.setThunderTime(0);
                data.setRaining(true);
                data.setThundering(false);
            }
            case "thunder" -> {
                data.setClearWeatherTime(0);
                data.setRainTime(6000);
                data.setThunderTime(6000);
                data.setRaining(true);
                data.setThundering(true);
            }
            default -> {
            }
        }
    }
}
