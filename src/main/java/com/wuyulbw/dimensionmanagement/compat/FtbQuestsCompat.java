package com.wuyulbw.dimensionmanagement.compat;

import com.mojang.logging.LogUtils;
import com.wuyulbw.dimensionmanagement.content.ContentPolicyService;
import dev.ftb.mods.ftbquests.api.neoforge.FTBQuestsEvent.ClaimReward.GrantItem;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;

public final class FtbQuestsCompat {
    private static final Logger LOGGER = LogUtils.getLogger();

    private static ContentPolicyService policy;

    private FtbQuestsCompat() {
    }

    public static void register(ContentPolicyService contentPolicyService) {
        policy = contentPolicyService;
        NeoForge.EVENT_BUS.addListener(FtbQuestsCompat::onGrantItem);
    }

    private static void onGrantItem(GrantItem event) {
        var data = event.getEventData();
        ItemStack stack = data.stack();
        if (stack.isEmpty()) {
            return;
        }

        Identifier id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        ServerLevel level = data.level();
        if (id == null || level == null) {
            return;
        }
        if (policy.isAllowed(level, id, ContentPolicyService.CATEGORY_ITEMS)) {
            return;
        }

        // 发放前取消，奖励不会进入背包，也不会被标记已领取
        event.setCanceled(true);
        LOGGER.warn(
                "FTB Quests 拒绝奖励 player={} item={} dimension={}",
                data.playerId(),
                id,
                level.dimension().identifier()
        );
    }
}
