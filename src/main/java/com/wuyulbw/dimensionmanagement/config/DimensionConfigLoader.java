package com.wuyulbw.dimensionmanagement.config;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import net.minecraft.resources.Identifier;

public final class DimensionConfigLoader {
    private static final String DEFAULT_CONFIG = """
            {
              "schema_version": 1,
              "namespace": "dimensionmanagement",
              "strict": true,
              "dimensions_dir": "dimensions",
              "defaults_file": "_defaults.json"
            }
            """;

    private static final String DEFAULT_DEFAULTS = """
            {
              "content": {
                "default": "deny",
                "unknown": "deny_and_log",
                "mods": {},
                "blocks": { "allow": [], "deny": [] },
                "items": { "allow": [], "deny": [] },
                "entities": { "allow": [], "deny": [] },
                "recipes": { "allow": [], "deny": [] },
                "structures": { "allow": [], "deny": [] },
                "loot": { "allow": [], "deny": [] },
                "features": { "allow": [], "deny": [] },
                "biomes": { "allow": [], "deny": [] }
              }
            }
            """;

    private final Path configDir;

    public DimensionConfigLoader(Path configDir) {
        this.configDir = configDir.toAbsolutePath().normalize();
    }

    public LoadResult load() {
        List<String> errors = new ArrayList<>();
        Map<Identifier, DimensionConfig> dimensions = new LinkedHashMap<>();
        try {
            Files.createDirectories(configDir);
            Files.createDirectories(ConfigPaths.dimensionsDir(configDir));
            ensureDefaultFile(ConfigPaths.mainFile(configDir), DEFAULT_CONFIG, errors);
            ensureDefaultFile(ConfigPaths.defaultsFile(configDir), DEFAULT_DEFAULTS, errors);

            JsonObject defaults = readObject(ConfigPaths.defaultsFile(configDir), errors);
            if (defaults == null) {
                defaults = new JsonObject();
            }

            Path dimensionsDir = ConfigPaths.dimensionsDir(configDir);
            List<Path> files;
            try (Stream<Path> stream = Files.walk(dimensionsDir)) {
                files = stream
                        .filter(Files::isRegularFile)
                        .filter(path -> path.getFileName().toString().endsWith(".json"))
                        .sorted()
                        .toList();
            }
            for (Path file : files) {
                loadDimension(file, dimensionsDir, defaults, dimensions, errors);
            }
        } catch (IOException exception) {
            errors.add("无法读取配置目录 " + configDir + ": " + exception.getMessage());
        }
        return new LoadResult(configDir, Map.copyOf(dimensions), List.copyOf(errors));
    }

    private void loadDimension(
            Path file,
            Path dimensionsDir,
            JsonObject defaults,
            Map<Identifier, DimensionConfig> dimensions,
            List<String> errors
    ) {
        JsonObject json = readObject(file, errors);
        if (json == null) {
            return;
        }

        String relative = dimensionsDir.relativize(file).toString().replace('\\', '/');
        String expectedPath = relative.substring(0, relative.length() - ".json".length());
        String idText = requiredString(json, "id", file, errors);
        if (idText == null) {
            return;
        }

        Identifier id;
        try {
            id = Identifier.parse(idText);
        } catch (RuntimeException exception) {
            errors.add(file + ": 非法维度 ID " + idText);
            return;
        }

        String actualPath = id.getNamespace() + "/" + id.getPath();
        if (!expectedPath.equals(actualPath)) {
            errors.add(file + ": 文件路径应为 " + actualPath + ".json 实际为 " + relative);
            return;
        }
        if (dimensions.containsKey(id)) {
            errors.add(file + ": 重复维度 " + id);
            return;
        }

        boolean enabled = optionalBoolean(json, "enabled", true, file, errors);
        String source = optionalString(json, "source", "managed");
        boolean override = optionalBoolean(json, "override", false, file, errors);
        String worldPreset = optionalString(json, "world_preset", null);
        JsonObject dimensionType = objectOrEmpty(json, "dimension_type", file, errors);
        JsonObject generator = objectOrEmpty(json, "generator", file, errors);
        JsonObject rules = objectOrEmpty(json, "rules", file, errors);
        JsonObject isolation = objectOrEmpty(json, "isolation", file, errors);
        JsonObject travel = objectOrEmpty(json, "travel", file, errors);
        String seed = optionalString(json, "seed", null);
        ContentPolicy content = readContent(json, defaults, file, errors);
        JsonObject stateJson = objectOrEmpty(json, "state", file, errors);
        PlayerStatePolicy state = stateJson.size() == 0
                ? null
                : StatePolicyJson.read(stateJson, file, null, errors);

        dimensions.put(id, new DimensionConfig(
                id,
                enabled,
                source,
                override,
                true,
                worldPreset,
                dimensionType,
                generator,
                seed,
                rules,
                content,
                state,
                isolation,
                travel,
                file
        ));
    }

