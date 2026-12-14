package com.wuyulbw.dimensionmanagement.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;

class StatePolicyJsonTest {
    private static PlayerStatePolicy read(JsonObject state, List<String> errors) {
        return StatePolicyJson.read(state, Path.of("runtime-dimensions.json"), "test", errors);
    }

    private static JsonObject effects(String allow, String deny) {
        JsonObject effects = new JsonObject();
        JsonArray allowArray = new JsonArray();
        allowArray.add(allow);
        JsonArray denyArray = new JsonArray();
        denyArray.add(deny);
        effects.add("allow", allowArray);
        effects.add("deny", denyArray);
        return effects;
    }

    @Test
    void naturalRegenerationIsParsed() {
        JsonObject state = new JsonObject();
        state.addProperty("natural_regeneration", false);
        List<String> errors = new ArrayList<>();
        PlayerStatePolicy policy = read(state, errors);
        assertTrue(errors.isEmpty(), errors.toString());
        assertEquals(Boolean.FALSE, policy.naturalRegeneration());
    }

    @Test
    void denyMatchesExactIdAndNamespaceWildcard() {
        JsonObject state = new JsonObject();
        state.add("effects", effects("minecraft:speed", "minecraft:regeneration"));
        List<String> errors = new ArrayList<>();
        PlayerStatePolicy policy = read(state, errors);
        assertTrue(errors.isEmpty(), errors.toString());
        assertFalse(policy.effectAllowed(Identifier.parse("minecraft:regeneration")));
        assertTrue(policy.effectAllowed(Identifier.parse("minecraft:speed")));

        JsonObject wildcard = new JsonObject();
        wildcard.add("effects", effects("minecraft:speed", "somemod:*"));
        PlayerStatePolicy wildcardPolicy = read(wildcard, new ArrayList<>());
        assertFalse(wildcardPolicy.effectAllowed(Identifier.parse("somemod:any")));
    }

    @Test
    void nonEmptyAllowListBecomesWhitelist() {
        JsonObject state = new JsonObject();
        state.add("effects", effects("minecraft:speed", "somemod:*"));
        PlayerStatePolicy policy = read(state, new ArrayList<>());
        assertTrue(policy.effectAllowed(Identifier.parse("minecraft:speed")));
        assertFalse(policy.effectAllowed(Identifier.parse("minecraft:haste")));
    }

    @Test
    void tagInEffectListIsRejected() {
        JsonObject effectObject = new JsonObject();
        effectObject.add("allow", new JsonArray());
        JsonArray deny = new JsonArray();
        deny.add("#minecraft:harmful");
        effectObject.add("deny", deny);
        JsonObject state = new JsonObject();
        state.add("effects", effectObject);

        List<String> errors = new ArrayList<>();
        PlayerStatePolicy policy = read(state, errors);
        assertFalse(errors.isEmpty());
        assertTrue(policy.effectAllowed(Identifier.parse("minecraft:poison")));
    }

    @Test
    void emptyStateIsInherit() {
        List<String> errors = new ArrayList<>();
        PlayerStatePolicy policy = read(new JsonObject(), errors);
        assertTrue(errors.isEmpty(), errors.toString());
        assertNull(policy.naturalRegeneration());
        assertTrue(policy.effectAllowed(Identifier.parse("minecraft:regeneration")));
    }

    @Test
    void writeRoundTripKeepsValues() {
        PlayerStatePolicy policy = new PlayerStatePolicy(
                Boolean.FALSE,
                java.util.Set.of("minecraft:speed"),
                java.util.Set.of("minecraft:regeneration")
        );
        PlayerStatePolicy parsed = read(StatePolicyJson.write(policy), new ArrayList<>());
        assertEquals(Boolean.FALSE, parsed.naturalRegeneration());
        assertTrue(parsed.effectAllowed(Identifier.parse("minecraft:speed")));
        assertFalse(parsed.effectAllowed(Identifier.parse("minecraft:regeneration")));
    }
}
