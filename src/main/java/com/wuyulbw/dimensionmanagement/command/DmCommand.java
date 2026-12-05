package com.wuyulbw.dimensionmanagement.command;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.wuyulbw.dimensionmanagement.catalog.DimensionCatalog;
import com.wuyulbw.dimensionmanagement.catalog.DimensionSummary;
import com.wuyulbw.dimensionmanagement.config.ConfigService;
import com.wuyulbw.dimensionmanagement.config.DimensionConfig;
import com.wuyulbw.dimensionmanagement.config.DimensionConfigLoader;
import com.wuyulbw.dimensionmanagement.content.ContentPolicyService;
import com.wuyulbw.dimensionmanagement.datapack.DatapackGenerator;
import com.wuyulbw.dimensionmanagement.datapack.DatapackService;
import com.wuyulbw.dimensionmanagement.quarantine.QuarantineStore;
import java.util.Comparator;
import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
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
        DimensionConfigLoader.LoadResult result = configService.reload();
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

    private static int listQuarantine(CommandContext<CommandSourceStack> context, boolean all)
            throws CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        MinecraftServer server = context.getSource().getServer();
        QuarantineStore store = QuarantineStore.get(server);
        List<QuarantineStore.Entry> entries = all
                ? store.allEntries()
                : store.entries(player.getUUID());

        if (entries.isEmpty()) {
            context.getSource().sendSuccess(() -> Component.literal("暂存区为空"), false);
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
        context.getSource().sendSuccess(() -> Component.literal(message.toString()), false);
        return Command.SINGLE_SUCCESS;
    }

    private static int returnQuarantine(
            CommandContext<CommandSourceStack> context,
            ContentPolicyService policy,
            boolean claim
    ) throws CommandSyntaxException {
        String id = StringArgumentType.getString(context, "id");
        MinecraftServer server = context.getSource().getServer();
        QuarantineStore store = QuarantineStore.get(server);
        QuarantineStore.Entry entry = store.find(id);
        if (entry == null) {
            context.getSource().sendFailure(Component.literal("找不到暂存条目 " + id));
            return 0;
        }

        ServerPlayer target;
        if (claim) {
            target = context.getSource().getPlayerOrException();
        } else {
            target = server.getPlayerList().getPlayer(entry.player());
        }
        if (target == null) {
            context.getSource().sendFailure(Component.literal("目标玩家不在线，请用 claim 领取或等玩家上线"));
            return 0;
        }

        int moved = store.giveTo(target, id, policy);
        if (moved == 0) {
            context.getSource().sendFailure(Component.literal("背包已满或当前维度不允许该物品"));
            return 0;
        }
        context.getSource().sendSuccess(
                () -> Component.literal("已返还 " + moved + " 件物品给 " + target.getName().getString()),
                false
        );
        return Command.SINGLE_SUCCESS;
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
                .append(config.content().categories().size());
    }
}
