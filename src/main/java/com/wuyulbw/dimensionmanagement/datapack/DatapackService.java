package com.wuyulbw.dimensionmanagement.datapack;

import com.wuyulbw.dimensionmanagement.config.ConfigService;
import java.nio.file.Path;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

public final class DatapackService {
    private final ConfigService configService;

    public DatapackService(ConfigService configService) {
        this.configService = configService;
    }

    public DatapackGenerator.GenerationResult generate(MinecraftServer server) {
        Path worldDir = server.getWorldPath(LevelResource.ROOT);
        return DatapackGenerator.generate(
                worldDir,
                configService.result().dimensions().values(),
                server.registryAccess()
        );
    }
}
