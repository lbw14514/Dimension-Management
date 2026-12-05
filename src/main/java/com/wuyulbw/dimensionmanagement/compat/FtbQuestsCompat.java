package com.wuyulbw.dimensionmanagement.compat;

import com.wuyulbw.dimensionmanagement.content.ContentPolicyService;
import com.wuyulbw.dimensionmanagement.quarantine.QuarantineStore;
import dev.ftb.mods.ftbquests.api.neoforge.FTBQuestsEvent.ClaimReward.GrantItem;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.NeoForge;

public final class FtbQuestsCompat {
    private static ContentPolicyService policy;

    private FtbQuestsCompat() {
    }

    public static void register(ContentPolicyService contentPolicyService) {
        policy = contentPolicyService;
        NeoForge.EVENT_BUS.addListener(FtbQuestsCompat::onGrantItem);
    }

    private static void onGrantItem(GrantItem event) {
        var data = event.getEventData();
        ServerPlayer player = data.player();
        ItemStack stack = data.stack();
        if (stack.isEmpty()) {
            return;
        }

        Identifier id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (id == null || policy.isAllowed(data.level(), id, ContentPolicyService.CATEGORY_ITEMS)) {
            return;
        }

        MinecraftServer server = data.level().getServer();
        if (server == null) {
            return;
        }

        event.setCanceled(true);
        QuarantineStore.get(server).quarantine(
                player,
                data.level().dimension().identifier(),
                stack.copy(),
                "ftbquests"
        );
        player.sendOverlayMessage(Component.translatable(
                "dimensionmanagement.message.content_quarantined",
                1
        ));
    }
}
