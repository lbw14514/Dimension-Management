package com.wuyulbw.dimensionmanagement.config;

import java.nio.file.Path;
import net.neoforged.fml.loading.FMLPaths;

public final class ConfigPaths {
    private ConfigPaths() {
    }

    public static Path defaultConfigDir() {
        return FMLPaths.CONFIGDIR.get().resolve("dimension-management");
    }

    public static Path runtimeProfileFile(Path configDir) {
        return configDir.resolve("runtime-dimensions.json");
    }

    public static Path dimensionsDir(Path configDir) {
        return configDir.resolve("dimensions");
    }

    public static Path defaultsFile(Path configDir) {
        return configDir.resolve("_defaults.json");
    }

    public static Path mainFile(Path configDir) {
        return configDir.resolve("config.json");
    }
}
