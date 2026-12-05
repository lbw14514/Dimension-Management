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
        open(player, 1, message);
    }

    public static void open(ServerPlayer player, int requestedPage, String message) {
        if (!QuarantineActions.canOpen(player)) {
            PacketDistributor.sendToPlayer(
                    player,
                    new QuarantineDataPayload(List.of(), "没有权限查看暂存区", 0, 1, 1)
            );
            return;
        }
        MinecraftServer server = player.level().getServer();
        if (server == null) {
            return;
        }

        QuarantineStore store = QuarantineStore.get(server);
        List<QuarantineStore.Entry> all = store.allEntries();
        int pageSize = QuarantineDataPayload.PAGE_SIZE;
        int pages = Math.max(1, (all.size() + pageSize - 1) / pageSize);
        int page = Math.min(Math.max(1, requestedPage), pages);
        int from = (page - 1) * pageSize;
        int to = Math.min(from + pageSize, all.size());

        List<QuarantineDataPayload.Entry> entries = new ArrayList<>();
        for (int index = from; index < to; index++) {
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

        PacketDistributor.sendToPlayer(
                player,
                new QuarantineDataPayload(
                        entries,
                        message == null ? "" : message,
                        all.size(),
                        page,
                        pages
                )
        );
    }

    private static void handleAction(QuarantineActionPayload payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) {
            return;
        }
        context.enqueueWork(() -> {
            try {
                if (!QuarantineActions.canOpen(player)) {
                    open(player, payload.page(), "没有权限操作暂存区");
                    return;
                }
                if (payload.action() == QuarantineActionPayload.ACTION_REFRESH) {
                    open(player, payload.page(), "");
                    return;
                }
                ContentPolicyService policy = ContentPolicyService.active();
                if (policy == null) {
                    open(player, payload.page(), "内容策略未初始化");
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
                open(player, payload.page(), result.message());
            } catch (RuntimeException exception) {
                open(player, payload.page(), "操作失败: " + exception.getMessage());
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
