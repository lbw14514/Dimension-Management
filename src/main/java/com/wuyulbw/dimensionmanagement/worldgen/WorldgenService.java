package com.wuyulbw.dimensionmanagement.worldgen;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class WorldgenService {
    private static final Logger LOGGER = LoggerFactory.getLogger(WorldgenService.class);

    private static volatile Map<Identifier, Boolean> structures = Map.of();

    private WorldgenService() {
    }

    public static void reload(MinecraftServer server) {
        Path worldDir = server.getWorldPath(LevelResource.ROOT);
        Path worldFile = WorldgenOverrides.worldFile(worldDir);
        Path globalFile = WorldgenOverrides.globalFile();
        boolean hasWorldFile = Files.isRegularFile(worldFile);
        Map<Identifier, Boolean> loaded = WorldgenOverrides.read(hasWorldFile ? worldFile : globalFile);

        // 世界第一次启动时冻结世界生成开关，之后只认世界自己的一份
        if (!hasWorldFile && Files.isRegularFile(globalFile)) {
            try {
                WorldgenOverrides.write(worldFile, loaded);
                LOGGER.info("已把世界生成开关冻结到 {}", worldFile);
            } catch (IOException exception) {
                LOGGER.warn("无法写入世界生成开关 {}: {}", worldFile, exception.getMessage());
            }
        }

        structures = Map.copyOf(loaded);
        LOGGER.info("世界生成结构开关已加载 {} 个维度", structures.size());
    }

    public static boolean structuresEnabled(Identifier dimension) {
        return structures.getOrDefault(dimension, true);
    }

    public static Boolean structureOverride(Identifier dimension) {
        return structures.get(dimension);
    }
}
