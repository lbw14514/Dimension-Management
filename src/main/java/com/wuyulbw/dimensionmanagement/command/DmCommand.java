package com.wuyulbw.dimensionmanagement.command;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.wuyulbw.dimensionmanagement.audit.QuarantineAuditLog;
import com.wuyulbw.dimensionmanagement.catalog.DimensionCatalog;
import com.wuyulbw.dimensionmanagement.catalog.DimensionSummary;
import com.wuyulbw.dimensionmanagement.compat.CompatibilityCatalog;
import com.wuyulbw.dimensionmanagement.config.ConfigService;
import com.wuyulbw.dimensionmanagement.config.DimensionConfig;
import com.wuyulbw.dimensionmanagement.config.DimensionConfigLoader;
import com.wuyulbw.dimensionmanagement.content.ContentPolicyService;
import com.wuyulbw.dimensionmanagement.datapack.DatapackGenerator;
import com.wuyulbw.dimensionmanagement.datapack.DatapackService;
import com.wuyulbw.dimensionmanagement.network.QuarantineNetwork;
import com.wuyulbw.dimensionmanagement.quarantine.QuarantineActions;
import com.wuyulbw.dimensionmanagement.quarantine.QuarantineStore;
import com.wuyulbw.dimensionmanagement.rules.DimensionRulesService;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permission;
import net.minecraft.server.permissions.PermissionLevel;
import net.minecraft.world.entity.Relative;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.fml.ModList;

