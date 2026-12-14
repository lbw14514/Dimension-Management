package com.wuyulbw.dimensionmanagement.config;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.resources.Identifier;

public final class ContentPolicyJson {
    public static final List<String> CATEGORIES = List.of(
            "blocks", "items", "entities", "recipes", "structures", "loot", "features", "biomes"
    );
    // 声明式存储容器：命中这些 ID 的方块、实体、物品按 NBT 深扫
    public static final String STORAGE_SCAN = "storage_scan";

    private ContentPolicyJson() {
    }

    public static ContentPolicy read(
            JsonObject content,
            JsonObject defaults,
            Path file,
            String label,
            List<String> errors
    ) {
        String prefix = label == null || label.isBlank() ? file.toString() : label;
        JsonObject effective = content == null ? defaults : content;
        if (effective == null) {
            effective = new JsonObject();
        }

        ContentPolicy.Rule defaultRule = parseRule(
                effective.get("default"),
                ContentPolicy.Rule.DENY,
                prefix,
                "default",
                errors
        );
        ContentPolicy.Rule unknownRule = null;
        boolean logUnknown = defaultRule == ContentPolicy.Rule.DENY;
        JsonElement unknownElement = effective.get("unknown");
        if (unknownElement != null) {
            if (!isString(unknownElement)) {
                errors.add(prefix + ": content.unknown 必须是字符串");
            } else {
                String value = unknownElement.getAsString();
                switch (value) {
                    case "allow" -> {
                        unknownRule = ContentPolicy.Rule.ALLOW;
                        logUnknown = false;
                    }
                    case "deny" -> {
                        unknownRule = ContentPolicy.Rule.DENY;
                        logUnknown = false;
                    }
                    case "deny_and_log" -> {
                        unknownRule = ContentPolicy.Rule.DENY;
                        logUnknown = true;
                    }
                    default -> errors.add(prefix + ": content.unknown 只能是 allow、deny 或 deny_and_log");
                }
            }
        }

        Map<String, ContentPolicy.Rule> mods = new LinkedHashMap<>();
        JsonElement modsElement = effective.get("mods");
        JsonObject modsObject = objectOrNull(modsElement);
        if (modsElement != null && modsObject == null) {
            errors.add(prefix + ": content.mods 必须是 JSON 对象");
        }
        if (modsObject != null) {
            for (String namespace : modsObject.keySet()) {
                ContentPolicy.Rule rule = parseRule(
                        modsObject.get(namespace),
                        null,
                        prefix,
                        "mods." + namespace,
                        errors
                );
                if (rule != null) {
                    mods.put(namespace, rule);
                }
            }
        }

        Map<String, ContentPolicy.CategoryPolicy> categories = new LinkedHashMap<>();
        for (String category : CATEGORIES) {
            JsonElement categoryElement = effective.get(category);
            JsonObject categoryObject = objectOrNull(categoryElement);
            if (categoryElement != null && categoryObject == null) {
                errors.add(prefix + ": content." + category + " 必须是 JSON 对象");
                continue;
            }
            if (categoryObject == null) {
                continue;
            }
            Set<String> allow = readStringSet(categoryObject, "allow", prefix, category, errors);
            Set<String> deny = readStringSet(categoryObject, "deny", prefix, category, errors);
            if (!allow.isEmpty() || !deny.isEmpty()) {
                categories.put(category, new ContentPolicy.CategoryPolicy(Set.copyOf(allow), Set.copyOf(deny)));
            }
        }

        Set<String> scan = readScan(effective, prefix, errors);

        return new ContentPolicy(
                defaultRule,
                unknownRule,
                logUnknown,
                Map.copyOf(mods),
                Map.copyOf(categories),
                Set.copyOf(scan)
        );
    }

