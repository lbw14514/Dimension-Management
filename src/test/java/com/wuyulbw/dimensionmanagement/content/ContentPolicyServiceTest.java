package com.wuyulbw.dimensionmanagement.content;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.wuyulbw.dimensionmanagement.config.ConfigService;
import com.wuyulbw.dimensionmanagement.config.ContentPolicy;
import com.wuyulbw.dimensionmanagement.config.DimensionConfig;
import com.wuyulbw.dimensionmanagement.config.DimensionConfigLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ContentPolicyServiceTest {
    private static final Identifier BAD_BLOCK = Identifier.parse("testmod:bad_block");
    private static final Identifier GOOD_BLOCK = Identifier.parse("testmod:good_block");
    private static final Identifier UNKNOWN = Identifier.parse("othermod:thing");

    @TempDir
    Path tempDir;

    @Test
    void deniesConfiguredContent() {
        DimensionConfig config = config(true, policy());

        assertFalse(ContentPolicyService.isAllowed(config, BAD_BLOCK, ContentPolicyService.CATEGORY_BLOCKS));
        assertTrue(ContentPolicyService.isAllowed(config, GOOD_BLOCK, ContentPolicyService.CATEGORY_BLOCKS));
        assertFalse(ContentPolicyService.isAllowed(config, UNKNOWN, ContentPolicyService.CATEGORY_BLOCKS));
    }

    @Test
    void disabledDimensionStillFiltersContent() {
        DimensionConfig config = config(false, policy());

        assertFalse(ContentPolicyService.isAllowed(config, BAD_BLOCK, ContentPolicyService.CATEGORY_BLOCKS));
    }

    @Test
    void unconfiguredDimensionAllowsEverything() {
        assertTrue(ContentPolicyService.isAllowed(
                (DimensionConfig) null,
                BAD_BLOCK,
                ContentPolicyService.CATEGORY_BLOCKS
        ));
    }

    @Test
    void firstLoadFailureEntersSafeModeAndDeniesContent() throws Exception {
        writeBrokenDimension();

        ConfigService service = new ConfigService(tempDir);
        ContentPolicyService policyService = new ContentPolicyService(service);

        assertTrue(service.isSafeMode());
        assertTrue(service.result().dimensions().isEmpty());
        assertFalse(policyService.isAllowed(Identifier.parse("testmod:sky"), BAD_BLOCK, ContentPolicyService.CATEGORY_BLOCKS));
    }

    @Test
    void reloadFailureKeepsLastSuccessfulResult() throws Exception {
        writeValidDimension();

        ConfigService service = new ConfigService(tempDir);
        assertFalse(service.isSafeMode());
        assertEquals(1, service.result().dimensions().size());

        Files.writeString(tempDir.resolve("dimensions/testmod/broken.json"), "{ not json", StandardCharsets.UTF_8);
        DimensionConfigLoader.LoadResult reloaded = service.reload();

        assertTrue(reloaded.hasErrors());
        assertTrue(service.isSafeMode());
        assertEquals(1, service.result().dimensions().size());
        assertTrue(service.result().dimensions().containsKey(Identifier.parse("testmod:sky")));
    }

    @Test
    void validateDoesNotChangeState() throws Exception {
        writeValidDimension();

        ConfigService service = new ConfigService(tempDir);
        assertFalse(service.isSafeMode());

        Files.writeString(tempDir.resolve("dimensions/testmod/broken.json"), "{ not json", StandardCharsets.UTF_8);
        DimensionConfigLoader.LoadResult validated = service.validate();

        assertTrue(validated.hasErrors());
        assertFalse(service.isSafeMode());
        assertEquals(1, service.result().dimensions().size());
    }

    @Test
    void staticAllowedUsesActivePolicyForRecipes() throws Exception {
        Path dimensionDir = tempDir.resolve("dimensions/testmod");
        Files.createDirectories(dimensionDir);
        Files.writeString(dimensionDir.resolve("dim.json"), """
                {
                  "id": "testmod:dim",
                  "content": {
                    "default": "deny",
                    "recipes": {
                      "allow": [ "testmod:good_recipe" ],
                      "deny": [ "testmod:bad_recipe" ]
                    }
                  }
                }
                """, StandardCharsets.UTF_8);

        ConfigService service = new ConfigService(tempDir);
        new ContentPolicyService(service);
        Identifier dimension = Identifier.parse("testmod:dim");

        assertTrue(ContentPolicyService.allowed(
                dimension,
                Identifier.parse("testmod:good_recipe"),
                "recipes"
        ));
        assertFalse(ContentPolicyService.allowed(
                dimension,
                Identifier.parse("testmod:bad_recipe"),
                "recipes"
        ));
        assertFalse(ContentPolicyService.allowed(
                dimension,
                Identifier.parse("othermod:recipe"),
                "recipes"
        ));
    }

    @Test
    void unconfiguredDimensionStillAllowedWhenNotInSafeMode() {
        ConfigService service = new ConfigService(tempDir);
        ContentPolicyService policyService = new ContentPolicyService(service);

        assertFalse(service.isSafeMode());
        assertTrue(policyService.isAllowed(Identifier.parse("testmod:missing"), BAD_BLOCK, ContentPolicyService.CATEGORY_BLOCKS));
    }

    private void writeValidDimension() throws Exception {
        Path dimensionDir = tempDir.resolve("dimensions/testmod");
        Files.createDirectories(dimensionDir);
        Files.writeString(dimensionDir.resolve("sky.json"), """
                { "id": "testmod:sky" }
                """, StandardCharsets.UTF_8);
    }

    private void writeBrokenDimension() throws Exception {
        Path dimensionDir = tempDir.resolve("dimensions/testmod");
        Files.createDirectories(dimensionDir);
        Files.writeString(dimensionDir.resolve("sky.json"), "{ not json", StandardCharsets.UTF_8);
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
