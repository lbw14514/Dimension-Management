package com.wuyulbw.dimensionmanagement.command;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import com.wuyulbw.dimensionmanagement.catalog.DimensionCatalog;
import com.wuyulbw.dimensionmanagement.catalog.DimensionSummary;
import com.wuyulbw.dimensionmanagement.config.ConfigService;
import com.wuyulbw.dimensionmanagement.config.DimensionConfig;
import com.wuyulbw.dimensionmanagement.config.DimensionConfigLoader;
import com.wuyulbw.dimensionmanagement.datapack.DatapackGenerator;
import com.wuyulbw.dimensionmanagement.datapack.DatapackService;
import java.util.Comparator;
import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.permissions.Permission;
import net.minecraft.server.permissions.PermissionLevel;

public final class DmCommand {
    private DmCommand() {
    }

    public static void register(
            CommandDispatcher<CommandSourceStack> dispatcher,
            ConfigService configService,
            DatapackService datapackService
    ) {
        dispatcher.register(Commands.literal("dm")
                .requires(source -> source.permissions().hasPermission(
                        new Permission.HasCommandLevel(PermissionLevel.byId(2))))
                .then(Commands.literal("list").executes(context -> list(context)))
                .then(Commands.literal("validate").executes(context -> validate(context, configService)))
                .then(Commands.literal("build").executes(context -> build(context, datapackService)))
                .then(Commands.literal("dump").executes(context -> dump(context, configService))));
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
