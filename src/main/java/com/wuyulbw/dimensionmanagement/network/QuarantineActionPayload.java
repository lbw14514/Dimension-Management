package com.wuyulbw.dimensionmanagement.network;

import com.wuyulbw.dimensionmanagement.DimensionManagement;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record QuarantineActionPayload(String entryId, int action, int page) implements CustomPacketPayload {
    public static final Type<QuarantineActionPayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath(DimensionManagement.MOD_ID, "quarantine_action")
    );
    public static final StreamCodec<RegistryFriendlyByteBuf, QuarantineActionPayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.STRING_UTF8,
                    QuarantineActionPayload::entryId,
                    ByteBufCodecs.VAR_INT,
                    QuarantineActionPayload::action,
                    ByteBufCodecs.VAR_INT,
                    QuarantineActionPayload::page,
                    QuarantineActionPayload::new
            );

    public static final int ACTION_RETURN = 0;
    public static final int ACTION_CLAIM = 1;
    public static final int ACTION_DESTROY = 2;
    public static final int ACTION_REFRESH = 3;

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
