package com.wuyulbw.dimensionmanagement.player;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.Map;
import net.minecraft.world.effect.MobEffectInstance;

public final class PlayerVitalsCodecs {
    public static final Codec<PlayerVitals> VITALS_CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.FLOAT.fieldOf("health").forGetter(PlayerVitals::health),
            Codec.INT.fieldOf("food").forGetter(PlayerVitals::food),
            Codec.FLOAT.fieldOf("saturation").forGetter(PlayerVitals::saturation),
            Codec.INT.fieldOf("xp_level").forGetter(PlayerVitals::xpLevel),
            Codec.FLOAT.fieldOf("xp_progress").forGetter(PlayerVitals::xpProgress),
            Codec.INT.fieldOf("total_xp").forGetter(PlayerVitals::totalXp),
            MobEffectInstance.CODEC.listOf().optionalFieldOf("effects", List.of()).forGetter(PlayerVitals::effects)
    ).apply(instance, PlayerVitals::new));

    public static final Codec<Map<String, PlayerVitals>> MAP_CODEC = Codec
            .unboundedMap(Codec.STRING, VITALS_CODEC);

    private PlayerVitalsCodecs() {
    }

    public record PlayerVitals(
            float health,
            int food,
            float saturation,
            int xpLevel,
            float xpProgress,
            int totalXp,
            List<MobEffectInstance> effects
    ) {
    }
}