public final class DmCommand {
    private static final DateTimeFormatter QUARANTINE_TIME = DateTimeFormatter
            .ofPattern("MM-dd HH:mm")
            .withZone(ZoneId.systemDefault());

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
                        new Permission.HasCommandLevel(PermissionLevel.byId(4))))
                .then(Commands.literal("list").executes(context -> list(context)))
                .then(Commands.literal("validate").executes(context -> validate(context, configService)))
                .then(Commands.literal("audit")
                        .executes(context -> audit(context, 20))
                        .then(Commands.argument("limit", IntegerArgumentType.integer(1, 200))
                                .executes(context -> audit(
                                        context,
                                        IntegerArgumentType.getInteger(context, "limit")
                                ))))
                .then(Commands.literal("reload").executes(context -> reload(context, configService)))
                .then(Commands.literal("tp")
                        .then(Commands.argument("player", EntityArgument.player())
                                .then(Commands.argument("dimension", StringArgumentType.string())
                                        .suggests((context, builder) -> {
                                            context.getSource().getServer().getAllLevels().forEach(level ->
                                                    builder.suggest(level.dimension().identifier().toString()));
                                            return builder.buildFuture();
                                        })
                                        .executes(context -> teleport(context, false))
                                        .then(Commands.argument("x", DoubleArgumentType.doubleArg())
                                                .then(Commands.argument("y", DoubleArgumentType.doubleArg())
                                                        .then(Commands.argument("z", DoubleArgumentType.doubleArg())
                                                                .executes(context -> teleport(context, true))))))))
                .then(Commands.literal("debug")
                        .then(Commands.literal("tp")
                                .then(Commands.argument("dimension", StringArgumentType.string())
                                        .suggests((context, builder) -> {
                                            context.getSource().getServer().getAllLevels().forEach(level ->
                                                    builder.suggest(level.dimension().identifier().toString()));
                                            return builder.buildFuture();
                                        })
                                        .executes(context -> debugTeleport(context, false))
                                        .then(Commands.argument("x", DoubleArgumentType.doubleArg())
                                                .then(Commands.argument("y", DoubleArgumentType.doubleArg())
                                                        .then(Commands.argument("z", DoubleArgumentType.doubleArg())
                                                                .executes(context -> debugTeleport(context, true))))))))
                .then(Commands.literal("safe-mode")
                        .executes(context -> safeModeStatus(context, configService))
                        .then(Commands.literal("on").executes(context -> safeModeOn(context, configService)))
                        .then(Commands.literal("off").executes(context -> safeModeOff(context, configService))))
                .then(Commands.literal("build").executes(context -> build(context, datapackService)))
                .then(Commands.literal("dump").executes(context -> dump(context, configService)))
                .then(Commands.literal("export").executes(context -> export(context, configService)))
                .then(Commands.literal("weather").executes(context -> weather(context, configService)))
                .then(Commands.literal("compat").executes(context -> compat(context)))
                .then(Commands.literal("quarantine")
                        .then(Commands.literal("gui").executes(context -> quarantineGui(context)))
                        .then(Commands.literal("menu")
                                .executes(context -> quarantineMenu(context, 1))
                                .then(Commands.argument("page", IntegerArgumentType.integer(1))
                                        .executes(context -> quarantineMenu(
                                                context,
                                                IntegerArgumentType.getInteger(context, "page")
                                        ))))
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
                        .then(Commands.literal("transfer")
                                .then(Commands.argument("id", StringArgumentType.word())
                                        .then(Commands.argument("player", EntityArgument.player())
                                                .executes(context -> transferQuarantine(
                                                        context,
                                                        contentPolicyService
                                                )))))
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

    private static int audit(CommandContext<CommandSourceStack> context, int limit) {
        CommandSourceStack source = context.getSource();
        List<String> lines = QuarantineAuditLog.recent(source.getServer(), limit);
        source.sendSuccess(
                () -> Component.literal("暂存区审计日志").withStyle(ChatFormatting.GOLD),
                false
        );
        if (lines.isEmpty()) {
            source.sendSuccess(() -> Component.literal("审计日志为空"), false);
            return Command.SINGLE_SUCCESS;
        }
        for (String line : lines) {
            source.sendSuccess(() -> Component.literal(line), false);
        }
        return Command.SINGLE_SUCCESS;
    }

    private static int reload(CommandContext<CommandSourceStack> context, ConfigService configService) {
        CommandSourceStack source = context.getSource();
        MinecraftServer server = source.getServer();
        DimensionConfigLoader.LoadResult result = configService.reload(server);
        if (result.hasErrors()) {
            source.sendFailure(Component.literal("重载失败，共 " + result.errors().size() + " 个错误"));
            for (String error : result.errors()) {
                source.sendFailure(Component.literal(error));
            }
            return 0;
        }
        List<String> invalid = configService.validateKnownContentIds(server);
        if (!invalid.isEmpty()) {
            configService.enterSafeMode("重载时内容 ID 校验失败");
            for (String error : invalid) {
                source.sendFailure(Component.literal(error));
            }
            return 0;
        }
        DimensionRulesService.reload(server, result);
        source.sendSuccess(
                () -> Component.literal(
                        "已重载 " + result.dimensions().size()
                                + " 个维度；世界生成改动仍需 /dm build 和重启"
                ),
                true
        );
        return Command.SINGLE_SUCCESS;
    }

    private static int teleport(
            CommandContext<CommandSourceStack> context,
            boolean withCoordinates
    ) throws CommandSyntaxException {
        ServerPlayer target = EntityArgument.getPlayer(context, "player");
        return teleportToDimension(context, target, withCoordinates);
    }

    private static int debugTeleport(
            CommandContext<CommandSourceStack> context,
            boolean withCoordinates
    ) throws CommandSyntaxException {
        ServerPlayer target = context.getSource().getPlayerOrException();
        return teleportToDimension(context, target, withCoordinates);
    }

    private static int teleportToDimension(
            CommandContext<CommandSourceStack> context,
            ServerPlayer target,
            boolean withCoordinates
    ) {
        CommandSourceStack source = context.getSource();
        String rawDimension = StringArgumentType.getString(context, "dimension");
        Identifier dimensionId = Identifier.tryParse(rawDimension);
        if (dimensionId == null) {
            source.sendFailure(Component.literal("无效维度 ID: " + rawDimension));
            return 0;
        }
        ResourceKey<Level> dimensionKey = ResourceKey.create(Registries.DIMENSION, dimensionId);
        ServerLevel level = source.getServer().getLevel(dimensionKey);
        if (level == null) {
            source.sendFailure(Component.literal("维度未加载: " + dimensionId));
            return 0;
        }

        double x;
        double y;
        double z;
        if (withCoordinates) {
            x = DoubleArgumentType.getDouble(context, "x");
            y = DoubleArgumentType.getDouble(context, "y");
            z = DoubleArgumentType.getDouble(context, "z");
        } else {
            BlockPos spawn = spawnPosition(level);
            if (spawn == null) {
                source.sendFailure(Component.literal("目标维度没有可用出生点，请指定坐标"));
                return 0;
            }
            x = spawn.getX() + 0.5;
            y = spawn.getY();
            z = spawn.getZ() + 0.5;
        }

        if (!target.teleportTo(
                level,
                x,
                y,
                z,
                Set.<Relative>of(),
                target.getYRot(),
                target.getXRot(),
                true
        )) {
            source.sendFailure(Component.literal("传送失败"));
            return 0;
        }
        source.sendSuccess(
                () -> Component.literal(
                        "已传送 " + target.getName().getString()
                                + " 到 " + dimensionId
                                + " (" + x + ", " + y + ", " + z + ")"
                ),
                true
        );
        return Command.SINGLE_SUCCESS;
    }

    private static BlockPos spawnPosition(ServerLevel level) {
        // 26.1.2 的 getRespawnData 是全局主世界数据，非主世界要自己找 0,0 表面
        if (level.getRespawnData().dimension().equals(level.dimension())) {
            return level.getRespawnData().pos();
        }
        level.getChunk(0, 0);
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, 0, 0);
        return y <= level.getMinY() ? null : new BlockPos(0, y, 0);
    }

    private static int safeModeStatus(CommandContext<CommandSourceStack> context, ConfigService configService) {
        boolean enabled = configService.isSafeMode();
        context.getSource().sendSuccess(
                () -> Component.literal("安全模式: " + (enabled ? "开启" : "关闭")),
                false
        );
        return Command.SINGLE_SUCCESS;
    }

    private static int safeModeOn(CommandContext<CommandSourceStack> context, ConfigService configService) {
        configService.enterSafeMode("命令开启");
        context.getSource().sendSuccess(
                () -> Component.literal("已开启安全模式"),
                true
        );
        return Command.SINGLE_SUCCESS;
    }

    private static int safeModeOff(CommandContext<CommandSourceStack> context, ConfigService configService) {
        CommandSourceStack source = context.getSource();
        MinecraftServer server = source.getServer();
        DimensionConfigLoader.LoadResult result = configService.reload(server);
        if (result.hasErrors()) {
            source.sendFailure(Component.literal("仍无法退出安全模式，共 " + result.errors().size() + " 个错误"));
            for (String error : result.errors()) {
                source.sendFailure(Component.literal(error));
            }
            return 0;
        }
        List<String> invalid = configService.validateKnownContentIds(server);
        if (!invalid.isEmpty()) {
            configService.enterSafeMode("内容 ID 校验失败");
            for (String error : invalid) {
                source.sendFailure(Component.literal(error));
            }
            return 0;
        }
        DimensionRulesService.reload(server, result);
        source.sendSuccess(() -> Component.literal("已关闭安全模式"), true);
        return Command.SINGLE_SUCCESS;
    }

    private static int quarantineGui(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        QuarantineNetwork.open(player, "");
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

    private static int compat(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        source.sendSuccess(
                () -> Component.literal("兼容性清单").withStyle(ChatFormatting.GOLD),
                false
        );
        for (CompatibilityCatalog.Entry entry : CompatibilityCatalog.ENTRIES) {
            boolean loaded = !entry.modId().isEmpty() && ModList.get().isLoaded(entry.modId());
            String loadedText = entry.modId().isEmpty() ? "内置" : (loaded ? "已加载" : "未加载");
            source.sendSuccess(
                    () -> Component.literal(
                            entry.name()
                                    + " | " + loadedText
                                    + " | " + entry.mode()
                                    + " | " + entry.status()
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

    private static int quarantineMenu(CommandContext<CommandSourceStack> context, int page) {
        CommandSourceStack source = context.getSource();
        QuarantineStore store = QuarantineStore.get(source.getServer());
        List<QuarantineStore.Entry> entries = store.allEntries();
        int pageSize = 8;
        int pages = Math.max(1, (entries.size() + pageSize - 1) / pageSize);
        int current = Math.min(Math.max(1, page), pages);
        source.sendSuccess(
                () -> Component.literal(
                        "暂存区 第 " + current + "/" + pages + " 页，共 " + entries.size() + " 条"
                ).withStyle(ChatFormatting.GOLD),
                false
        );
        if (entries.isEmpty()) {
            source.sendSuccess(() -> Component.literal("暂存区为空"), false);
            return Command.SINGLE_SUCCESS;
        }

        int from = (current - 1) * pageSize;
        int to = Math.min(from + pageSize, entries.size());
        for (int index = from; index < to; index++) {
            QuarantineStore.Entry entry = entries.get(index);
            source.sendSuccess(() -> quarantineLine(entry, source.getServer()), false);
        }

        MutableComponent navigation = Component.literal("");
        if (current > 1) {
            navigation.append(button("[上一页]", "dm quarantine menu " + (current - 1), ChatFormatting.AQUA));
            navigation.append(Component.literal(" "));
        }
        if (current < pages) {
            navigation.append(button("[下一页]", "dm quarantine menu " + (current + 1), ChatFormatting.AQUA));
        }
        if (!navigation.getString().isEmpty()) {
            source.sendSuccess(() -> navigation, false);
        }
        return Command.SINGLE_SUCCESS;
    }

    private static MutableComponent quarantineLine(
            QuarantineStore.Entry entry,
            MinecraftServer server
    ) {
        ItemStack first = entry.stacks().isEmpty() ? ItemStack.EMPTY : entry.stacks().get(0);
        int total = 0;
        for (ItemStack stack : entry.stacks()) {
            total += stack.getCount();
        }
        String item = first.isEmpty() ? "空" : first.getHoverName().getString();
        String reason = entry.reason().isEmpty() ? "-" : entry.reason();
        String owner;
        if (entry.player().equals(QuarantineStore.SYSTEM_PLAYER)) {
            owner = "系统";
        } else {
            ServerPlayer online = server.getPlayerList().getPlayer(entry.player());
            owner = online != null
                    ? online.getName().getString()
                    : entry.player().toString().substring(0, 8);
        }

        MutableComponent line = Component.literal("")
                .append(button("[返还]", "dm quarantine return " + entry.id(), ChatFormatting.GREEN))
                .append(Component.literal(" "))
                .append(button("[领取]", "dm quarantine claim " + entry.id(), ChatFormatting.YELLOW))
                .append(Component.literal(" "))
                .append(button("[销毁]", "dm quarantine destroy " + entry.id(), ChatFormatting.RED))
                .append(Component.literal(
                        " " + item + " x" + total
                                + " | " + owner
                                + " | " + entry.sourceDimension()
                                + " | " + reason
                ));
        line.withStyle(style -> style.withHoverEvent(new HoverEvent.ShowText(
                Component.literal(
                        "ID: " + entry.id()
                                + "\n时间: " + QUARANTINE_TIME.format(Instant.ofEpochMilli(entry.createdAt()))
                )
        )));
        return line;
    }

    private static MutableComponent button(String text, String command, ChatFormatting color) {
        return Component.literal(text).withStyle(style -> style
                .withColor(color)
                .withClickEvent(new ClickEvent.RunCommand(command)));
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

    private static int transferQuarantine(
            CommandContext<CommandSourceStack> context,
            ContentPolicyService policy
    ) throws CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        ServerPlayer actor = source.getPlayerOrException();
        ServerPlayer target = EntityArgument.getPlayer(context, "player");
        String id = StringArgumentType.getString(context, "id");
        QuarantineActions.Result result = QuarantineActions.transfer(actor, id, target, policy);
        if (!result.success()) {
            source.sendFailure(Component.literal(result.message()));
            return 0;
        }
        source.sendSuccess(() -> Component.literal(result.message()), false);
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
        String message = (adminClaim ? "管理员已领取 " : "已返还 ")
                + moved + " 件物品给 " + target.getName().getString();
        source.sendSuccess(() -> Component.literal(message), false);
        UUID actorId = source.getEntity() instanceof ServerPlayer player
                ? player.getUUID()
                : new UUID(0, 0);
        QuarantineAuditLog.log(
                server,
                source.getTextName(),
                actorId,
                claim ? (adminClaim ? "admin_claim" : "claim") : "return",
                entry,
                target.getName().getString(),
                moved,
                message
        );
        return Command.SINGLE_SUCCESS;
    }

    private static boolean hasAdmin(CommandSourceStack source) {
        return source.permissions().hasPermission(new Permission.HasCommandLevel(PermissionLevel.byId(4)));
    }

    private static int destroyQuarantine(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        String id = StringArgumentType.getString(context, "id");
        MinecraftServer server = source.getServer();
        QuarantineStore store = QuarantineStore.get(server);
        QuarantineStore.Entry entry = store.find(id);
        if (entry == null || store.remove(id) == null) {
            source.sendFailure(Component.literal("找不到暂存条目 " + id));
            return 0;
        }
        String message = "已销毁暂存条目 " + id;
        source.sendSuccess(() -> Component.literal(message), false);
        UUID actorId = source.getEntity() instanceof ServerPlayer player
                ? player.getUUID()
                : new UUID(0, 0);
        QuarantineAuditLog.log(
                server,
                source.getTextName(),
                actorId,
                "destroy",
                entry,
                "",
                0,
                message
        );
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
