package com.wuyulbw.dimensionmanagement.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;

class ServerEnvironmentTest {
    @Test
    void addsMissingNamespacesFromRegistryIds() {
        List<ServerEnvironment.ModEntry> mods = new ArrayList<>();
        mods.add(new ServerEnvironment.ModEntry("existing", "Existing", "1.0"));
        Set<String> seen = new HashSet<>(Set.of("existing", "minecraft"));

        ServerEnvironment.addMissingNamespaces(mods, seen, List.of(
                Identifier.parse("existing:item"),
                Identifier.parse("minecraft:stone"),
                Identifier.parse("newmod:block"),
                Identifier.parse("newmod:other")
        ));

        assertEquals(2, mods.size());
        assertEquals("newmod", mods.get(1).id());
        assertEquals("newmod", mods.get(1).name());
        assertTrue(mods.get(1).version().isEmpty());
    }
}
