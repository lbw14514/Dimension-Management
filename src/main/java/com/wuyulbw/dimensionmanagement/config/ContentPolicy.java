package com.wuyulbw.dimensionmanagement.config;

import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.minecraft.resources.Identifier;

public record ContentPolicy(
        Rule defaultRule,
        Rule unknownRule,
        // 坑：logUnknown 目前只解析不记录，deny_and_log 不会写日志。
        boolean logUnknown,
        Map<String, Rule> mods,
        Map<String, CategoryPolicy> categories
) {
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

    public Rule decide(Identifier id, String category) {
        CategoryPolicy categoryPolicy = categories.get(category);
        if (categoryPolicy != null) {
            if (categoryPolicy.explicitlyDenies(id)) {
                return Rule.DENY;
            }
            if (categoryPolicy.explicitlyAllows(id)) {
                return Rule.ALLOW;
            }
        }

        Rule modRule = mods.get(id.getNamespace());
        if (modRule != null) {
            return modRule;
        }
        return unknownRule == null ? defaultRule : unknownRule;
    }

    public static ContentPolicy denyAll() {
        return new ContentPolicy(Rule.DENY, Rule.DENY, true, Map.of(), Map.of());
    }

    public static ContentPolicy allowAll() {
        return new ContentPolicy(Rule.ALLOW, null, true, Map.of(), Map.of());
    }
}
