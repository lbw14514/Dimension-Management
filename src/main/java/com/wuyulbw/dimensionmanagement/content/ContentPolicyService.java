package com.wuyulbw.dimensionmanagement.content;

import com.mojang.logging.LogUtils;
import com.wuyulbw.dimensionmanagement.config.ConfigService;
import com.wuyulbw.dimensionmanagement.config.ContentPolicy;
import com.wuyulbw.dimensionmanagement.config.DimensionConfig;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.level.Level;
import org.slf4j.Logger;

public final class ContentPolicyService {
    public static final String CATEGORY_BLOCKS = "blocks";
    public static final String CATEGORY_ITEMS = "items";
    public static final String CATEGORY_ENTITIES = "entities";

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int MAX_UNKNOWN_LOGS = 4096;
    private static volatile ContentPolicyService active;

    private final ConfigService configService;
    private final Set<String> loggedUnknown = ConcurrentHashMap.newKeySet();

    public ContentPolicyService(ConfigService configService) {
        this.configService = configService;
        active = this;
    }

    public static ContentPolicyService active() {
        return active;
    }

    public static boolean allowed(Level level, Identifier id, String category) {
        ContentPolicyService service = active;
        return service == null || service.isAllowed(level, id, category);
    }

    public static boolean allowed(Identifier dimension, Identifier id, String category) {
        ContentPolicyService service = active;
        return service == null || service.isAllowed(dimension, id, category);
    }

    public boolean isSafeMode() {
        return configService.isSafeMode();
    }

    public boolean isAllowed(Level level, Identifier id, String category) {
        return isAllowed(level.dimension().identifier(), id, category);
    }

    boolean isAllowed(Identifier dimensionId, Identifier id, String category) {
        if (configService.isSafeMode()) {
            return false;
        }
        DimensionConfig config = configService.result().dimensions().get(dimensionId);
        if (config == null || config.content() == null) {
            return true;
        }
        ContentPolicy.Resolution resolution = config.content().resolve(id, category);
        if (!resolution.explicit() && config.content().logUnknown()) {
            logUnknown(dimensionId, id, category, resolution.rule());
        }
        return resolution.rule() == ContentPolicy.Rule.ALLOW;
    }

    static boolean isAllowed(DimensionConfig config, Identifier id, String category) {
        if (config == null || config.content() == null) {
            return true;
        }
        return config.content().resolve(id, category).rule() == ContentPolicy.Rule.ALLOW;
    }

    // 是否被声明为存储容器：安全模式下不深扫，避免把全部内容反复入仓
    public boolean isDeclaredStorage(Level level, Identifier id) {
        if (id == null || configService.isSafeMode()) {
            return false;
        }
        DimensionConfig config = configService.result().dimensions().get(
                level.dimension().identifier()
        );
        return config != null && config.content() != null && config.content().isDeclaredStorage(id);
    }

    // 权限等级达到配置值的管理员跳过玩家物品扫描；安全模式不豁免
    public boolean isScanExempt(ServerPlayer player) {
        if (configService.isSafeMode()) {
            return false;
        }
        int level = configService.playerScanExemptPermissionLevel();
        if (level <= 0) {
            return false;
        }
        PermissionSet permissions = player.permissions();
        return switch (level) {
            case 1 -> permissions.hasPermission(Permissions.COMMANDS_MODERATOR);
            case 2 -> permissions.hasPermission(Permissions.COMMANDS_GAMEMASTER);
            case 3 -> permissions.hasPermission(Permissions.COMMANDS_ADMIN);
            case 4 -> permissions.hasPermission(Permissions.COMMANDS_OWNER);
            default -> false;
        };
    }

    public boolean explicitlyDenied(Level level, Identifier id, String category) {
        if (configService.isSafeMode()) {
            return false;
        }
        DimensionConfig config = configService.result().dimensions().get(
                level.dimension().identifier()
        );
        if (config == null || config.content() == null) {
            return false;
        }
        ContentPolicy.Resolution resolution = config.content().resolve(id, category);
        return resolution.explicit() && resolution.rule() == ContentPolicy.Rule.DENY;
    }

    private void logUnknown(Identifier dimension, Identifier id, String category, ContentPolicy.Rule rule) {
        if (loggedUnknown.size() >= MAX_UNKNOWN_LOGS) {
            if (loggedUnknown.add("__limit__")) {
                LOGGER.warn("未知内容日志达到上限 {}，后续不再逐条记录", MAX_UNKNOWN_LOGS);
            }
            return;
        }
        String key = dimension + "|" + category + "|" + id;
        if (loggedUnknown.add(key)) {
            LOGGER.warn("维度 {} 的未知内容 {}（{}），按 {} 处理", dimension, id, category, rule);
        }
    }
}
