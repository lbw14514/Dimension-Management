package com.wuyulbw.dimensionmanagement.player;

import com.wuyulbw.dimensionmanagement.DimensionManagement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

public final class PlayerVitalsStore {
    private static final DeferredRegister<AttachmentType<?>> ATTACHMENT_TYPES = DeferredRegister.create(
            NeoForgeRegistries.Keys.ATTACHMENT_TYPES,
            DimensionManagement.MOD_ID
    );

    public static final Supplier<AttachmentType<Map<String, PlayerVitalsCodecs.PlayerVitals>>> VITALS_STATE =
            ATTACHMENT_TYPES.register("player_vitals", () -> AttachmentType
                    .builder(PlayerVitalsStore::newState)
                    .serialize(PlayerVitalsCodecs.MAP_CODEC.fieldOf("vitals"))
                    .copyOnDeath()
                    .build());

    private PlayerVitalsStore() {
    }

    public static void register(IEventBus modEventBus) {
        ATTACHMENT_TYPES.register(modEventBus);
    }

    public static void save(ServerPlayer player, Identifier dimension, PlayerVitalsCodecs.PlayerVitals vitals) {
        Map<String, PlayerVitalsCodecs.PlayerVitals> states = new LinkedHashMap<>(
                player.getData(VITALS_STATE.get())
        );
        states.put(dimension.toString(), vitals);
        player.setData(VITALS_STATE.get(), states);
    }

    public static boolean contains(ServerPlayer player, Identifier dimension) {
        return player.getData(VITALS_STATE.get()).containsKey(dimension.toString());
    }

    public static PlayerVitalsCodecs.PlayerVitals load(ServerPlayer player, Identifier dimension) {
        return player.getData(VITALS_STATE.get()).get(dimension.toString());
    }

    public static PlayerVitalsCodecs.PlayerVitals snapshot(ServerPlayer player) {
        float health = player.isDeadOrDying() ? player.getMaxHealth() : player.getHealth();
        List<MobEffectInstance> effects = new ArrayList<>();
        for (MobEffectInstance effect : player.getActiveEffects()) {
            effects.add(new MobEffectInstance(effect));
        }
        return new PlayerVitalsCodecs.PlayerVitals(
                health,
                player.getFoodData().getFoodLevel(),
                player.getFoodData().getSaturationLevel(),
                player.experienceLevel,
                player.experienceProgress,
                player.totalExperience,
                List.copyOf(effects)
        );
    }

    public static void apply(ServerPlayer player, PlayerVitalsCodecs.PlayerVitals vitals) {
        player.setHealth(Math.max(1.0F, Math.min(vitals.health(), player.getMaxHealth())));
        player.getFoodData().setFoodLevel(vitals.food());
        player.getFoodData().setSaturation(vitals.saturation());
        player.experienceLevel = vitals.xpLevel();
        player.experienceProgress = vitals.xpProgress();
        player.totalExperience = vitals.totalXp();

        for (MobEffectInstance effect : List.copyOf(player.getActiveEffects())) {
            player.removeEffect(effect.getEffect());
        }
        for (MobEffectInstance effect : vitals.effects()) {
            player.addEffect(new MobEffectInstance(effect));
        }
    }

    public static PlayerVitalsCodecs.PlayerVitals defaultVitals(ServerPlayer player) {
        return new PlayerVitalsCodecs.PlayerVitals(
                player.getMaxHealth(),
                20,
                5.0F,
                0,
                0.0F,
                0,
                List.of()
        );
    }

    private static Map<String, PlayerVitalsCodecs.PlayerVitals> newState() {
        return new LinkedHashMap<>();
    }
}
