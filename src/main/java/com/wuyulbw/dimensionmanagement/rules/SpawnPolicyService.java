package com.wuyulbw.dimensionmanagement.rules;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.wuyulbw.dimensionmanagement.config.ConfigService;
import com.wuyulbw.dimensionmanagement.config.DimensionConfig;
import com.wuyulbw.dimensionmanagement.content.ContentPolicyService;
import com.wuyulbw.dimensionmanagement.runtime.RuntimeProfileService;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.FinalizeSpawnEvent;

public final class SpawnPolicyService {
    private final ConfigService configService;

    public SpawnPolicyService(ConfigService configService) {
        this.configService = configService;
    }

    public void register() {
        NeoForge.EVENT_BUS.addListener(this::onFinalizeSpawn);
    }

    private void onFinalizeSpawn(FinalizeSpawnEvent event) {
        if (RuntimeProfileService.isSafeMode()) {
            return;
        }
        Mob mob = event.getEntity();
        Level level = mob.level();
        if (level.isClientSide()) {
            return;
        }
        DimensionConfig config = configService.result().dimensions().get(level.dimension().identifier());
        if (config == null) {
            return;
        }
        Identifier biomeId = level.getBiome(mob.blockPosition()).unwrapKey()
                .map(key -> key.identifier())
                .orElse(null);
        if (biomeId != null && !ContentPolicyService.allowed(level, biomeId, "biomes")) {
            event.setSpawnCancelled(true);
            return;
        }
        // 刷怪规则属于运行时规则 禁用的维度不应用 内容策略仍按配置过滤
        if (!config.enabled()) {
            return;
        }

        JsonElement spawnElement = config.rules().get("spawn");
        if (spawnElement == null || !spawnElement.isJsonObject()) {
            return;
        }
        JsonObject spawn = spawnElement.getAsJsonObject();
        MobCategory category = mob.getType().getCategory();
        if (category == MobCategory.MONSTER) {
            if (Boolean.FALSE.equals(optionalBoolean(spawn, "monsters"))) {
                event.setSpawnCancelled(true);
            }
        } else if (isAnimal(category)) {
            if (Boolean.FALSE.equals(optionalBoolean(spawn, "animals"))) {
                event.setSpawnCancelled(true);
            }
        }
    }

    private static boolean isAnimal(MobCategory category) {
        return category == MobCategory.CREATURE
                || category == MobCategory.AMBIENT
                || category == MobCategory.AXOLOTLS
                || category == MobCategory.UNDERGROUND_WATER_CREATURE
                || category == MobCategory.WATER_CREATURE
                || category == MobCategory.WATER_AMBIENT;
    }

    private static Boolean optionalBoolean(JsonObject object, String key) {
        JsonElement element = object.get(key);
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isBoolean()) {
            return null;
        }
        return element.getAsBoolean();
    }
}
