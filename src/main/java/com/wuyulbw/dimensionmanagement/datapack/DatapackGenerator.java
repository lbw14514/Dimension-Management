package com.wuyulbw.dimensionmanagement.datapack;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import com.wuyulbw.dimensionmanagement.config.DimensionConfig;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.dimension.DimensionType;

public final class DatapackGenerator {
    public static final String PACK_NAME = "dimensionmanagement";

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private DatapackGenerator() {
    }

    public static GenerationResult generate(Path worldDir, Collection<DimensionConfig> configs) {
        return generate(worldDir, configs, null);
    }

    public static GenerationResult generate(
            Path worldDir,
            Collection<DimensionConfig> configs,
            RegistryAccess registryAccess
    ) {
        Path normalizedWorld = worldDir.toAbsolutePath().normalize();
        Path packDir = normalizedWorld.resolve("datapacks").resolve(PACK_NAME);
        List<String> errors = new ArrayList<>();
        int generated = 0;

        try {
            Files.createDirectories(packDir.resolve("data"));
            writePackMeta(packDir);
            for (DimensionConfig config : configs) {
                if (!config.enabled()) {
                    continue;
                }
                if (!"managed".equals(config.source())) {
                    errors.add(config.id() + ": source=" + config.source() + " 不生成数据包");
                    continue;
                }
                try {
                    if (generateDimension(packDir, config, registryAccess, errors)) {
                        generated++;
                    }
                } catch (IOException | RuntimeException exception) {
                    errors.add(config.id() + ": " + exception.getMessage());
                }
            }
        } catch (IOException exception) {
            errors.add("无法创建数据包目录 " + packDir + ": " + exception.getMessage());
        }

        return new GenerationResult(packDir, generated, List.copyOf(errors));
    }

    private static boolean generateDimension(
            Path packDir,
            DimensionConfig config,
            RegistryAccess registryAccess,
            List<String> errors
    ) throws IOException {
        JsonObject generator = config.generator();
        if (generator == null || !hasString(generator, "type")) {
            errors.add(config.id() + ": generator 缺少 type");
            return false;
        }

        String typeId = resolveTypeId(packDir, config, registryAccess, errors);
        if (typeId == null) {
            return false;
        }

        JsonObject dimension = new JsonObject();
        dimension.addProperty("type", typeId);
        dimension.add("generator", generator);
        if (config.seed() != null && !config.seed().isBlank()) {
            try {
                dimension.addProperty("neoforge:seed_override", Long.parseLong(config.seed().trim()));
            } catch (NumberFormatException exception) {
                errors.add(config.id() + ": seed 必须是整数");
                return false;
            }
        }

        Path file = packDir.resolve("data")
                .resolve(config.id().getNamespace())
                .resolve("dimension")
                .resolve(config.id().getPath() + ".json");
        writeJson(file, dimension);
        return true;
    }

    private static String resolveTypeId(
            Path packDir,
            DimensionConfig config,
            RegistryAccess registryAccess,
            List<String> errors
    ) throws IOException {
        JsonObject type = config.dimensionType();
        if (type == null) {
            errors.add(config.id() + ": 缺少 dimension_type");
            return null;
        }

        String mode = hasString(type, "mode") ? type.get("mode").getAsString() : "";
        if (mode.isEmpty() && hasString(type, "id")) {
            mode = "existing";
        }
        if (mode.isEmpty() && hasString(type, "preset")) {
            mode = "preset";
        }

        return switch (mode) {
            case "existing" -> requireIdentifier(type, "id", config, errors);
            case "preset" -> {
                String presetId = requireIdentifier(type, "preset", config, errors);
                if (presetId == null) {
                    yield null;
                }
                JsonObject preset = encodePreset(presetId, registryAccess, config, errors);
                if (preset == null) {
                    yield null;
                }
                JsonObject overrides = objectOrNull(type.get("overrides"));
                if (type.has("overrides") && overrides == null) {
                    errors.add(config.id() + ": dimension_type.overrides 必须是对象");
                    yield null;
                }
                JsonObject merged = overrides == null ? preset : merge(preset, overrides);
                Path file = packDir.resolve("data")
                        .resolve(config.id().getNamespace())
                        .resolve("dimension_type")
                        .resolve(config.id().getPath() + ".json");
                writeJson(file, merged);
                yield config.id().toString();
            }
            case "raw" -> {
                JsonObject raw = objectOrNull(type.get("raw"));
                if (raw == null) {
                    errors.add(config.id() + ": mode=raw 需要 dimension_type.raw 对象");
                    yield null;
                }
                Path file = packDir.resolve("data")
                        .resolve(config.id().getNamespace())
                        .resolve("dimension_type")
                        .resolve(config.id().getPath() + ".json");
                writeJson(file, raw);
                yield config.id().toString();
            }
            default -> {
                errors.add(config.id() + ": dimension_type 需要 mode=existing + id、mode=preset + preset 或 mode=raw + raw");
                yield null;
            }
        };
    }

