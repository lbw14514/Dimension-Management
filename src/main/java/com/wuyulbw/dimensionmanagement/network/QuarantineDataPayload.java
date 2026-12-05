package com.wuyulbw.dimensionmanagement.network;

import com.wuyulbw.dimensionmanagement.DimensionManagement;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record QuarantineDataPayload(
        List<Entry> entries,
        String message,
        int total,
        int page,
        int pages
) implements CustomPacketPayload {
    public static final Type<QuarantineDataPayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath(DimensionManagement.MOD_ID, "quarantine_data")
    );
    public static final int PAGE_SIZE = 8;
    public static final int MAX_ENTRIES = PAGE_SIZE;

    public static final StreamCodec<RegistryFriendlyByteBuf, QuarantineDataPayload> STREAM_CODEC =
            StreamCodec.composite(
                    Entry.STREAM_CODEC.apply(ByteBufCodecs.list(MAX_ENTRIES)),
                    QuarantineDataPayload::entries,
                    ByteBufCodecs.STRING_UTF8,
                    QuarantineDataPayload::message,
                    ByteBufCodecs.VAR_INT,
                    QuarantineDataPayload::total,
                    ByteBufCodecs.VAR_INT,
                    QuarantineDataPayload::page,
                    ByteBufCodecs.VAR_INT,
                    QuarantineDataPayload::pages,
                    QuarantineDataPayload::new
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public record Entry(
            String id,
            String owner,
            String dimension,
            String reason,
            long createdAt,
            String item,
            int count
    ) {
        public static final StreamCodec<RegistryFriendlyByteBuf, Entry> STREAM_CODEC =
                StreamCodec.composite(
                        ByteBufCodecs.STRING_UTF8,
                        Entry::id,
                        ByteBufCodecs.STRING_UTF8,
                        Entry::owner,
                        ByteBufCodecs.STRING_UTF8,
                        Entry::dimension,
                        ByteBufCodecs.STRING_UTF8,
                        Entry::reason,
                        ByteBufCodecs.VAR_LONG,
                        Entry::createdAt,
                        ByteBufCodecs.STRING_UTF8,
                        Entry::item,
                        ByteBufCodecs.VAR_INT,
                        Entry::count,
                        Entry::new
                );
    }
}
