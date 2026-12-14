package com.wuyulbw.dimensionmanagement.datapack;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;
import com.wuyulbw.dimensionmanagement.config.DimensionConfig;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.WorldDimensions;
import net.minecraft.world.level.levelgen.presets.WorldPreset;

public final class DatapackGenerator {
    public static final String PACK_NAME = "dimensionmanagement";
    public static final String MANIFEST_NAME = ".dimensionmanagement-manifest.json";

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final int MANIFEST_VERSION = 1;

    private DatapackGenerator() {
    }

    @FunctionalInterface
    interface Validator {
        /**
         * 返回 null 表示通过，否则返回错误信息。
         */
        String validate(String kind, JsonObject json, HolderLookup.Provider registries);
    }

    private static final Validator CODEC_VALIDATOR = (kind, json, registries) -> {
        RegistryOps<JsonElement> ops = RegistryOps.create(JsonOps.INSTANCE, registries);
        DataResult<?> result = switch (kind) {
            case "dimension_type" -> DimensionType.DIRECT_CODEC.parse(ops, json);
            case "generator" -> ChunkGenerator.CODEC.parse(ops, json);
            case "dimension" -> LevelStem.CODEC.parse(ops, json);
            default -> throw new IllegalArgumentException("未知校验类型 " + kind);
        };
        return result.result().isEmpty() ? errorMessage(result) : null;
    };

    public static GenerationResult generate(Path worldDir, Collection<DimensionConfig> configs) {
        return generate(worldDir, configs, (HolderLookup.Provider) null);
    }

    public static Path packDirectory(Path worldDir) {
        return worldDir.toAbsolutePath().normalize().resolve("datapacks").resolve(PACK_NAME);
    }

    public static GenerationResult generate(
            Path worldDir,
            Collection<DimensionConfig> configs,
            HolderLookup.Provider registries
    ) {
        return generate(worldDir, configs, registries, CODEC_VALIDATOR);
    }

    // 单元测试可注入校验器，真实代码仍然走下面的 codec 实现
    static GenerationResult generate(
            Path worldDir,
            Collection<DimensionConfig> configs,
            HolderLookup.Provider registries,
            Validator validator
    ) {
        Path normalizedWorld = worldDir.toAbsolutePath().normalize();
        Path packDir = packDirectory(normalizedWorld);
        List<String> errors = new ArrayList<>();
        Set<String> oldFiles = readManifest(packDir);
        Map<String, JsonObject> outputs = new LinkedHashMap<>();
        int generated = 0;

        for (DimensionConfig config : configs) {
            if (!config.enabled()) {
                continue;
            }
            if (!"managed".equals(config.source())) {
                // existing 维度只挂规则和内容策略，不生成 dimension 数据包
                continue;
            }
            if (registries == null) {
                errors.add(config.id() + ": 需要服务器注册表进行编解码校验");
                continue;
            }
            PreparedDimension prepared = prepareDimension(config, registries, oldFiles, errors, validator);
            if (prepared != null) {
                outputs.putAll(prepared.files());
                generated++;
            }
        }

        // 全部校验通过后才动磁盘，失败时保留旧文件和旧 manifest
        if (!errors.isEmpty()) {
            return new GenerationResult(packDir, 0, List.copyOf(errors));
        }

        // 二次确认 normalize 后仍在 pack 根目录内 防止 manifest 或 ID 绕过
        for (String relative : outputs.keySet()) {
            Path target = packDir.resolve(relative).normalize();
            if (!target.startsWith(packDir) || target.equals(packDir)) {
                errors.add("数据包路径越界: " + relative);
            }
        }
        if (!errors.isEmpty()) {
            return new GenerationResult(packDir, 0, List.copyOf(errors));
        }

        try {
            Files.createDirectories(packDir.resolve("data"));
            for (Map.Entry<String, JsonObject> entry : outputs.entrySet()) {
                writeJsonAtomic(packDir.resolve(entry.getKey()), entry.getValue());
            }
            writePackMeta(packDir);
            deleteStaleFiles(packDir, oldFiles, outputs.keySet(), errors);
            if (!errors.isEmpty()) {
                return new GenerationResult(packDir, 0, List.copyOf(errors));
            }
            writeManifest(packDir, outputs.keySet());
        } catch (IOException exception) {
            errors.add("无法写入数据包 " + packDir + ": " + exception.getMessage());
        }

        return new GenerationResult(packDir, errors.isEmpty() ? generated : 0, List.copyOf(errors));
    }

