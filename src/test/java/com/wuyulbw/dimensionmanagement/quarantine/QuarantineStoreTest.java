package com.wuyulbw.dimensionmanagement.quarantine;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.google.gson.JsonElement;
import com.mojang.serialization.JsonOps;
import java.util.List;
import java.util.UUID;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;

class QuarantineStoreTest {
    @Test
    void entryCodecRoundTrips() {
        QuarantineStore.Entry entry = new QuarantineStore.Entry(
                "entry",
                UUID.randomUUID(),
                Identifier.parse("testmod:sky"),
                123L,
                "inventory",
                List.of()
        );

        JsonElement json = QuarantineStore.Entry.CODEC.encodeStart(JsonOps.INSTANCE, entry).getOrThrow();
        QuarantineStore.Entry decoded = QuarantineStore.Entry.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();

        assertEquals(entry, decoded);
    }
}
