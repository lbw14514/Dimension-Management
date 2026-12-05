package com.wuyulbw.dimensionmanagement.client;

import com.wuyulbw.dimensionmanagement.DimensionManagement;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.RegisterPresetEditorsEvent;

@Mod(value = DimensionManagement.MOD_ID, dist = Dist.CLIENT)
public final class DimensionManagementClient {
    public DimensionManagementClient(IEventBus modEventBus, ModContainer modContainer) {
        modEventBus.addListener(DimensionManagementClient::registerPresetEditors);
    }

    private static void registerPresetEditors(RegisterPresetEditorsEvent event) {
        DimensionPresetEditor editor = new DimensionPresetEditor();
        event.register(WorldPresets.NORMAL, editor);
        event.register(WorldPresets.LARGE_BIOMES, editor);
        event.register(WorldPresets.AMPLIFIED, editor);
    }
}