    private static PreparedDimension prepareDimension(
            DimensionConfig config,
            HolderLookup.Provider registries,
            Set<String> oldFiles,
            List<String> errors,
            Validator validator
    ) {
        JsonObject generator = config.generator();
        JsonObject dimensionType = config.dimensionType();
        LevelStem presetStem = null;
        if (config.worldPreset() != null
                && !config.worldPreset().isBlank()
                && (generator == null
                    || !hasString(generator, "type")
                    || dimensionType == null
                    || dimensionType.size() == 0)) {
            presetStem = resolvePresetStem(config, registries);
            if (presetStem == null) {
                errors.add(config.id() + ": world_preset 找不到可用模板 " + config.worldPreset());
            }
        }
        if (presetStem != null) {
            boolean changed = false;
            if (generator == null || !hasString(generator, "type")) {
                generator = encodeGenerator(config, presetStem, registries, errors);
                if (generator == null) {
                    return null;
                }
                changed = true;
            }
            if (dimensionType == null || dimensionType.size() == 0) {
                dimensionType = encodeDimensionType(config, presetStem, registries, errors);
                if (dimensionType == null) {
                    return null;
                }
                changed = true;
            }
            if (changed) {
                config = copyWithGeneratorAndType(config, generator, dimensionType);
            }
        }

        if (generator == null || !hasString(generator, "type")) {
            errors.add(config.id() + ": generator 缺少 type");
            return null;
        }

        if (!hasSafeIdPath(config.id())) {
            // Identifier 允许 .. 之类的路径段 不拦住会写出数据包目录
            errors.add(config.id() + ": 维度 ID 路径包含空段、. 或 .. 不能用于数据包路径");
            return null;
        }

        String dimensionPath = filePath(config, "dimension");
        if (!checkOverride(config, registries, oldFiles.contains(dimensionPath), errors)) {
            return null;
        }

        TypeResult type = prepareDimensionType(config, registries, errors, validator);
        if (type == null) {
            return null;
        }

        JsonObject dimension = new JsonObject();
        dimension.addProperty("type", type.typeId());
        dimension.add("generator", generator);
        if (config.seed() != null && !config.seed().isBlank()) {
            try {
                dimension.addProperty("neoforge:seed_override", Long.parseLong(config.seed().trim()));
            } catch (NumberFormatException exception) {
                errors.add(config.id() + ": seed 必须是整数");
                return null;
            }
        }

        if (!validateJson(validator, "generator", generator, registries, config, errors)) {
            return null;
        }
        JsonObject dimensionToValidate = dimension;
        if (type.typeJson() != null) {
            // 新生成的 dimension_type 还没进入当前注册表，用内联对象校验完整结构
            dimensionToValidate = dimension.deepCopy();
            dimensionToValidate.add("type", type.typeJson().deepCopy());
        }
        if (!validateJson(validator, "dimension", dimensionToValidate, registries, config, errors)) {
            return null;
        }

        Map<String, JsonObject> files = new LinkedHashMap<>();
        files.put(dimensionPath, dimension);
        if (type.typeJson() != null && type.typePath() != null) {
            files.put(type.typePath(), type.typeJson());
        }
        return new PreparedDimension(files);
    }

    private static boolean checkOverride(
            DimensionConfig config,
            HolderLookup.Provider registries,
            boolean previouslyGenerated,
            List<String> errors
    ) {
        Optional<? extends HolderLookup.RegistryLookup<LevelStem>> lookup = registries.lookup(Registries.LEVEL_STEM);
        if (lookup.isEmpty()) {
            errors.add(config.id() + ": 服务器注册表缺少 dimension 注册表");
            return false;
        }
        ResourceKey<LevelStem> key = ResourceKey.create(Registries.LEVEL_STEM, config.id());
        if (lookup.get().get(key).isEmpty()) {
            return true;
        }
        // 上次自己生成的维度允许重复生成，否则每次重启都会被当成冲突
        if (config.override() || previouslyGenerated) {
            return true;
        }
        String risk = isVanillaDimension(config.id()) ? "，目标是原版维度，覆盖会破坏原版世界" : "";
        errors.add(config.id() + ": 维度已存在且 override=false" + risk);
        return false;
    }

