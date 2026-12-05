package com.wuyulbw.dimensionmanagement.content;

import com.wuyulbw.dimensionmanagement.config.ConfigService;
import com.wuyulbw.dimensionmanagement.config.ContentPolicy;
import com.wuyulbw.dimensionmanagement.config.DimensionConfig;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.Level;

public final class ContentPolicyService {
    public static final String CATEGORY_BLOCKS = "blocks";
    public static final String CATEGORY_ITEMS = "items";
    public static final String CATEGORY_ENTITIES = "entities";

    private final ConfigService configService;

    public ContentPolicyService(ConfigService configService) {
        this.configService = configService;
    }

    public boolean isAllowed(Level level, Identifier id, String category) {
        DimensionConfig config = configService.result().dimensions().get(level.dimension().identifier());
        return isAllowed(config, id, category);
    }

    static boolean isAllowed(DimensionConfig config, Identifier id, String category) {
        if (config == null || !config.enabled() || config.content() == null) {
            return true;
        }
        return config.content().decide(id, category) == ContentPolicy.Rule.ALLOW;
    }
}
