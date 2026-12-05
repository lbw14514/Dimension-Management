package com.wuyulbw.dimensionmanagement.client;

import com.wuyulbw.dimensionmanagement.DimensionManagement;
import com.wuyulbw.dimensionmanagement.network.QuarantineDataPayload;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;

@Mod(value = DimensionManagement.MOD_ID, dist = Dist.CLIENT)
public final class DimensionManagementClient {
    public DimensionManagementClient(IEventBus modEventBus, ModContainer modContainer) {
        modEventBus.addListener(DimensionManagementClient::registerClientPayloads);
    }

    private static void registerClientPayloads(RegisterClientPayloadHandlersEvent event) {
        event.register(QuarantineDataPayload.TYPE, ClientPayloadHandler::handle);
    }
}
