package com.wuyulbw.dimensionmanagement.config;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.resources.Identifier;

public final class RuntimeProfileLoader {
    public static final int SCHEMA_VERSION = 2;
    public static final String FILE_NAME = "runtime-dimensions.json";

    private RuntimeProfileLoader() {
    }

    public static DimensionConfigLoader.LoadResult load(Path profileFile) {
        Path normalized = profileFile.toAbsolutePath().normalize();
        Path configDir = normalized.getParent();
        List<String> errors = new ArrayList<>();
        Map<Identifier, DimensionConfig> dimensions = new LinkedHashMap<>();
        int scanExemptPermissionLevel = 0;

        if (!Files.isRegularFile(normalized)) {
            errors.add("运行时配置不存在: " + normalized);
            return new DimensionConfigLoader.LoadResult(configDir, Map.of(), List.copyOf(errors));
        }

        try {
            JsonElement rootElement = JsonParser.parseString(Files.readString(normalized, StandardCharsets.UTF_8));
            if (!rootElement.isJsonObject()) {
                errors.add(normalized + ": 根节点必须是 JSON 对象");
                return new DimensionConfigLoader.LoadResult(configDir, Map.of(), List.copyOf(errors));
            }
            JsonObject root = rootElement.getAsJsonObject();
            JsonObject defaultsContent = readDefaultsContent(root, normalized, errors);
            scanExemptPermissionLevel = readScanExemptPermission(root, normalized, errors);

            JsonElement version = root.get("schema_version");
            if (version == null
                    || !version.isJsonPrimitive()
                    || !version.getAsJsonPrimitive().isNumber()
                    || version.getAsInt() != SCHEMA_VERSION) {
                errors.add(normalized + ": schema_version 必须是 " + SCHEMA_VERSION);
            }

            JsonElement dimensionsElement = root.get("dimensions");
            if (dimensionsElement == null || !dimensionsElement.isJsonArray()) {
                errors.add(normalized + ": dimensions 必须是数组");
                return new DimensionConfigLoader.LoadResult(configDir, Map.copyOf(dimensions), List.copyOf(errors));
            }

            int index = 0;
            for (JsonElement element : dimensionsElement.getAsJsonArray()) {
                loadDimension(element, index++, normalized, defaultsContent, dimensions, errors);
            }
        } catch (Exception exception) {
            errors.add("读取运行时配置失败: " + exception.getMessage());
        }

        return new DimensionConfigLoader.LoadResult(
                configDir, Map.copyOf(dimensions), List.copyOf(errors), scanExemptPermissionLevel
        );
    }