    public static JsonObject write(ContentPolicy policy) {
        JsonObject content = new JsonObject();
        content.addProperty("default", ruleText(policy.defaultRule()));

        if (policy.unknownRule() != null) {
            String unknown = switch (policy.unknownRule()) {
                case ALLOW -> "allow";
                case DENY -> policy.logUnknown() ? "deny_and_log" : "deny";
            };
            content.addProperty("unknown", unknown);
        }

        if (!policy.mods().isEmpty()) {
            JsonObject mods = new JsonObject();
            policy.mods().forEach((namespace, rule) -> mods.addProperty(namespace, ruleText(rule)));
            content.add("mods", mods);
        }

        if (!policy.scan().isEmpty()) {
            content.add(STORAGE_SCAN, array(policy.scan()));
        }

        policy.categories().forEach((category, categoryPolicy) -> {
            JsonObject object = new JsonObject();
            object.add("allow", array(categoryPolicy.allow()));
            object.add("deny", array(categoryPolicy.deny()));
            content.add(category, object);
        });

        return content;
    }

    private static ContentPolicy.Rule parseRule(
            JsonElement element,
            ContentPolicy.Rule fallback,
            String prefix,
            String field,
            List<String> errors
    ) {
        if (element == null) {
            return fallback;
        }
        if (!isString(element)) {
            errors.add(prefix + ": content." + field + " 必须是字符串");
            return fallback;
        }
        ContentPolicy.Rule rule = ContentPolicy.Rule.parse(element.getAsString());
        if (rule == null) {
            errors.add(prefix + ": content." + field + " 只能是 allow 或 deny");
            return fallback;
        }
        return rule;
    }

    private static Set<String> readStringSet(
            JsonObject object,
            String key,
            String prefix,
            String category,
            List<String> errors
    ) {
        JsonElement element = object.get(key);
        if (element == null) {
            return Set.of();
        }
        if (!element.isJsonArray()) {
            errors.add(prefix + ": content." + category + "." + key + " 必须是数组");
            return Set.of();
        }
        Set<String> values = new LinkedHashSet<>();
        for (JsonElement entry : element.getAsJsonArray()) {
            if (!isString(entry)) {
                errors.add(prefix + ": content." + category + "." + key + " 只能包含字符串");
                continue;
            }
            String value = entry.getAsString();
            if (value.startsWith("#")) {
                // 还没实现 tag 匹配 明确拒绝 避免配置看起来生效实际永远不匹配
                errors.add(prefix + ": content." + category + "." + key
                        + " 不支持标签 " + value + " 请改用 namespace:* 或精确 ID");
                continue;
            }
            if (!isValidContentId(value)) {
                errors.add(prefix + ": content." + category + "." + key + " 非法 ID " + value);
                continue;
            }
            values.add(value);
        }
        return values;
    }

    private static Set<String> readScan(JsonObject object, String prefix, List<String> errors) {
        JsonElement element = object.get(STORAGE_SCAN);
        if (element == null) {
            return Set.of();
        }
        if (!element.isJsonArray()) {
            errors.add(prefix + ": content." + STORAGE_SCAN + " 必须是数组");
            return Set.of();
        }
        Set<String> values = new LinkedHashSet<>();
        for (JsonElement entry : element.getAsJsonArray()) {
            if (!isString(entry)) {
                errors.add(prefix + ": content." + STORAGE_SCAN + " 只能包含字符串");
                continue;
            }
            String value = entry.getAsString();
            if (value.startsWith("#")) {
                errors.add(prefix + ": content." + STORAGE_SCAN
                        + " 不支持标签 " + value + " 请改用 namespace:* 或精确 ID");
                continue;
            }
            if (!isValidContentId(value)) {
                errors.add(prefix + ": content." + STORAGE_SCAN + " 非法 ID " + value);
                continue;
            }
            values.add(value);
        }
        return values;
    }

    private static boolean isValidContentId(String value) {
        if (value.endsWith(":*")) {
            String namespace = value.substring(0, value.length() - 2);
            return Identifier.tryParse(namespace + ":x") != null;
        }
        return Identifier.tryParse(value) != null;
    }

    private static JsonArray array(Set<String> values) {
        JsonArray array = new JsonArray();
        values.stream().sorted().forEach(array::add);
        return array;
    }

    private static String ruleText(ContentPolicy.Rule rule) {
        return rule == ContentPolicy.Rule.ALLOW ? "allow" : "deny";
    }

    private static boolean isString(JsonElement element) {
        return element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isString();
    }

    private static JsonObject objectOrNull(JsonElement element) {
        return element != null && element.isJsonObject() ? element.getAsJsonObject() : null;
    }
}