    private ContentPolicy readContent(JsonObject json, JsonObject defaults, Path file, List<String> errors) {
        JsonElement contentElement = json.get("content");
        JsonObject content = objectOrNull(contentElement);
        if (contentElement != null && content == null) {
            errors.add(file + ": content 必须是 JSON 对象");
        }

        JsonElement defaultsContentElement = defaults.get("content");
        JsonObject defaultsContent = objectOrNull(defaultsContentElement);
        if (defaultsContentElement != null && defaultsContent == null) {
            errors.add(ConfigPaths.defaultsFile(configDir) + ": content 必须是 JSON 对象");
        }

        return ContentPolicyJson.read(content, defaultsContent, file, "", errors);
    }

    private JsonObject readObject(Path file, List<String> errors) {
        try {
            JsonElement element = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
            if (!element.isJsonObject()) {
                errors.add(file + ": 根节点必须是 JSON 对象");
                return null;
            }
            return element.getAsJsonObject();
        } catch (Exception exception) {
            errors.add(file + ": " + exception.getMessage());
            return null;
        }
    }

    private void ensureDefaultFile(Path file, String content, List<String> errors) {
        if (Files.exists(file)) {
            return;
        }
        try {
            Files.writeString(file, content, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
        } catch (IOException exception) {
            errors.add("无法创建默认配置 " + file + ": " + exception.getMessage());
        }
    }

    private String requiredString(JsonObject object, String key, Path file, List<String> errors) {
        JsonElement element = object.get(key);
        if (!isString(element)) {
            errors.add(file + ": 缺少字符串字段 " + key);
            return null;
        }
        return element.getAsString();
    }

    private String optionalString(JsonObject object, String key, String fallback) {
        JsonElement element = object.get(key);
        return isString(element) ? element.getAsString() : fallback;
    }

    private boolean optionalBoolean(JsonObject object, String key, boolean fallback, Path file, List<String> errors) {
        JsonElement element = object.get(key);
        if (element == null) {
            return fallback;
        }
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isBoolean()) {
            errors.add(file + ": " + key + " 必须是布尔值");
            return fallback;
        }
        return element.getAsBoolean();
    }

    private JsonObject objectOrEmpty(JsonObject object, String key, Path file, List<String> errors) {
        JsonObject value = objectOrNull(object.get(key));
        if (value == null && object.has(key)) {
            errors.add(file + ": " + key + " 必须是 JSON 对象");
        }
        return value == null ? new JsonObject() : value;
    }

    private JsonObject objectOrNull(JsonElement element) {
        return element != null && element.isJsonObject() ? element.getAsJsonObject() : null;
    }

    private boolean isString(JsonElement element) {
        return element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isString();
    }

    public record LoadResult(
            Path configDir,
            Map<Identifier, DimensionConfig> dimensions,
            List<String> errors,
            int scanExemptPermissionLevel
    ) {
        public LoadResult(
                Path configDir,
                Map<Identifier, DimensionConfig> dimensions,
                List<String> errors
        ) {
            this(configDir, dimensions, errors, 0);
        }

        public boolean hasErrors() {
            return !errors.isEmpty();
        }
    }
}
