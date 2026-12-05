package com.wuyulbw.dimensionmanagement.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ContentPolicyTest {
    @TempDir
    Path tempDir;

    private static final Identifier PRESS = Identifier.fromNamespaceAndPath("create", "mechanical_press");
    private static final Identifier SPECIAL_ITEM = Identifier.fromNamespaceAndPath("somemod", "special_item");
    private static final Identifier UNKNOWN = Identifier.fromNamespaceAndPath("unknownmod", "thing");

    private static ContentPolicy policy() {
        return new ContentPolicy(
                ContentPolicy.Rule.DENY,
                ContentPolicy.Rule.DENY,
                true,
                Map.of(
                        "create", ContentPolicy.Rule.ALLOW,
                        "somemod", ContentPolicy.Rule.DENY
                ),
                Map.of(
                        "blocks", new ContentPolicy.CategoryPolicy(Set.of(), Set.of("create:mechanical_press")),
                        "items", new ContentPolicy.CategoryPolicy(Set.of("somemod:special_item"), Set.of())
                )
        );
    }

    @Test
    void entryDenyOverridesModAllow() {
        assertEquals(ContentPolicy.Rule.DENY, policy().decide(PRESS, "blocks"));
    }

    @Test
    void entryAllowOverridesModDeny() {
        assertEquals(ContentPolicy.Rule.ALLOW, policy().decide(SPECIAL_ITEM, "items"));
    }

    @Test
    void unknownNamespaceUsesUnknownRule() {
        assertEquals(ContentPolicy.Rule.DENY, policy().decide(UNKNOWN, "blocks"));
    }

    @Test
    void modRuleAppliesWhenCategoryHasNoEntry() {
        Identifier otherCreateBlock = Identifier.fromNamespaceAndPath("create", "other_block");
        assertEquals(ContentPolicy.Rule.ALLOW, policy().decide(otherCreateBlock, "blocks"));
    }

    @Test
    void denyWinsWhenBothEntriesMatch() {
        ContentPolicy conflicting = new ContentPolicy(
                ContentPolicy.Rule.DENY,
                ContentPolicy.Rule.DENY,
                true,
                Map.of("create", ContentPolicy.Rule.ALLOW),
                Map.of("blocks", new ContentPolicy.CategoryPolicy(
                        Set.of("create:mechanical_press"),
                        Set.of("create:mechanical_press")
                ))
        );
        assertEquals(ContentPolicy.Rule.DENY, conflicting.decide(PRESS, "blocks"));
    }

    @Test
    void defaultAllowAppliesWhenUnknownOmitted() throws Exception {
        Path dimensionDir = tempDir.resolve("dimensions/testmod");
        Files.createDirectories(dimensionDir);
        Files.writeString(dimensionDir.resolve("sky.json"), """
                {
                  "id": "testmod:sky",
                  "content": {
                    "default": "allow"
                  }
                }
                """, StandardCharsets.UTF_8);

        DimensionConfigLoader.LoadResult result = new DimensionConfigLoader(tempDir).load();
        assertFalse(result.hasErrors(), result.errors().toString());
        DimensionConfig config = result.dimensions().get(Identifier.parse("testmod:sky"));
        assertNotNull(config);
        assertEquals(ContentPolicy.Rule.ALLOW, config.content().decide(UNKNOWN, "blocks"));
    }

    @Test
    void explicitUnknownRuleOverridesDefault() {
        ContentPolicy policy = new ContentPolicy(
                ContentPolicy.Rule.ALLOW,
                ContentPolicy.Rule.DENY,
                false,
                Map.of(),
                Map.of()
        );
        assertEquals(ContentPolicy.Rule.DENY, policy.decide(UNKNOWN, "blocks"));
    }

    @Test
    void modRuleOverridesDefault() {
        ContentPolicy policy = new ContentPolicy(
                ContentPolicy.Rule.ALLOW,
                null,
                false,
                Map.of("somemod", ContentPolicy.Rule.DENY),
                Map.of()
        );
        assertEquals(ContentPolicy.Rule.DENY, policy.decide(SPECIAL_ITEM, "items"));
    }

    @Test
    void resolutionDistinguishesExplicitAndFallback() {
        ContentPolicy policy = policy();

        ContentPolicy.Resolution explicit = policy.resolve(PRESS, "blocks");
        assertTrue(explicit.explicit());
        assertEquals(ContentPolicy.Rule.DENY, explicit.rule());

        ContentPolicy.Resolution modLevel = policy.resolve(
                Identifier.fromNamespaceAndPath("somemod", "other_item"),
                "items"
        );
        assertTrue(modLevel.explicit());
        assertEquals(ContentPolicy.Rule.DENY, modLevel.rule());

        ContentPolicy.Resolution unknown = policy.resolve(UNKNOWN, "blocks");
        assertFalse(unknown.explicit());
        assertEquals(ContentPolicy.Rule.DENY, unknown.rule());
    }
}
