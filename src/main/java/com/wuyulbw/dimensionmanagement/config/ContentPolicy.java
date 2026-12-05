package com.wuyulbw.dimensionmanagement.config;

import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.minecraft.resources.Identifier;

public record ContentPolicy(
        Rule defaultRule,
        Rule unknownRule,
        boolean logUnknown,
        Map<String, Rule> mods,
        Map<String, CategoryPolicy> categories
) {
    public record Resolution(Rule rule, boolean explicit) {
    }

    public boolean isAllowAll() {
        return defaultRule == Rule.ALLOW
                && unknownRule == null
                && !logUnknown
                && mods.isEmpty()
                && categories.isEmpty();
    }
    public enum Rule {
        ALLOW,
        DENY;

        public static Rule parse(String value) {
            if (value == null) {
                return null;
            }
            return switch (value.toLowerCase(Locale.ROOT)) {
                case "allow" -> ALLOW;
                case "deny" -> DENY;
                default -> null;
            };
        }
    }

    public record CategoryPolicy(Set<String> allow, Set<String> deny) {
        // 坑：只支持精确 ID 和 namespace:*，配置写 * 或 #tag 不会匹配。
        public boolean explicitlyDenies(Identifier id) {
            return deny.contains(id.toString()) || deny.contains(id.getNamespace() + ":*");
        }

        public boolean explicitlyAllows(Identifier id) {
            return allow.contains(id.toString()) || allow.contains(id.getNamespace() + ":*");
        }
    }

    public Resolution resolve(Identifier id, String category) {
        CategoryPolicy categoryPolicy = categories.get(category);
        if (categoryPolicy != null) {
            if (categoryPolicy.explicitlyDenies(id)) {
                return new Resolution(Rule.DENY, true);
            }
            if (categoryPolicy.explicitlyAllows(id)) {
                return new Resolution(Rule.ALLOW, true);
            }
        }

        Rule modRule = mods.get(id.getNamespace());
        if (modRule != null) {
            return new Resolution(modRule, true);
        }
        return new Resolution(unknownRule == null ? defaultRule : unknownRule, false);
    }

    public Rule decide(Identifier id, String category) {
        return resolve(id, category).rule();
    }

    public static ContentPolicy denyAll() {
        return new ContentPolicy(Rule.DENY, Rule.DENY, true, Map.of(), Map.of());
    }

    public static ContentPolicy allowAll() {
        return new ContentPolicy(Rule.ALLOW, null, false, Map.of(), Map.of());
    }
}
