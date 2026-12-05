package com.wuyulbw.dimensionmanagement.network;

import com.wuyulbw.dimensionmanagement.content.ContentPolicyService;
import com.wuyulbw.dimensionmanagement.quarantine.QuarantineActions;
import com.wuyulbw.dimensionmanagement.quarantine.QuarantineStore;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

public final class QuarantineNetwork {
    private QuarantineNetwork() {
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToClient(QuarantineDataPayload.TYPE, QuarantineDataPayload.STREAM_CODEC);
        registrar.playToServer(
                QuarantineActionPayload.TYPE,
                QuarantineActionPayload.STREAM_CODEC,
                QuarantineNetwork::handleAction
        );
    }

    public static void open(ServerPlayer player, String message) {
        if (!QuarantineActions.canOpen(player)) {
            PacketDistributor.sendToPlayer(
                    player,
                    new QuarantineDataPayload(List.of(), "没有权限查看暂存区", 0)
            );
            return;
        }
        MinecraftServer server = player.level().getServer();
        if (server == null) {
            return;
        }
        QuarantineStore store = QuarantineStore.get(server);
        List<QuarantineStore.Entry> all = store.allEntries();
        List<QuarantineDataPayload.Entry> entries = new ArrayList<>();
        int limit = Math.min(all.size(), QuarantineDataPayload.MAX_ENTRIES);
        for (int index = 0; index < limit; index++) {
            QuarantineStore.Entry entry = all.get(index);
            int count = 0;
            for (ItemStack stack : entry.stacks()) {
                count += stack.getCount();
            }
            ItemStack first = entry.stacks().isEmpty()
                    ? ItemStack.EMPTY
                    : entry.stacks().get(0);
            String itemLabel = "空";
            if (!first.isEmpty()) {
                var itemId = BuiltInRegistries.ITEM.getKey(first.getItem());
                itemLabel = first.getHoverName().getString()
                        + (itemId == null ? "" : " (" + itemId + ")");
            }
            entries.add(new QuarantineDataPayload.Entry(
                    entry.id(),
                    ownerName(server, entry.player()),
                    entry.sourceDimension().toString(),
                    entry.reason().isEmpty() ? "-" : entry.reason(),
                    entry.createdAt(),
                    itemLabel,
                    count
            ));
        }
        String finalMessage = message == null ? "" : message;
        if (all.size() > limit) {
            finalMessage = (finalMessage.isEmpty() ? "" : finalMessage + "；")
                    + "仅显示前 " + limit + " 条，共 " + all.size() + " 条";
        }
        PacketDistributor.sendToPlayer(
                player,
                new QuarantineDataPayload(entries, finalMessage, all.size())
        );
    }

    private static void handleAction(QuarantineActionPayload payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) {
            return;
        }
        context.enqueueWork(() -> {
            try {
                if (!QuarantineActions.canOpen(player)) {
                    open(player, "没有权限操作暂存区");
                    return;
                }
                if (payload.action() == QuarantineActionPayload.ACTION_REFRESH) {
                    open(player, "");
                    return;
                }
                ContentPolicyService policy = ContentPolicyService.active();
                if (policy == null) {
                    open(player, "内容策略未初始化");
                    return;
                }
                QuarantineActions.Result result = switch (payload.action()) {
                    case QuarantineActionPayload.ACTION_RETURN -> QuarantineActions.returnEntry(
                            player,
                            payload.entryId(),
                            false,
                            policy
                    );
                    case QuarantineActionPayload.ACTION_CLAIM -> QuarantineActions.returnEntry(
                            player,
                            payload.entryId(),
                            true,
                            policy
                    );
                    case QuarantineActionPayload.ACTION_DESTROY -> QuarantineActions.destroy(
                            player,
                            payload.entryId()
                    );
                    default -> new QuarantineActions.Result(false, "未知操作");
                };
                open(player, result.message());
            } catch (RuntimeException exception) {
                open(player, "操作失败: " + exception.getMessage());
            }
        });
    }

    private static String ownerName(MinecraftServer server, java.util.UUID owner) {
        if (owner.equals(QuarantineStore.SYSTEM_PLAYER)) {
            return "系统";
        }
        ServerPlayer online = server.getPlayerList().getPlayer(owner);
        return online != null ? online.getName().getString() : owner.toString().substring(0, 8);
    }
}
