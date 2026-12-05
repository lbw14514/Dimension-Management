package com.wuyulbw.dimensionmanagement.config;

import java.nio.file.Path;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class ConfigService {
    private static final Logger LOGGER = LoggerFactory.getLogger(ConfigService.class);

    private final Path configDir;
    private volatile DimensionConfigLoader.LoadResult result;

    public ConfigService() {
        this(ConfigPaths.defaultConfigDir());
    }

    public ConfigService(Path configDir) {
        this.configDir = configDir.toAbsolutePath().normalize();
        this.result = new DimensionConfigLoader(this.configDir).load();
    }

    public Path configDir() {
        return configDir;
    }

    public DimensionConfigLoader.LoadResult result() {
        return result;
    }

    public DimensionConfigLoader.LoadResult reload() {
        DimensionConfigLoader.LoadResult loaded = new DimensionConfigLoader(configDir).load();
        this.result = loaded;
        if (loaded.hasErrors()) {
            LOGGER.warn("维度配置有 {} 个错误", loaded.errors().size());
            for (String error : loaded.errors()) {
                LOGGER.warn("配置错误: {}", error);
            }
        } else {
            LOGGER.info("维度配置加载完成，共 {} 个维度", loaded.dimensions().size());
        }
        return loaded;
    }
}
