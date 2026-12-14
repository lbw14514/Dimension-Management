package com.wuyulbw.dimensionmanagement.config;

import java.util.Set;
import net.minecraft.resources.Identifier;

/**
 * 维度级玩家状态规则。
 *
 * <p>effects.deny 命中就禁用；effects.allow 非空时变成白名单，只有列出的效果能用。
 * natural_regeneration 为 null 表示继承全局。
 */
public record PlayerStatePolicy(
        Boolean naturalRegeneration,
        Set<String> effectAllow,
        Set<String> effectDeny
) {
    public static PlayerStatePolicy inherit() {
        return new PlayerStatePolicy(null, Set.of(), Set.of());
    }

    public boolean effectAllowed(Identifier id) {
        if (matches(effectDeny, id)) {
            return false;
        }
        if (!effectAllow.isEmpty()) {
            return matches(effectAllow, id);
        }
        return true;
    }

    private static boolean matches(Set<String> values, Identifier id) {
        return values.contains(id.toString()) || values.contains(id.getNamespace() + ":*");
    }
}
