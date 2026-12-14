package com.wuyulbw.dimensionmanagement.config;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

public final class StatePolicyJson {
    private StatePolicyJson() {
    }

    public static PlayerStatePolicy read(
            JsonObject state,
            Path file,
            String label,
            List<String> errors
    ) {
        String prefix = label == null || label.isBlank() ? file.toString() : label;
        Boolean naturalRegeneration = null;
        JsonElement naturalElement = state.get("natural_regeneration");
        if (naturalElement != null) {
            if (!naturalElement.isJsonPrimitive() || !naturalElement.getAsJsonPrimitive().isBoolean()) {
                errors.add(prefix + ": state.natural_regeneration 必须是布尔值");
            } else {
                naturalRegeneration = naturalElement.getAsBoolean();
            }
        }

        JsonObject effects = null;
        JsonElement effectsElement = state.get("effects");
        if (effectsElement != null) {
            if (!effectsElement.isJsonObject()) {
                errors.add(prefix + ": state.effects 必须是 JSON 对象");
            } else {
                effects = effectsElement.getAsJsonObject();
            }
        }

        Set<String> allow = effects == null
                ? Set.of()
                : ContentPolicyJson.readIds(effects, "allow", prefix, "state.effects", errors);
        Set<String> deny = effects == null
                ? Set.of()
                : ContentPolicyJson.readIds(effects, "deny", prefix, "state.effects", errors);

        return new PlayerStatePolicy(naturalRegeneration, Set.copyOf(allow), Set.copyOf(deny));
    }

    // 只导出有内容的字段，空对象表示全继承
    public static JsonObject write(PlayerStatePolicy policy) {
        JsonObject state = new JsonObject();
        if (policy == null) {
            return state;
        }
        if (policy.naturalRegeneration() != null) {
            state.addProperty("natural_regeneration", policy.naturalRegeneration());
        }
        if (!policy.effectAllow().isEmpty() || !policy.effectDeny().isEmpty()) {
            JsonObject effects = new JsonObject();
            effects.add("allow", array(policy.effectAllow()));
            effects.add("deny", array(policy.effectDeny()));
            state.add("effects", effects);
        }
        return state;
    }

    private static JsonArray array(Set<String> values) {
        JsonArray array = new JsonArray();
        values.stream().sorted().forEach(array::add);
        return array;
    }
}
