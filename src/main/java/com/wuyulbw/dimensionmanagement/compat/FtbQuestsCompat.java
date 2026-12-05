package com.wuyulbw.dimensionmanagement.compat;

import com.mojang.logging.LogUtils;
import com.wuyulbw.dimensionmanagement.content.ContentPolicyService;
import com.wuyulbw.dimensionmanagement.content.InventorySanitizer;
import dev.ftb.mods.ftbquests.api.neoforge.FTBQuestsEvent.ClaimReward.GrantItem;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

public final class FtbQuestsCompat {
    private static final Logger LOGGER = LogUtils.getLogger();
    // 同一玩家可能在同一 tick 多次领取，保留最晚目标 tick，下一 tick 统一清洗一次
    private static final Map<UUID, PendingSanitize> PENDING_SANITIZE = new LinkedHashMap<>();

    private static ContentPolicyService policy;
    private static InventorySanitizer sanitizer;

    private FtbQuestsCompat() {
    }

    public static void register(ContentPolicyService contentPolicyService, InventorySanitizer inventorySanitizer) {
        policy = contentPolicyService;
        sanitizer = inventorySanitizer;
        NeoForge.EVENT_BUS.addListener(FtbQuestsCompat::onGrantItem);
        NeoForge.EVENT_BUS.addListener(FtbQuestsCompat::onServerTickPre);
    }

    private static void onGrantItem(GrantItem event) {
        var data = event.getEventData();
        ItemStack stack = data.stack();
        if (stack.isEmpty()) {
            return;
        }

        Identifier id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (id == null) {
            return;
        }

        ServerLevel level = data.level();
        if (level == null) {
            return;
        }
        if (policy.isAllowed(level, id, ContentPolicyService.CATEGORY_ITEMS)) {
            return;
        }

        ServerPlayer player = data.player();
        if (player == null) {
            // 离线自动领取拿不到 ServerPlayer，取消事件会导致奖励永远不被标记已领取，这里只记录并放行
            LOGGER.warn(
                    "FTB Quests 离线领取违禁物品奖励，跳过自动清洗: player={} item={} dimension={}",
                    data.playerId(),
                    id,
                    level.dimension().identifier()
            );
            return;
        }

        MinecraftServer server = level.getServer();
        if (server == null) {
            return;
        }

        // GrantItem 触发时物品还没进背包，必须推迟到下一 tick 再扫描，否则扫描不到刚发放的物品
        long targetTick = server.getTickCount() + 1L;
        PENDING_SANITIZE.merge(
                player.getUUID(),
                new PendingSanitize(server, targetTick),
                (existing, incoming) -> incoming.targetTick() > existing.targetTick() ? incoming : existing
        );
    }

    private static void onServerTickPre(ServerTickEvent.Pre event) {
        if (PENDING_SANITIZE.isEmpty()) {
            return;
        }

        MinecraftServer server = event.getServer();
        Iterator<Map.Entry<UUID, PendingSanitize>> iterator = PENDING_SANITIZE.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<UUID, PendingSanitize> entry = iterator.next();
            PendingSanitize pending = entry.getValue();
            if (pending.server() != server) {
                iterator.remove();
                continue;
            }
            if (server.getTickCount() < pending.targetTick()) {
                continue;
            }

            iterator.remove();
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
            if (player != null) {
                sanitizer.sanitize(player);
            }
        }
    }

    private record PendingSanitize(MinecraftServer server, long targetTick) {
    }
}
