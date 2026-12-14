package com.wuyulbw.dimensionmanagement.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;

class ContentPolicyScanTest {
    private static ContentPolicy policy(Set<String> scan) {
        return new ContentPolicy(
                ContentPolicy.Rule.DENY,
                ContentPolicy.Rule.DENY,
                true,
                Map.of(),
                Map.of(),
                scan
        );
    }

    @Test
    void exactIdIsDeclaredStorage() {
        ContentPolicy policy = policy(Set.of("somemod:backpack"));
        assertTrue(policy.isDeclaredStorage(Identifier.parse("somemod:backpack")));
        assertFalse(policy.isDeclaredStorage(Identifier.parse("somemod:other")));
    }

    @Test
    void namespaceWildcardCoversWholeMod() {
        ContentPolicy policy = policy(Set.of("somemod:*"));
        assertTrue(policy.isDeclaredStorage(Identifier.parse("somemod:any")));
        assertFalse(policy.isDeclaredStorage(Identifier.parse("othermod:any")));
    }

    @Test
    void scanDoesNotChangeAllowDenyResolution() {
        ContentPolicy policy = policy(Set.of("somemod:*"));
        assertEquals(
                ContentPolicy.Rule.DENY,
                policy.resolve(Identifier.parse("somemod:any"), "items").rule()
        );
    }

    @Test
    void scanIsIndependentFromAllowAll() {
        ContentPolicy allowAllWithScan = new ContentPolicy(
                ContentPolicy.Rule.ALLOW,
                null,
                false,
                Map.of(),
                Map.of(),
                Set.of("somemod:*")
        );
        assertTrue(allowAllWithScan.isAllowAll());
        assertTrue(ContentPolicy.allowAll().isAllowAll());
    }

    @Test
    void storageScanSurvivesJsonRoundTrip() {
        JsonObject content = new JsonObject();
        content.addProperty("default", "deny");
        JsonArray scan = new JsonArray();
        scan.add("somemod:backpack");
        content.add(ContentPolicyJson.STORAGE_SCAN, scan);

        List<String> errors = new ArrayList<>();
        ContentPolicy policy = ContentPolicyJson.read(
                content, null, Path.of("runtime-dimensions.json"), "test", errors
        );
        assertTrue(errors.isEmpty(), errors.toString());
        assertTrue(policy.isDeclaredStorage(Identifier.parse("somemod:backpack")));

        JsonObject written = ContentPolicyJson.write(policy);
        assertEquals(1, written.getAsJsonArray(ContentPolicyJson.STORAGE_SCAN).size());
    }

    @Test
    void tagInStorageScanIsRejected() {
        JsonObject content = new JsonObject();
        content.addProperty("default", "deny");
        JsonArray scan = new JsonArray();
        scan.add("#somemod:containers");
        content.add(ContentPolicyJson.STORAGE_SCAN, scan);

        List<String> errors = new ArrayList<>();
        ContentPolicy policy = ContentPolicyJson.read(
                content, null, Path.of("runtime-dimensions.json"), "test", errors
        );
        assertFalse(errors.isEmpty());
        assertFalse(policy.isDeclaredStorage(Identifier.parse("somemod:backpack")));
    }
}
