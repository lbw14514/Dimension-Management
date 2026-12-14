package com.wuyulbw.dimensionmanagement;

import com.mojang.logging.LogUtils;
import com.wuyulbw.dimensionmanagement.audit.ActiveCleanupService;
import com.wuyulbw.dimensionmanagement.audit.ContentAuditService;
import com.wuyulbw.dimensionmanagement.command.DmCommand;
import com.wuyulbw.dimensionmanagement.compat.FtbQuestsCompat;
import com.wuyulbw.dimensionmanagement.compat.WaystonesCompat;
import com.wuyulbw.dimensionmanagement.compat.death.GraveSoulboundCompat;
import com.wuyulbw.dimensionmanagement.compat.mekanism.MekanismCompat;
import com.wuyulbw.dimensionmanagement.compat.travel.DimensionTravelGuard;
import com.wuyulbw.dimensionmanagement.config.ConfigService;
import com.wuyulbw.dimensionmanagement.content.ContentInterceptor;
import com.wuyulbw.dimensionmanagement.content.ContentPolicyService;
import com.wuyulbw.dimensionmanagement.content.InventorySanitizer;
import com.wuyulbw.dimensionmanagement.datapack.DatapackGenerator;
import com.wuyulbw.dimensionmanagement.datapack.DatapackService;
import com.wuyulbw.dimensionmanagement.network.QuarantineNetwork;
import com.wuyulbw.dimensionmanagement.player.CuriosCompat;
import com.wuyulbw.dimensionmanagement.player.EnderChestService;
import com.wuyulbw.dimensionmanagement.player.InventoryIsolationService;
import com.wuyulbw.dimensionmanagement.player.InventoryStateStore;
import com.wuyulbw.dimensionmanagement.player.PlayerStateCrashService;
import com.wuyulbw.dimensionmanagement.player.PlayerStateService;
import com.wuyulbw.dimensionmanagement.player.PlayerVitalsService;import com.wuyulbw.dimensionmanagement.player.PlayerVitalsStore;
import com.wuyulbw.dimensionmanagement.rules.DimensionModeService;
import com.wuyulbw.dimensionmanagement.rules.DimensionRulesService;
import com.wuyulbw.dimensionmanagement.rules.SpawnPolicyService;
import com.wuyulbw.dimensionmanagement.rules.TimeWeatherService;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import org.slf4j.Logger;

@Mod(DimensionManagement.MOD_ID)
public final class DimensionManagement {
    public static final String MOD_ID = "dimensionmanagement";
    public static final Logger LOGGER = LogUtils.getLogger();

    private final ConfigService configService;
    private final DatapackService datapackService;
    private final ContentPolicyService contentPolicyService;
    private final ContentInterceptor contentInterceptor;
    private final InventorySanitizer inventorySanitizer;
    private final ContentAuditService contentAuditService;
    private final ActiveCleanupService activeCleanupService;
    private final PlayerStateCrashService playerStateCrashService;
    private final EnderChestService enderChestService;
    private final InventoryIsolationService inventoryIsolationService;
    private final PlayerVitalsService playerVitalsService;
    private final PlayerStateService playerStateService;
    private final DimensionModeService dimensionModeService;
    private final SpawnPolicyService spawnPolicyService;
    private final TimeWeatherService timeWeatherService;

    public DimensionManagement(IEventBus modEventBus, ModContainer modContainer) {
        InventoryStateStore.register(modEventBus);
        PlayerVitalsStore.register(modEventBus);
        this.configService = new ConfigService();
        this.datapackService = new DatapackService(configService);
        this.contentPolicyService = new ContentPolicyService(configService);
        this.contentInterceptor = new ContentInterceptor(contentPolicyService);
        this.contentInterceptor.register();
        // 玩家状态隔离先注册，内容清洗后注册，避免切维度时拿来源背包套目标维度的策略
        this.playerStateCrashService = new PlayerStateCrashService();
        this.playerStateCrashService.register();
        this.inventoryIsolationService = new InventoryIsolationService();
        this.inventoryIsolationService.register();
        this.playerVitalsService = new PlayerVitalsService();
        this.playerVitalsService.register();
        this.playerStateService = new PlayerStateService(configService);
        this.playerStateService.register();
        this.enderChestService = new EnderChestService(contentPolicyService);
        this.enderChestService.register();
        this.inventorySanitizer = new InventorySanitizer(contentPolicyService);
        this.inventorySanitizer.register();
        this.contentAuditService = new ContentAuditService(contentPolicyService);
        this.contentAuditService.register();
        this.activeCleanupService = new ActiveCleanupService(configService, contentPolicyService);
        this.activeCleanupService.register();
        this.dimensionModeService = new DimensionModeService(configService);
        this.dimensionModeService.register();
        this.spawnPolicyService = new SpawnPolicyService(configService);
        this.spawnPolicyService.register();
        this.timeWeatherService = new TimeWeatherService(configService);
        this.timeWeatherService.register();
        new DimensionTravelGuard().register();
        new GraveSoulboundCompat(inventorySanitizer).register();

        if (ModList.get().isLoaded("curios")) {
            CuriosCompat.register(contentPolicyService);
        }
        if (ModList.get().isLoaded("ftbquests")) {
            FtbQuestsCompat.register(contentPolicyService);
        }
        if (ModList.get().isLoaded("waystones")) {
            WaystonesCompat.register(configService);
        }
        if (ModList.get().isLoaded("mekanism")) {
            new MekanismCompat().register();
        }

        modEventBus.addListener(QuarantineNetwork::register);
        NeoForge.EVENT_BUS.addListener(this::onServerStarting);
        NeoForge.EVENT_BUS.addListener(this::onRegisterCommands);
    }

    private void onServerStarting(ServerStartingEvent event) {
        configService.reload(event.getServer());
        LOGGER.info("运行时维度配置 {} 已加载 {} 个维度", configService.configDir(), configService.result().dimensions().size());

        if (!configService.isSafeMode()) {
            var invalidIds = configService.validateKnownContentIds(event.getServer());
            if (!invalidIds.isEmpty()) {
                invalidIds.forEach(LOGGER::error);
                configService.enterSafeMode("注册表 ID 校验失败");
            }
        }

        if (configService.isSafeMode()) {
            LOGGER.error("配置处于安全模式，跳过数据包生成，避免空配置覆盖已有维度");
            return;
        }

        DimensionRulesService.reload(event.getServer(), configService.result());

        // 坑：ServerStartingEvent 在数据包加载后，新维度要重启才生效。
        DatapackGenerator.GenerationResult generated = datapackService.generate(event.getServer());
        LOGGER.info("数据包生成完成，写入 {} 个维度到 {}，重启后生效", generated.generated(), generated.packDir());
        generated.errors().forEach(error -> LOGGER.warn("数据包生成错误: {}", error));
    }

    private void onRegisterCommands(RegisterCommandsEvent event) {
        DmCommand.register(
                event.getDispatcher(),
                configService,
                datapackService,
                contentPolicyService
        );
    }
}
