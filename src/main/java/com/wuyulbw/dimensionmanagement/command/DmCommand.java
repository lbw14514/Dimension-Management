package com.wuyulbw.dimensionmanagement.command;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.wuyulbw.dimensionmanagement.catalog.DimensionCatalog;
import com.wuyulbw.dimensionmanagement.catalog.DimensionSummary;
import com.wuyulbw.dimensionmanagement.config.ConfigService;
import com.wuyulbw.dimensionmanagement.config.DimensionConfig;
import com.wuyulbw.dimensionmanagement.config.DimensionConfigLoader;
import com.wuyulbw.dimensionmanagement.content.ContentPolicyService;
import com.wuyulbw.dimensionmanagement.datapack.DatapackGenerator;
import com.wuyulbw.dimensionmanagement.datapack.DatapackService;
import com.wuyulbw.dimensionmanagement.quarantine.QuarantineStore;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permission;
import net.minecraft.server.permissions.PermissionLevel;

public final class DmCommand {
    private DmCommand() {
    }

    public static void register(
            CommandDispatcher<CommandSourceStack> dispatcher,
            ConfigService configService,
            DatapackService datapackService,
            ContentPolicyService contentPolicyService
    ) {
        dispatcher.register(Commands.literal("dm")
                .requires(source -> source.permissions().hasPermission(
                        new Permission.HasCommandLevel(PermissionLevel.byId(2))))
                .then(Commands.literal("list").executes(context -> list(context)))
                .then(Commands.literal("validate").executes(context -> validate(context, configService)))
                .then(Commands.literal("build").executes(context -> build(context, datapackService)))
                .then(Commands.literal("dump").executes(context -> dump(context, configService)))
                .then(Commands.literal("export").executes(context -> export(context, configService)))
                .then(Commands.literal("weather").executes(context -> weather(context, configService)))
                .then(Commands.literal("quarantine")
                        .then(Commands.literal("list")
                                .executes(context -> listQuarantine(context, false)))
                        .then(Commands.literal("listall")
                                .executes(context -> listQuarantine(context, true)))
                        .then(Commands.literal("return")
                                .then(Commands.argument("id", StringArgumentType.word())
                                        .executes(context -> returnQuarantine(
                                                context,
                                                contentPolicyService,
                                                false
                                        ))))
                        .then(Commands.literal("claim")
                                .then(Commands.argument("id", StringArgumentType.word())
                                        .executes(context -> returnQuarantine(
                                                context,
                                                contentPolicyService,
                                                true
                                        ))))
                        .then(Commands.literal("destroy")
                                .then(Commands.argument("id", StringArgumentType.word())
                                        .executes(context -> destroyQuarantine(context))))));
    }

    private static int list(CommandContext<CommandSourceStack> context) {
        List<DimensionSummary> summaries = DimensionCatalog.snapshot(context.getSource().getServer());
        StringBuilder message = new StringBuilder("维度 ").append(summaries.size()).append(" 个");
        for (DimensionSummary summary : summaries) {
            message.append('\n')
                    .append(summary.id())
                    .append(" | ")
                    .append(summary.loaded() ? "已加载" : "未加载")
                    .append(" | ")
                    .append(summary.dimensionType());
        }
        context.getSource().sendSuccess(() -> Component.literal(message.toString()), false);
        return Command.SINGLE_SUCCESS;
    }

    private static int validate(CommandContext<CommandSourceStack> context, ConfigService configService) {
        DimensionConfigLoader.LoadResult result = configService.validate();
        if (result.hasErrors()) {
            context.getSource().sendFailure(Component.literal("配置有 " + result.errors().size() + " 个错误"));
            for (String error : result.errors()) {
                context.getSource().sendFailure(Component.literal(error));
            }
            return 0;
        }
        context.getSource().sendSuccess(
                () -> Component.literal("配置校验通过，共 " + result.dimensions().size() + " 个维度"),
                false
        );
        return Command.SINGLE_SUCCESS;
    }

    private static int build(CommandContext<CommandSourceStack> context, DatapackService datapackService) {
        DatapackGenerator.GenerationResult result = datapackService.generate(context.getSource().getServer());
        if (result.hasErrors()) {
            context.getSource().sendFailure(Component.literal("数据包生成有 " + result.errors().size() + " 个错误"));
            for (String error : result.errors()) {
                context.getSource().sendFailure(Component.literal(error));
            }
            return 0;
        }
        context.getSource().sendSuccess(
                () -> Component.literal("已生成 " + result.generated() + " 个维度到 " + result.packDir() + "，重启后生效"),
                false
        );
        return Command.SINGLE_SUCCESS;
    }

    private static int dump(CommandContext<CommandSourceStack> context, ConfigService configService) {
        DimensionConfigLoader.LoadResult result = configService.result();
        StringBuilder message = new StringBuilder("配置目录: ").append(result.configDir());
        message.append("\n维度: ").append(result.dimensions().size());
        message.append("\n错误: ").append(result.errors().size());

        result.dimensions().values().stream()
                .sorted(Comparator.comparing(config -> config.id().toString()))
                .forEach(config -> appendDimension(message, config));

        context.getSource().sendSuccess(() -> Component.literal(message.toString()), false);
        return Command.SINGLE_SUCCESS;
    }