    private static boolean isVanillaDimension(Identifier id) {
        // 避免引用 LevelStem 静态字段，那些字段会连带初始化 ChunkGenerator.CODEC
        String value = id.toString();
        return value.equals("minecraft:overworld")
                || value.equals("minecraft:the_nether")
                || value.equals("minecraft:the_end");
    }

    private static LevelStem resolvePresetStem(
            DimensionConfig config,
            HolderLookup.Provider registries
    ) {
        Identifier presetId = Identifier.tryParse(config.worldPreset().trim());
        if (presetId == null) {
            return null;
        }
        Optional<? extends HolderLookup.RegistryLookup<WorldPreset>> lookup =
                registries.lookup(Registries.WORLD_PRESET);
        if (lookup.isEmpty()) {
            return null;
        }
        ResourceKey<WorldPreset> key = ResourceKey.create(Registries.WORLD_PRESET, presetId);
        Optional<? extends Holder<WorldPreset>> holder = lookup.get().get(key);
        if (holder.isEmpty()) {
            return null;
        }
        WorldPreset preset = holder.get().value();
        WorldDimensions dimensions = preset.createWorldDimensions();
        return dimensions.get(ResourceKey.create(Registries.LEVEL_STEM, config.id()))
                .orElseGet(() -> preset.overworld().orElse(null));
    }

    private static JsonObject encodeGenerator(
            DimensionConfig config,
            LevelStem stem,
            HolderLookup.Provider registries,
            List<String> errors
    ) {
        RegistryOps<JsonElement> ops = RegistryOps.create(JsonOps.INSTANCE, registries);
        Optional<JsonElement> encoded = ChunkGenerator.CODEC
                .encodeStart(ops, stem.generator())
                .result();
        if (encoded.isEmpty() || !encoded.get().isJsonObject()) {
            errors.add(config.id() + ": world_preset 生成器编码失败");
            return null;
        }
        return encoded.get().getAsJsonObject();
    }

    private static JsonObject encodeDimensionType(
            DimensionConfig config,
            LevelStem stem,
            HolderLookup.Provider registries,
            List<String> errors
    ) {
        Optional<ResourceKey<DimensionType>> key = stem.type().unwrapKey();
        if (key.isPresent()) {
            JsonObject type = new JsonObject();
            type.addProperty("mode", "existing");
            type.addProperty("id", key.get().identifier().toString());
            return type;
        }

        RegistryOps<JsonElement> ops = RegistryOps.create(JsonOps.INSTANCE, registries);
        Optional<JsonElement> encoded = DimensionType.DIRECT_CODEC
                .encodeStart(ops, stem.type().value())
                .result();
        if (encoded.isEmpty() || !encoded.get().isJsonObject()) {
            errors.add(config.id() + ": world_preset 维度类型编码失败");
            return null;
        }
        JsonObject type = new JsonObject();
        type.addProperty("mode", "raw");
        type.add("raw", encoded.get());
        return type;
    }

    private static DimensionConfig copyWithGeneratorAndType(
            DimensionConfig config,
            JsonObject generator,
            JsonObject dimensionType
    ) {
        return new DimensionConfig(
                config.id(),
                config.enabled(),
                config.source(),
                config.override(),
                config.structures(),
                config.worldPreset(),
                dimensionType.deepCopy(),
                generator.deepCopy(),
                config.seed(),
                config.rules(),
                config.content(),
                config.state(),
                config.isolation(),
                config.travel(),
                config.sourceFile()
        );
    }

    private static TypeResult prepareDimensionType(
            DimensionConfig config,
            HolderLookup.Provider registries,
            List<String> errors,
            Validator validator
    ) {
        JsonObject type = config.dimensionType();
        if (type == null) {
            errors.add(config.id() + ": 缺少 dimension_type");
            return null;
        }

        String mode = resolveMode(type);
        RegistryOps<JsonElement> ops = RegistryOps.create(JsonOps.INSTANCE, registries);
        return switch (mode) {
            case "existing" -> existingType(config, registries, errors);
            case "preset" -> presetType(config, registries, ops, errors, validator);
            case "raw" -> rawType(config, registries, errors, validator);
            default -> {
                errors.add(config.id()
                        + ": dimension_type 需要 mode=existing + id、mode=preset + preset 或 mode=raw + raw");
                yield null;
            }
        };
    }

