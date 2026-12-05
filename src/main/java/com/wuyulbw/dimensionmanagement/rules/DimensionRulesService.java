package com.wuyulbw.dimensionmanagement.rules;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.wuyulbw.dimensionmanagement.DimensionManagement;
import com.wuyulbw.dimensionmanagement.config.DimensionConfig;
import com.wuyulbw.dimensionmanagement.config.DimensionConfigLoader;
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
            JsonObject ruleConfig = config.rules();
            JsonElement gameRulesElement = ruleConfig.get("gamerules");
            if (gameRulesElement != null
                    && gameRulesElement.isJsonObject()
                    && gameRulesElement.getAsJsonObject().size() > 0) {
                GameRules dimensionRules = server.getGameRules().copy(server.getWorldData().enabledFeatures());
                applyGameRules(dimensionRules, gameRulesElement.getAsJsonObject(), config.id());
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
        return rules.get(dimension);
    }

    public static Difficulty difficultyFor(Identifier dimension) {
        return difficulties.get(dimension);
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