    private static int weather(CommandContext<CommandSourceStack> context, ConfigService configService) {
        MinecraftServer server = context.getSource().getServer();
        for (ServerLevel level : server.getAllLevels()) {
            context.getSource().sendSuccess(
                    () -> Component.literal(
                            level.dimension().identifier()
                                    + " raining=" + level.isRaining()
                                    + " thundering=" + level.isThundering()
                    ),
                    false
            );
        }
        return Command.SINGLE_SUCCESS;
    }

    private static int export(CommandContext<CommandSourceStack> context, ConfigService configService) {
        try {
            Path profile = configService.exportProfile(context.getSource().getServer());
            context.getSource().sendSuccess(
                    () -> Component.literal("已刷新运行时维度配置 " + profile),
                    false
            );
            return Command.SINGLE_SUCCESS;
        } catch (IOException exception) {
            context.getSource().sendFailure(Component.literal("刷新失败: " + exception.getMessage()));
            return 0;
        }
    }

    private static int listQuarantine(CommandContext<CommandSourceStack> context, boolean all) {
        CommandSourceStack source = context.getSource();
        MinecraftServer server = source.getServer();
        QuarantineStore store = QuarantineStore.get(server);

        List<QuarantineStore.Entry> entries;
        if (all) {
            entries = store.allEntries();
        } else {
            ServerPlayer player = source.getPlayer();
            if (player == null) {
                source.sendFailure(Component.literal("控制台无法确定玩家，请使用 quarantine listall 查看全部条目"));
                return 0;
            }
            entries = store.entries(player.getUUID());
        }

        if (entries.isEmpty()) {
            source.sendSuccess(() -> Component.literal("暂存区为空"), false);
            return Command.SINGLE_SUCCESS;
        }

        StringBuilder message = new StringBuilder("暂存区 ").append(entries.size()).append(" 条");
        for (QuarantineStore.Entry entry : entries) {
            message.append('\n')
                    .append(entry.id())
                    .append(" | 玩家=")
                    .append(entry.player())
                    .append(" | 来源=")
                    .append(entry.sourceDimension())
                    .append(" | 原因=")
                    .append(entry.reason())
                    .append(" | 物品=")
                    .append(entry.stacks().size());
        }
        source.sendSuccess(() -> Component.literal(message.toString()), false);
        return Command.SINGLE_SUCCESS;
    }

    private static int returnQuarantine(
            CommandContext<CommandSourceStack> context,
            ContentPolicyService policy,
            boolean claim
    ) {
        CommandSourceStack source = context.getSource();
        String id = StringArgumentType.getString(context, "id");
        MinecraftServer server = source.getServer();
        QuarantineStore store = QuarantineStore.get(server);
        QuarantineStore.Entry entry = store.find(id);
        if (entry == null) {
            source.sendFailure(Component.literal("找不到暂存条目 " + id));
            return 0;
        }

        ServerPlayer target;
        if (claim) {
            ServerPlayer player = source.getPlayer();
            if (player == null) {
                source.sendFailure(Component.literal("控制台不能使用 claim，请使用 return 返还给条目归属玩家，或使用 destroy"));
                return 0;
            }
            boolean ownEntry = entry.player().equals(player.getUUID());
            if (!ownEntry && !hasAdmin(source)) {
                if (entry.player().equals(QuarantineStore.SYSTEM_PLAYER)) {
                    source.sendFailure(Component.literal("该系统条目需要管理员权限，请联系管理员领取或使用 quarantine destroy"));
                } else {
                    source.sendFailure(Component.literal("该条目属于其他玩家，只能由本人领取，或由管理员处理"));
                }
                return 0;
            }
            target = player;
        } else {
            if (entry.player().equals(QuarantineStore.SYSTEM_PLAYER)) {
                source.sendFailure(Component.literal("系统条目没有归属玩家，请使用 claim（需要管理员权限）或 destroy 处理"));
                return 0;
            }
            target = server.getPlayerList().getPlayer(entry.player());
        }

        if (target == null) {
            source.sendFailure(Component.literal("目标玩家不在线，请让本人使用 claim 领取或等玩家上线"));
            return 0;
        }

        int moved = store.giveTo(target, id, policy);
        if (moved == 0) {
            source.sendFailure(Component.literal("背包已满或当前维度不允许该物品"));
            return 0;
        }
        boolean adminClaim = claim && !entry.player().equals(target.getUUID());
        source.sendSuccess(
                () -> Component.literal((adminClaim ? "管理员已领取 " : "已返还 ")
                        + moved + " 件物品给 " + target.getName().getString()),
                false
        );
        return Command.SINGLE_SUCCESS;
    }

    private static boolean hasAdmin(CommandSourceStack source) {
        return source.permissions().hasPermission(new Permission.HasCommandLevel(PermissionLevel.byId(3)));
    }

    private static int destroyQuarantine(CommandContext<CommandSourceStack> context) {
        String id = StringArgumentType.getString(context, "id");
        QuarantineStore store = QuarantineStore.get(context.getSource().getServer());
        if (store.remove(id) == null) {
            context.getSource().sendFailure(Component.literal("找不到暂存条目 " + id));
            return 0;
        }
        context.getSource().sendSuccess(() -> Component.literal("已销毁暂存条目 " + id), false);
        return Command.SINGLE_SUCCESS;
    }

    private static void appendDimension(StringBuilder message, DimensionConfig config) {
        message.append('\n')
                .append(config.id())
                .append(" | enabled=")
                .append(config.enabled())
                .append(" | source=")
                .append(config.source())
                .append(" | mods=")
                .append(config.content().mods().size())
                .append(" | categories=")
                .append(config.content().categories().size())
                .append(" | structures=")
                .append(config.structures());
    }
}
