package com.wuyulbw.dimensionmanagement.datapack;

import com.wuyulbw.dimensionmanagement.config.ConfigService;
import java.nio.file.Path;
import java.util.List;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

public final class DatapackService {
    private final ConfigService configService;

    public DatapackService(ConfigService configService) {
        this.configService = configService;
    }

    public DatapackGenerator.GenerationResult generate(MinecraftServer server) {
        Path worldDir = server.getWorldPath(LevelResource.ROOT);
        if (!configService.canGenerateDatapack()) {
            // 空结果会把已有数据包维度当成过期文件删掉 安全模式下必须直接拒绝
            return new DatapackGenerator.GenerationResult(
                    DatapackGenerator.packDirectory(worldDir),
                    0,
                    List.of("安全模式或首次配置加载失败 拒绝生成数据包")
            );
        }
        return DatapackGenerator.generate(
                worldDir,
                configService.result().dimensions().values(),
                server.registryAccess()
        );
    }
}
