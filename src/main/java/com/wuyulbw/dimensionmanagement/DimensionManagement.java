package com.wuyulbw.dimensionmanagement;

import com.mojang.logging.LogUtils;
import com.wuyulbw.dimensionmanagement.command.DmCommand;
import com.wuyulbw.dimensionmanagement.config.ConfigService;
import com.wuyulbw.dimensionmanagement.datapack.DatapackGenerator;
import com.wuyulbw.dimensionmanagement.datapack.DatapackService;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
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

    public DimensionManagement(IEventBus modEventBus, ModContainer modContainer) {
        this.configService = new ConfigService();
        this.datapackService = new DatapackService(configService);
        NeoForge.EVENT_BUS.addListener(this::onServerStarting);
        NeoForge.EVENT_BUS.addListener(this::onRegisterCommands);
    }

    private void onServerStarting(ServerStartingEvent event) {
        configService.reload();
        LOGGER.info("维度配置目录 {} 已加载 {} 个维度", configService.configDir(), configService.result().dimensions().size());

        DatapackGenerator.GenerationResult generated = datapackService.generate(event.getServer());
        LOGGER.info("数据包生成完成，写入 {} 个维度到 {}，重启后生效", generated.generated(), generated.packDir());
        generated.errors().forEach(error -> LOGGER.warn("数据包生成错误: {}", error));
    }

    private void onRegisterCommands(RegisterCommandsEvent event) {
        DmCommand.register(event.getDispatcher(), configService, datapackService);
    }
}
