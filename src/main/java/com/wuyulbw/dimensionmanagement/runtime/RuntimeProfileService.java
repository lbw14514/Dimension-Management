package com.wuyulbw.dimensionmanagement.runtime;

import com.wuyulbw.dimensionmanagement.config.DimensionConfig;
import com.wuyulbw.dimensionmanagement.config.DimensionConfigLoader;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.resources.Identifier;

public final class RuntimeProfileService {
    private static volatile Map<Identifier, Boolean> structures = Map.of();

    private RuntimeProfileService() {
    }

    public static void apply(DimensionConfigLoader.LoadResult result) {
        Map<Identifier, Boolean> next = new HashMap<>();
        for (Map.Entry<Identifier, DimensionConfig> entry : result.dimensions().entrySet()) {
            next.put(entry.getKey(), entry.getValue().structures());
        }
        structures = Map.copyOf(next);
    }

    public static boolean structuresEnabled(Identifier dimension) {
        return structures.getOrDefault(dimension, true);
    }
}
