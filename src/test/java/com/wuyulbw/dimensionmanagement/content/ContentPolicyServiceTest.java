package com.wuyulbw.dimensionmanagement.content;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.wuyulbw.dimensionmanagement.config.ContentPolicy;
import com.wuyulbw.dimensionmanagement.config.DimensionConfig;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;

class ContentPolicyServiceTest {
    private static final Identifier BAD_BLOCK = Identifier.parse("testmod:bad_block");
    private static final Identifier GOOD_BLOCK = Identifier.parse("testmod:good_block");
    private static final Identifier UNKNOWN = Identifier.parse("othermod:thing");

    @Test
    void deniesConfiguredContent() {
        DimensionConfig config = config(true, policy());

        assertFalse(ContentPolicyService.isAllowed(config, BAD_BLOCK, ContentPolicyService.CATEGORY_BLOCKS));
        assertTrue(ContentPolicyService.isAllowed(config, GOOD_BLOCK, ContentPolicyService.CATEGORY_BLOCKS));
        assertFalse(ContentPolicyService.isAllowed(config, UNKNOWN, ContentPolicyService.CATEGORY_BLOCKS));
    }

    @Test
    void disabledDimensionAllowsEverything() {
        DimensionConfig config = config(false, policy());

        assertTrue(ContentPolicyService.isAllowed(config, BAD_BLOCK, ContentPolicyService.CATEGORY_BLOCKS));
    }

    @Test
    void unconfiguredDimensionAllowsEverything() {
        assertTrue(ContentPolicyService.isAllowed(
                (DimensionConfig) null,
                BAD_BLOCK,
                ContentPolicyService.CATEGORY_BLOCKS
        ));
    }

    private static ContentPolicy policy() {
        return new ContentPolicy(
                ContentPolicy.Rule.DENY,
                ContentPolicy.Rule.DENY,
                true,
                Map.of("testmod", ContentPolicy.Rule.ALLOW),
                Map.of("blocks", new ContentPolicy.CategoryPolicy(
                        Set.of(),
                        Set.of("testmod:bad_block")
                ))
        );
    }

    private static DimensionConfig config(boolean enabled, ContentPolicy policy) {
        return new DimensionConfig(
                Identifier.parse("dimensionmanagement:test"),
                enabled,
                "managed",
                false,
                new JsonObject(),
                new JsonObject(),
                null,
                new JsonObject(),
                policy,
                new JsonObject(),
                new JsonObject(),
                Path.of("test.json")
        );
    }
}
