package com.wuyulbw.dimensionmanagement.rules;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.wuyulbw.dimensionmanagement.DimensionManagement;
import com.wuyulbw.dimensionmanagement.config.DimensionConfig;
import com.wuyulbw.dimensionmanagement.config.DimensionConfigLoader;
import com.wuyulbw.dimensionmanagement.config.PlayerStatePolicy;
import com.wuyulbw.dimensionmanagement.runtime.RuntimeProfileService;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.gamerules.GameRule;
import net.minecraft.world.level.gamerules.GameRuleType;
import net.minecraft.world.level.gamerules.GameRules;

public final class DimensionRulesService {
    private static volatile Map<Identifier, GameRules> rules = Map.of();
    private static volatile Map<Identifier, Difficulty> difficulties = Map.of();

    private DimensionRulesService() {
    }

    public static void reload(MinecraftServer server, DimensionConfigLoader.LoadResult result) {
        Map<Identifier, GameRules> newRules = new HashMap<>();
        Map<Identifier, Difficulty> newDifficulties = new HashMap<>();

        for (DimensionConfig config : result.dimensions().values()) {
            // 禁用的维度不参与运行时规则 否则会覆盖全局设置
            if (!config.enabled()) {
                continue;
            }
            JsonObject ruleConfig = config.rules();
            JsonElement gameRulesElement = ruleConfig.get("gamerules");
            boolean hasGameRules = gameRulesElement != null
                    && gameRulesElement.isJsonObject()
                    && gameRulesElement.getAsJsonObject().size() > 0;
            JsonElement spawnElement = ruleConfig.get("spawn");
            JsonObject spawn = spawnElement != null && spawnElement.isJsonObject()
                    ? spawnElement.getAsJsonObject()
                    : null;
            boolean hasSpawnRules = hasSpawnRules(spawn);
            PlayerStatePolicy state = config.state();
            boolean hasNaturalRegeneration = state != null && state.naturalRegeneration() != null;
            if (hasGameRules || hasSpawnRules || hasNaturalRegeneration) {
                GameRules dimensionRules = server.getGameRules().copy(server.getWorldData().enabledFeatures());
                if (hasGameRules) {
                    applyGameRules(dimensionRules, gameRulesElement.getAsJsonObject(), config.id());
                }
                if (hasSpawnRules) {
                    applySpawnRules(dimensionRules, spawn);
                }
                if (hasNaturalRegeneration) {
                    // 26.1.2 规则 ID 是 snake_case，老版本是 camelCase，两个都试
                    applyBooleanRule(
                            dimensionRules,
                            new JsonPrimitive(state.naturalRegeneration()),
                            "natural_health_regeneration",
                            "naturalHealthRegeneration",
                            "natural_regeneration"
                    );
                }
                newRules.put(config.id(), dimensionRules);
            }

            JsonElement difficultyElement = ruleConfig.get("difficulty");
            if (difficultyElement != null && difficultyElement.isJsonPrimitive()
                    && difficultyElement.getAsJsonPrimitive().isString()) {
                String value = difficultyElement.getAsString();
                if (!"inherit".equalsIgnoreCase(value)) {
                    Difficulty difficulty = Difficulty.byName(value.toLowerCase(Locale.ROOT));
                    if (difficulty == null) {
                        DimensionManagement.LOGGER.warn("维度 {} 的难度 {} 无效", config.id(), value);
                    } else {
                        newDifficulties.put(config.id(), difficulty);
                    }
                }
            }
        }

        rules = Map.copyOf(newRules);
        difficulties = Map.copyOf(newDifficulties);
    }

    public static GameRules rulesFor(Identifier dimension) {
        if (RuntimeProfileService.isSafeMode()) {
            return null;
        }
        return rules.get(dimension);
    }

    public static Difficulty difficultyFor(Identifier dimension) {
        if (RuntimeProfileService.isSafeMode()) {
            return null;
        }
        return difficulties.get(dimension);
    }

    private static boolean hasSpawnRules(JsonObject spawn) {
        return spawn != null
                && (spawn.has("monsters")
                || spawn.has("patrols")
                || spawn.has("phantoms")
                || spawn.has("wandering_traders"));
    }

    private static void applySpawnRules(GameRules target, JsonObject spawn) {
        applyBooleanRule(target, spawn.get("monsters"), "spawn_monsters", "doMobSpawning");
        applyBooleanRule(target, spawn.get("patrols"), "spawn_patrols", "do_patrol_spawning", "doPatrolSpawning");
        applyBooleanRule(target, spawn.get("phantoms"), "spawn_phantoms", "do_insomnia", "doInsomnia");
        applyBooleanRule(
                target,
                spawn.get("wandering_traders"),
                "spawn_wandering_traders",
                "do_trader_spawning",
                "doTraderSpawning"
        );
    }

    private static void applyBooleanRule(GameRules target, JsonElement value, String... names) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean()) {
            return;
        }
        GameRule<?> rule = findRule(names);
        if (rule == null || rule.gameRuleType() != GameRuleType.BOOL) {
            return;
        }
        @SuppressWarnings("unchecked")
        GameRule<Boolean> booleanRule = (GameRule<Boolean>) rule;
        target.set(booleanRule, value.getAsBoolean(), null);
    }

    private static GameRule<?> findRule(String... names) {
        for (String name : names) {
            Identifier id = Identifier.tryParse("minecraft:" + name);
            GameRule<?> rule = id == null ? null : BuiltInRegistries.GAME_RULE.getValue(id);
            if (rule != null) {
                return rule;
            }
        }
        return null;
    }

    private static void applyGameRules(GameRules target, JsonObject values, Identifier dimension) {
        for (String key : values.keySet()) {
            Identifier id = Identifier.tryParse(key);
            GameRule<?> rule = id == null ? null : BuiltInRegistries.GAME_RULE.getValue(id);
            if (rule == null) {
                DimensionManagement.LOGGER.warn("维度 {} 的未知游戏规则 {}", dimension, key);
                continue;
            }

            JsonElement value = values.get(key);
            try {
                if (rule.gameRuleType() == GameRuleType.BOOL) {
                    @SuppressWarnings("unchecked")
                    GameRule<Boolean> booleanRule = (GameRule<Boolean>) rule;
                    target.set(booleanRule, value.getAsBoolean(), null);
                } else {
                    @SuppressWarnings("unchecked")
                    GameRule<Integer> integerRule = (GameRule<Integer>) rule;
                    target.set(integerRule, value.getAsInt(), null);
                }
            } catch (RuntimeException exception) {
                DimensionManagement.LOGGER.warn("维度 {} 的游戏规则 {} 值无效: {}", dimension, key, value);
            }
        }
    }
}
