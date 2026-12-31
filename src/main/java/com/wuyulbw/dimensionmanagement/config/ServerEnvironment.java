package com.wuyulbw.dimensionmanagement.config;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.gamerules.GameRuleType;
import net.neoforged.fml.ModList;
import net.neoforged.neoforgespi.language.IModInfo;

public record ServerEnvironment(
        String minecraftVersion,
        String neoforgeVersion,
        List<ModEntry> mods,
        List<String> dimensionTypes,
        List<String> noiseSettings,
        List<String> biomePresets,
        List<String> worldPresets,
        List<String> items,
        List<String> blocks,
        List<String> entities,
        List<String> structures,
        List<String> features,
        List<String> biomes,
        List<ExistingDimension> existingDimensions,
        List<GameruleEntry> gamerules
) {
    public record ModEntry(String id, String name, String version) {
    }

    public record ExistingDimension(String id, String dimensionType, boolean loaded) {
    }

    public record GameruleEntry(String id, String type) {
    }

    public static ServerEnvironment capture(MinecraftServer server) {
        String minecraftVersion = "unknown";
        String neoforgeVersion = "unknown";
        List<ModEntry> mods = new ArrayList<>();
        Set<String> seenMods = new java.util.HashSet<>();
        for (IModInfo info : ModList.get().getMods()) {
            String id = info.getModId();
            String version = info.getVersion().toString();
            mods.add(new ModEntry(id, info.getDisplayName(), version));
            seenMods.add(id);
            if ("minecraft".equals(id)) {
                minecraftVersion = version;
            } else if ("neoforge".equals(id)) {
                neoforgeVersion = version;
            }
        }

        // ModList 偶发缺新模组时 用注册表命名空间兜底 保证内容策略能选到
        addMissingNamespaces(mods, seenMods, BuiltInRegistries.ITEM.keySet());
        addMissingNamespaces(mods, seenMods, BuiltInRegistries.BLOCK.keySet());
        addMissingNamespaces(mods, seenMods, BuiltInRegistries.ENTITY_TYPE.keySet());
        mods.sort(Comparator.comparing(ModEntry::id));

        RegistryAccess access = server.registryAccess();
        List<String> dimensionTypes = access.lookupOrThrow(Registries.DIMENSION_TYPE)
                .keySet().stream().map(Identifier::toString).sorted().toList();
        List<String> noiseSettings = access.lookupOrThrow(Registries.NOISE_SETTINGS)
                .keySet().stream().map(Identifier::toString).sorted().toList();
        List<String> biomePresets = access.lookupOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST)
                .keySet().stream().map(Identifier::toString).sorted().toList();
        List<String> worldPresets = access.lookupOrThrow(Registries.WORLD_PRESET)
                .keySet().stream().map(Identifier::toString).sorted().toList();
        List<String> items = BuiltInRegistries.ITEM.keySet().stream()
                .map(Identifier::toString).sorted().toList();
        List<String> blocks = BuiltInRegistries.BLOCK.keySet().stream()
                .map(Identifier::toString).sorted().toList();
        List<String> entities = BuiltInRegistries.ENTITY_TYPE.keySet().stream()
                .map(Identifier::toString).sorted().toList();
        List<String> structures = access.lookupOrThrow(Registries.STRUCTURE)
                .keySet().stream().map(Identifier::toString).sorted().toList();
        List<String> features = access.lookupOrThrow(Registries.FEATURE)
                .keySet().stream().map(Identifier::toString).sorted().toList();
        List<String> biomes = access.lookupOrThrow(Registries.BIOME)
                .keySet().stream().map(Identifier::toString).sorted().toList();

        Registry<LevelStem> stems = access.lookupOrThrow(Registries.LEVEL_STEM);
        Set<Identifier> loaded = server.levelKeys().stream()
                .map(ResourceKey<Level>::identifier)
                .collect(Collectors.toSet());
        List<ExistingDimension> existingDimensions = stems.entrySet().stream()
                .map(entry -> new ExistingDimension(
                        entry.getKey().identifier().toString(),
                        entry.getValue().type().unwrapKey()
                                .map(key -> key.identifier().toString())
                                .orElse("unknown"),
                        loaded.contains(entry.getKey().identifier())
                ))
                .sorted(Comparator.comparing(ExistingDimension::id))
                .toList();

        List<GameruleEntry> gamerules = BuiltInRegistries.GAME_RULE.entrySet().stream()
                .map(entry -> new GameruleEntry(
                        entry.getKey().identifier().toString(),
                        entry.getValue().gameRuleType() == GameRuleType.BOOL ? "bool" : "int"
                ))
                .sorted(Comparator.comparing(GameruleEntry::id))
                .toList();

        return new ServerEnvironment(
                minecraftVersion,
                neoforgeVersion,
                List.copyOf(mods),
                dimensionTypes,
                noiseSettings,
                biomePresets,
                worldPresets,
                items,
                blocks,
                entities,
                structures,
                features,
                biomes,
                existingDimensions,
                gamerules
        );
    }

    // 把注册表里出现但 ModList 没列出的命名空间补进 mods
    static void addMissingNamespaces(
            List<ModEntry> mods,
            Set<String> seen,
            Collection<Identifier> ids
    ) {
        for (Identifier id : ids) {
            String namespace = id.getNamespace();
            if ("minecraft".equals(namespace) || "neoforge".equals(namespace)
                    || !seen.add(namespace)) {
                continue;
            }
            mods.add(new ModEntry(namespace, namespace, ""));
        }
    }

    public JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("minecraft_version", minecraftVersion);
        json.addProperty("neoforge_version", neoforgeVersion);

        JsonArray modArray = new JsonArray();
        for (ModEntry mod : mods) {
            JsonObject modJson = new JsonObject();
            modJson.addProperty("id", mod.id());
            modJson.addProperty("name", mod.name());
            modJson.addProperty("version", mod.version());
            modArray.add(modJson);
        }
        json.add("mods", modArray);

        json.add("dimension_types", strings(dimensionTypes));
        json.add("noise_settings", strings(noiseSettings));
        json.add("biome_presets", strings(biomePresets));
        json.add("world_presets", strings(worldPresets));
        json.add("items", strings(items));
        json.add("blocks", strings(blocks));
        json.add("entities", strings(entities));
        json.add("structures", strings(structures));
        json.add("features", strings(features));
        json.add("biomes", strings(biomes));

        JsonArray existingArray = new JsonArray();
        for (ExistingDimension dimension : existingDimensions) {
            JsonObject dimensionJson = new JsonObject();
            dimensionJson.addProperty("id", dimension.id());
            dimensionJson.addProperty("dimension_type", dimension.dimensionType());
            dimensionJson.addProperty("loaded", dimension.loaded());
            existingArray.add(dimensionJson);
        }
        json.add("existing_dimensions", existingArray);

        JsonArray gameruleArray = new JsonArray();
        for (GameruleEntry gamerule : gamerules) {
            JsonObject gameruleJson = new JsonObject();
            gameruleJson.addProperty("id", gamerule.id());
            gameruleJson.addProperty("type", gamerule.type());
            gameruleArray.add(gameruleJson);
        }
        json.add("gamerules", gameruleArray);
        return json;
    }

    private static JsonArray strings(List<String> values) {
        JsonArray array = new JsonArray();
        values.forEach(array::add);
        return array;
    }
}
