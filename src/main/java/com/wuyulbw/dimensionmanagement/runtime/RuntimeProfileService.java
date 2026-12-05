package com.wuyulbw.dimensionmanagement.runtime;

import com.wuyulbw.dimensionmanagement.config.DimensionConfig;
import com.wuyulbw.dimensionmanagement.config.DimensionConfigLoader;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.resources.Identifier;

public final class RuntimeProfileService {
    private static volatile Map<Identifier, Boolean> structures = Map.of();
    private static volatile Map<Identifier, DimensionConfig> dimensions = Map.of();
    private static volatile boolean safeMode;

    private RuntimeProfileService() {
    }

    public static void setSafeMode(boolean value) {
        safeMode = value;
    }

    public static boolean isSafeMode() {
        return safeMode;
    }

    public static void apply(DimensionConfigLoader.LoadResult result) {
        Map<Identifier, Boolean> next = new HashMap<>();
        for (Map.Entry<Identifier, DimensionConfig> entry : result.dimensions().entrySet()) {
            next.put(entry.getKey(), entry.getValue().structures());
        }
        structures = Map.copyOf(next);
        dimensions = Map.copyOf(result.dimensions());
    }

    public static DimensionConfig dimension(Identifier id) {
        return dimensions.get(id);
    }

    public static boolean structuresEnabled(Identifier dimension) {
        if (safeMode) {
            return true;
        }
        return structures.getOrDefault(dimension, true);
    }
}
