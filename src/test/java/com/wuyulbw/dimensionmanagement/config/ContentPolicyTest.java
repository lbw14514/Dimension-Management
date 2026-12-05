package com.wuyulbw.dimensionmanagement.config;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;
import java.util.Set;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;

class ContentPolicyTest {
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
}