    private static String resolveMode(JsonObject type) {
        String mode = hasString(type, "mode") ? type.get("mode").getAsString() : "";
        if (mode.isEmpty() && hasString(type, "id")) {
            return "existing";
        }
        if (mode.isEmpty() && hasString(type, "preset")) {
            return "preset";
        }
        return mode;
    }

    private static TypeResult existingType(
            DimensionConfig config,
            HolderLookup.Provider registries,
            List<String> errors
    ) {
        String idText = requireIdentifier(config.dimensionType(), "id", config, errors);
        if (idText == null) {
            return null;
        }
        Optional<? extends HolderLookup.RegistryLookup<DimensionType>> lookup =
                registries.lookup(Registries.DIMENSION_TYPE);
        if (lookup.isEmpty()) {
            errors.add(config.id() + ": 服务器注册表缺少 dimension_type 注册表");
            return null;
        }
        ResourceKey<DimensionType> key = ResourceKey.create(Registries.DIMENSION_TYPE, Identifier.parse(idText));
        if (lookup.get().get(key).isEmpty()) {
            errors.add(config.id() + ": 维度类型 " + idText + " 不存在");
            return null;
        }
        return new TypeResult(idText, null, null);
    }

    private static TypeResult presetType(
            DimensionConfig config,
            HolderLookup.Provider registries,
            RegistryOps<JsonElement> ops,
            List<String> errors,
            Validator validator
    ) {
        String presetId = requireIdentifier(config.dimensionType(), "preset", config, errors);
        if (presetId == null) {
            return null;
        }
        JsonObject preset = encodePreset(presetId, registries, ops, config, errors);
        if (preset == null) {
            return null;
        }
        JsonObject overrides = objectOrNull(config.dimensionType().get("overrides"));
        if (config.dimensionType().has("overrides") && overrides == null) {
            errors.add(config.id() + ": dimension_type.overrides 必须是对象");
            return null;
        }
        JsonObject merged = overrides == null ? preset : merge(preset, overrides);
        if (!validateJson(validator, "dimension_type", merged, registries, config, errors)) {
            return null;
        }
        return new TypeResult(config.id().toString(), merged, filePath(config, "dimension_type"));
    }

    private static TypeResult rawType(
            DimensionConfig config,
            HolderLookup.Provider registries,
            List<String> errors,
            Validator validator
    ) {
        JsonObject raw = objectOrNull(config.dimensionType().get("raw"));
        if (raw == null) {
            errors.add(config.id() + ": mode=raw 需要 dimension_type.raw 对象");
            return null;
        }
        if (!validateJson(validator, "dimension_type", raw, registries, config, errors)) {
            return null;
        }
        return new TypeResult(config.id().toString(), raw, filePath(config, "dimension_type"));
    }

    private static JsonObject encodePreset(
            String presetId,
            HolderLookup.Provider registries,
            RegistryOps<JsonElement> ops,
            DimensionConfig config,
            List<String> errors
    ) {
        Identifier id;
        try {
            id = Identifier.parse(presetId);
        } catch (RuntimeException exception) {
            errors.add(config.id() + ": 非法 preset ID " + presetId);
            return null;
        }

        Optional<? extends HolderLookup.RegistryLookup<DimensionType>> lookup =
                registries.lookup(Registries.DIMENSION_TYPE);
        if (lookup.isEmpty()) {
            errors.add(config.id() + ": 服务器注册表缺少 dimension_type 注册表");
            return null;
        }
        Optional<Holder.Reference<DimensionType>> holder =
                lookup.get().get(ResourceKey.create(Registries.DIMENSION_TYPE, id));
        if (holder.isEmpty()) {
            errors.add(config.id() + ": 找不到维度类型 " + presetId);
            return null;
        }

        // 必须完整编码成功，不接受 resultOrPartial 的部分结果
        DataResult<JsonElement> encoded = DimensionType.DIRECT_CODEC.encodeStart(ops, holder.get().value());
        JsonElement element = encoded.result().orElse(null);
        if (element == null || !element.isJsonObject()) {
            errors.add(config.id() + ": 编码维度类型 " + presetId + " 失败: " + errorMessage(encoded));
            return null;
        }
        return element.getAsJsonObject();
    }

    private static boolean validateJson(
            Validator validator,
            String kind,
            JsonObject json,
            HolderLookup.Provider registries,
            DimensionConfig config,
            List<String> errors
    ) {
        String error = validator.validate(kind, json, registries);
        if (error != null) {
            errors.add(config.id() + ": " + kind + " 编解码校验失败: " + error);
            return false;
        }
        return true;
    }

