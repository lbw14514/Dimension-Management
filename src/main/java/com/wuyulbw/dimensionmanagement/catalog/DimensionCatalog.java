package com.wuyulbw.dimensionmanagement.catalog;

import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.LevelStem;

public final class DimensionCatalog {
    private DimensionCatalog() {
    }

    public static List<DimensionSummary> snapshot(MinecraftServer server) {
        Registry<LevelStem> stems = server.registryAccess().lookupOrThrow(Registries.LEVEL_STEM);
        Set<Identifier> loadedIds = server.levelKeys().stream()
                .map(ResourceKey<Level>::identifier)
                .collect(Collectors.toSet());

        return stems.keySet().stream()
                .map(id -> {
                    LevelStem stem = stems.getValue(id);
                    String type = stem.type().unwrapKey()
                            .map(typeKey -> typeKey.identifier().toString())
                            .orElse("unknown");
                    return new DimensionSummary(id, loadedIds.contains(id), type);
                })
                .sorted(Comparator.comparing(summary -> summary.id().toString()))
                .toList();
    }
}
