package com.wuyulbw.dimensionmanagement.client;

import com.wuyulbw.dimensionmanagement.network.QuarantineDataPayload;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public final class ClientPayloadHandler {
    private ClientPayloadHandler() {
    }

    public static void handle(QuarantineDataPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> Minecraft.getInstance().setScreen(new QuarantineScreen(payload)));
    }
}