    private static JsonObject encodePreset(
            String presetId,
            RegistryAccess registryAccess,
            DimensionConfig config,
            List<String> errors
    ) {
        if (registryAccess == null) {
            errors.add(config.id() + ": preset 需要服务器注册表");
            return null;
        }

        Identifier id;
        try {
            id = Identifier.parse(presetId);
        } catch (RuntimeException exception) {
            errors.add(config.id() + ": 非法 preset ID " + presetId);
            return null;
        }

        Registry<DimensionType> registry = registryAccess.lookupOrThrow(Registries.DIMENSION_TYPE);
        DimensionType dimensionType = registry.getValue(id);
        if (dimensionType == null) {
            errors.add(config.id() + ": 找不到维度类型 " + presetId);
            return null;
        }

        JsonElement encoded = DimensionType.DIRECT_CODEC.encodeStart(JsonOps.INSTANCE, dimensionType)
                .resultOrPartial(error -> errors.add(config.id() + ": 编码维度类型 " + presetId + " 失败: " + error))
                .orElse(null);
        if (encoded == null || !encoded.isJsonObject()) {
            errors.add(config.id() + ": 维度类型 " + presetId + " 编码结果不是对象");
            return null;
        }
        return encoded.getAsJsonObject();
    }

    static JsonObject merge(JsonObject base, JsonObject overrides) {
        JsonObject result = base.deepCopy();
        for (String key : overrides.keySet()) {
            JsonElement override = overrides.get(key);
            JsonElement current = result.get(key);
            if (override.isJsonObject() && current != null && current.isJsonObject()) {
                result.add(key, merge(current.getAsJsonObject(), override.getAsJsonObject()));
            } else {
                result.add(key, copy(override));
            }
        }
        return result;
    }

    private static JsonElement copy(JsonElement element) {
        if (element == null) {
            return JsonNull.INSTANCE;
        }
        if (element.isJsonObject()) {
            return element.getAsJsonObject().deepCopy();
        }
        if (element.isJsonArray()) {
            return element.getAsJsonArray().deepCopy();
        }
        return element;
    }

    private static String requireIdentifier(
            JsonObject object,
            String key,
            DimensionConfig config,
            List<String> errors
    ) {
        if (!hasString(object, key)) {
            errors.add(config.id() + ": dimension_type 缺少字符串字段 " + key);
            return null;
        }
        String value = object.get(key).getAsString();
        try {
            Identifier.parse(value);
            return value;
        } catch (RuntimeException exception) {
            errors.add(config.id() + ": dimension_type." + key + " 不是合法 ID: " + value);
            return null;
        }
    }

    private static void writePackMeta(Path packDir) throws IOException {
        JsonObject pack = new JsonObject();
        pack.addProperty("description", "Dimension Management generated dimensions");
        JsonArray minFormat = new JsonArray();
        minFormat.add(101);
        minFormat.add(1);
        pack.add("min_format", minFormat);
        pack.addProperty("max_format", 101);

        JsonObject root = new JsonObject();
        root.add("pack", pack);
        writeJson(packDir.resolve("pack.mcmeta"), root);
    }

    private static void writeJson(Path file, JsonObject json) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, GSON.toJson(json), StandardCharsets.UTF_8);
    }

    private static boolean hasString(JsonObject object, String key) {
        JsonElement element = object.get(key);
        return element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isString();
    }

    private static JsonObject objectOrNull(JsonElement element) {
        return element != null && element.isJsonObject() ? element.getAsJsonObject() : null;
    }

    public record GenerationResult(Path packDir, int generated, List<String> errors) {
        public boolean hasErrors() {
            return !errors.isEmpty();
        }
    }
}