    private static String errorMessage(DataResult<?> result) {
        return result.error().map(error -> error.message()).orElse("未知错误");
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

    private static String filePath(DimensionConfig config, String registryPath) {
        return "data/" + config.id().getNamespace() + "/" + registryPath + "/" + config.id().getPath() + ".json";
    }

    private static boolean hasSafeIdPath(Identifier id) {
        if (!isSafePathSegment(id.getNamespace())) {
            return false;
        }
        if (id.getPath().isEmpty()) {
            return false;
        }
        for (String segment : id.getPath().split("/", -1)) {
            if (!isSafePathSegment(segment)) {
                return false;
            }
        }
        return true;
    }

    private static boolean isSafePathSegment(String segment) {
        return !segment.isEmpty() && !segment.equals(".") && !segment.equals("..");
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
        writeJsonAtomic(packDir.resolve("pack.mcmeta"), root);
    }

    private static void writeJsonAtomic(Path file, JsonObject json) throws IOException {
        Path parent = file.getParent();
        Files.createDirectories(parent);
        Path tmp = Files.createTempFile(parent, file.getFileName().toString(), ".tmp");
        try {
            Files.writeString(tmp, GSON.toJson(json), StandardCharsets.UTF_8);
            moveAtomic(tmp, file);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    private static void moveAtomic(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException exception) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static Set<String> readManifest(Path packDir) {
        Path manifest = packDir.resolve(MANIFEST_NAME);
        if (!Files.isRegularFile(manifest)) {
            return Set.of();
        }
        try {
            JsonElement root = JsonParser.parseString(Files.readString(manifest, StandardCharsets.UTF_8));
            if (!root.isJsonObject()) {
                return Set.of();
            }
            JsonElement files = root.getAsJsonObject().get("files");
            if (files == null || !files.isJsonArray()) {
                return Set.of();
            }
            Set<String> result = new LinkedHashSet<>();
            for (JsonElement element : files.getAsJsonArray()) {
                if (element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
                    result.add(element.getAsString());
                }
            }
            return result;
        } catch (Exception exception) {
            // manifest 损坏时当作空，避免误删用户文件
            return Set.of();
        }
    }

    private static void writeManifest(Path packDir, Set<String> files) throws IOException {
        JsonObject root = new JsonObject();
        root.addProperty("version", MANIFEST_VERSION);
        JsonArray array = new JsonArray();
        for (String file : files) {
            array.add(file);
        }
        root.add("files", array);
        writeJsonAtomic(packDir.resolve(MANIFEST_NAME), root);
    }

    private static void deleteStaleFiles(Path packDir, Set<String> oldFiles, Set<String> newFiles, List<String> errors) {
        for (String relative : oldFiles) {
            if (newFiles.contains(relative) || relative.equals(MANIFEST_NAME) || relative.equals("pack.mcmeta")) {
                continue;
            }
            Path target = packDir.resolve(relative).normalize();
            if (!target.startsWith(packDir) || target.equals(packDir)) {
                continue;
            }
            try {
                Files.deleteIfExists(target);
                deleteEmptyParents(target.getParent(), packDir);
            } catch (IOException exception) {
                errors.add("无法删除旧文件 " + relative + ": " + exception.getMessage());
            }
        }
    }

    private static void deleteEmptyParents(Path dir, Path packDir) {
        while (dir != null && dir.startsWith(packDir) && !dir.equals(packDir)) {
            try (Stream<Path> entries = Files.list(dir)) {
                if (entries.findAny().isPresent()) {
                    return;
                }
            } catch (IOException exception) {
                return;
            }
            try {
                Files.delete(dir);
            } catch (IOException exception) {
                return;
            }
            dir = dir.getParent();
        }
    }

    private static boolean hasString(JsonObject object, String key) {
        JsonElement element = object.get(key);
        return element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isString();
    }

    private static JsonObject objectOrNull(JsonElement element) {
        return element != null && element.isJsonObject() ? element.getAsJsonObject() : null;
    }

    private record TypeResult(String typeId, JsonObject typeJson, String typePath) {
    }

    private record PreparedDimension(Map<String, JsonObject> files) {
    }

    public record GenerationResult(Path packDir, int generated, List<String> errors) {
        public boolean hasErrors() {
            return !errors.isEmpty();
        }
    }
}
