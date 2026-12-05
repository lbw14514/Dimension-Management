package com.wuyulbw.dimensionmanagement.compat;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wuyulbw.dimensionmanagement.compat.network.NetworkPolicy;
import com.wuyulbw.dimensionmanagement.config.ConfigService;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class NetworkPolicyTest {
    @TempDir
    Path tempDir;

    @Test
    void networkMasterSwitchBlocksAllKinds() throws Exception {
        Identifier dimension = writeDimension("""
                "isolation": { "network": false }
                """);

        assertFalse(NetworkPolicy.allowsNetwork(dimension, "items"));
        assertFalse(NetworkPolicy.allowsNetwork(dimension, "energy"));
        assertFalse(NetworkPolicy.allowsNetwork(dimension, "fluid"));
    }

    @Test
    void kindSwitchOnlyBlocksThatKind() throws Exception {
        Identifier dimension = writeDimension("""
                "isolation": { "network_energy": false }
                """);

        assertTrue(NetworkPolicy.allowsNetwork(dimension, "items"));
        assertFalse(NetworkPolicy.allowsNetwork(dimension, "energy"));
        assertTrue(NetworkPolicy.allowsNetwork(dimension, "fluid"));
    }

    @Test
    void unconfiguredDimensionAllowsNetwork() {
        assertTrue(NetworkPolicy.allowsNetwork(Identifier.parse("testmod:missing"), "items"));
    }

    private Identifier writeDimension(String isolation) throws Exception {
        Path dimensions = tempDir.resolve("dimensions/testmod");
        Files.createDirectories(dimensions);
        Files.writeString(dimensions.resolve("net.json"), """
                {
                  "id": "testmod:net",
                  %s
                }
                """.formatted(isolation), StandardCharsets.UTF_8);
        new ConfigService(tempDir);
        return Identifier.parse("testmod:net");
    }
}
