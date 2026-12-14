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
        Map<String, CategoryPolicy> categories,
        Set<String> scan
) {
    // 老调用方不带 scan，补一个默认空集，避免全仓库改构造
    public ContentPolicy(
            Rule defaultRule,
            Rule unknownRule,
            boolean logUnknown,
            Map<String, Rule> mods,
            Map<String, CategoryPolicy> categories
    ) {
        this(defaultRule, unknownRule, logUnknown, mods, categories, Set.of());
    }

    public record Resolution(Rule rule, boolean explicit) {
    }

    public boolean isAllowAll() {
        return defaultRule == Rule.ALLOW
                && unknownRule == null
                && !logUnknown
                && mods.isEmpty()
                && categories.isEmpty();
    }

    // 声明为存储容器：需要按 NBT 深扫，和 allow/deny 是两条独立语义
    public boolean isDeclaredStorage(Identifier id) {
        return scan.contains(id.toString()) || scan.contains(id.getNamespace() + ":*");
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
        // 只支持精确 ID 和 namespace:*，写 * 或 #tag 会在加载时报错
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
        return new ContentPolicy(Rule.DENY, Rule.DENY, true, Map.of(), Map.of(), Set.of());
    }

    public static ContentPolicy allowAll() {
        return new ContentPolicy(Rule.ALLOW, null, false, Map.of(), Map.of(), Set.of());
    }
}