    // 0 表示谁都不豁免；0 到 4 对应原版权限等级 ALL 到 OWNERS
    private static int readScanExemptPermission(JsonObject root, Path file, List<String> errors) {
        JsonElement element = root.get("player_scan");
        if (element == null) {
            return 0;
        }
        if (!element.isJsonObject()) {
            errors.add(file + ": player_scan 必须是 JSON 对象");
            return 0;
        }
        JsonElement value = element.getAsJsonObject().get("exempt_permission_level");
        if (value == null) {
            return 0;
        }
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
            errors.add(file + ": player_scan.exempt_permission_level 必须是 0 到 4 的整数");
            return 0;
        }
        int level = value.getAsInt();
        if (level < 0 || level > 4) {
            errors.add(file + ": player_scan.exempt_permission_level 必须是 0 到 4 的整数");
            return 0;
        }
        return level;
    }

    private static void loadDimension(
            JsonElement element,
            int index,
            Path profileFile,
            JsonObject defaultsContent,
            Map<Identifier, DimensionConfig> dimensions,
            List<String> errors
    ) {
        if (!element.isJsonObject()) {
            errors.add(label(index, null) + ": 必须是 JSON 对象");
            return;
        }
        JsonObject json = element.getAsJsonObject();

        JsonElement idElement = json.get("id");
        if (idElement == null || !idElement.isJsonPrimitive() || !idElement.getAsJsonPrimitive().isString()) {
            errors.add(label(index, null) + ": 缺少字符串字段 id");
            return;
        }
        String idText = idElement.getAsString();
        Identifier id;
        try {
            id = Identifier.parse(idText);
        } catch (RuntimeException exception) {
            errors.add(label(index, idText) + ": 非法维度 ID");
            return;
        }
        if (dimensions.containsKey(id)) {
            errors.add(label(index, idText) + ": 重复维度");
            return;
        }

        boolean enabled = readBoolean(json, "enabled", true, label(index, idText), errors);
        String source = readString(json, "source", "managed");
        if (!"managed".equals(source) && !"existing".equals(source)) {
            // 拼写或大小写错误会让维度被静默跳过或整维度拒绝 直接报错
            errors.add(label(index, idText) + ": source 只能是 managed 或 existing 实际为 " + source);
            return;
        }
        boolean override = readBoolean(json, "override", false, label(index, idText), errors);
        boolean structures = readBoolean(json, "structures", true, label(index, idText), errors);
        String worldPreset = readString(json, "world_preset", null);
        JsonObject dimensionType = readObject(json, "dimension_type", label(index, idText), errors);
        JsonObject generator = readObject(json, "generator", label(index, idText), errors);
        JsonObject rules = readObject(json, "rules", label(index, idText), errors);
        JsonObject isolation = readObject(json, "isolation", label(index, idText), errors);
        JsonObject travel = readObject(json, "travel", label(index, idText), errors);
        String seed = readSeed(json, label(index, idText), errors);
        ContentPolicy content = readContent(
                json,
                source,
                defaultsContent,
                label(index, idText),
                profileFile,
                errors
        );
        JsonObject stateJson = readObject(json, "state", label(index, idText), errors);
        PlayerStatePolicy state = stateJson.size() == 0
                ? null
                : StatePolicyJson.read(stateJson, profileFile, label(index, idText), errors);

        dimensions.put(id, new DimensionConfig(
                id,
                enabled,
                source,
                override,
                structures,
                worldPreset,
                dimensionType,
                generator,
                seed,
                rules,
                content,
                state,
                isolation,
                travel,
                profileFile
        ));
    }

    private static boolean readBoolean(
            JsonObject json,
            String key,
            boolean fallback,
            String label,
            List<String> errors
    ) {
        JsonElement element = json.get(key);
        if (element == null) {
            return fallback;
        }
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isBoolean()) {
            errors.add(label + ": " + key + " 必须是布尔值");
            return fallback;
        }
        return element.getAsBoolean();
    }

    private static String readString(JsonObject json, String key, String fallback) {
        JsonElement element = json.get(key);
        return element != null
                && element.isJsonPrimitive()
                && element.getAsJsonPrimitive().isString()
                ? element.getAsString()
                : fallback;
    }

    private static JsonObject readObject(JsonObject json, String key, String label, List<String> errors) {
        JsonElement element = json.get(key);
        if (element == null) {
            return new JsonObject();
        }
        if (!element.isJsonObject()) {
            errors.add(label + ": " + key + " 必须是 JSON 对象");
            return new JsonObject();
        }
        return element.getAsJsonObject();
    }

    private static String readSeed(JsonObject json, String label, List<String> errors) {
        JsonElement element = json.get("seed");
        if (element == null || element.isJsonNull()) {
            return null;
        }
        if (element.isJsonPrimitive()
                && (element.getAsJsonPrimitive().isString() || element.getAsJsonPrimitive().isNumber())) {
            return element.getAsString();
        }
        errors.add(label + ": seed 必须是字符串、数字或 null");
        return null;
    }

    private static ContentPolicy readContent(
            JsonObject json,
            String source,
            JsonObject defaultsContent,
            String label,
            Path profileFile,
            List<String> errors
    ) {
        JsonElement element = json.get("content");
        if (element == null) {
            // existing 维度不写内容策略时保持原样，不要把原版世界全锁掉
            if ("existing".equals(source)) {
                return ContentPolicy.allowAll();
            }
            if (defaultsContent == null) {
                return ContentPolicy.denyAll();
            }
            // 单文件根 defaults.content 给缺少 content 的 managed 维度做回退
            return ContentPolicyJson.read(null, defaultsContent, profileFile, label, errors);
        }
        if (!element.isJsonObject()) {
            errors.add(label + ": content 必须是 JSON 对象");
            return "existing".equals(source) ? ContentPolicy.allowAll() : ContentPolicy.denyAll();
        }
        return ContentPolicyJson.read(element.getAsJsonObject(), null, profileFile, label, errors);
    }

    private static JsonObject readDefaultsContent(JsonObject root, Path profileFile, List<String> errors) {
        JsonElement defaultsElement = root.get("defaults");
        if (defaultsElement == null) {
            return null;
        }
        if (!defaultsElement.isJsonObject()) {
            errors.add(profileFile + ": defaults 必须是 JSON 对象");
            return null;
        }
        JsonElement content = defaultsElement.getAsJsonObject().get("content");
        if (content == null) {
            return null;
        }
        if (!content.isJsonObject()) {
            errors.add(profileFile + ": defaults.content 必须是 JSON 对象");
            return null;
        }
        return content.getAsJsonObject();
    }

    private static String label(int index, String id) {
        return id == null
                ? "dimensions[" + index + "]"
                : "dimensions[" + index + "] (" + id + ")";
    }
}
