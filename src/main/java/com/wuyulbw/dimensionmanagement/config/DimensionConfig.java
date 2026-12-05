package com.wuyulbw.dimensionmanagement.config;

import com.google.gson.JsonObject;
import java.nio.file.Path;
import net.minecraft.resources.Identifier;

public record DimensionConfig(
        Identifier id,
        boolean enabled,
        String source,
        boolean override,
        JsonObject dimensionType,
        JsonObject generator,
        String seed,
        JsonObject rules,
        ContentPolicy content,
        JsonObject isolation,
        JsonObject travel,
        Path sourceFile
) {
}
