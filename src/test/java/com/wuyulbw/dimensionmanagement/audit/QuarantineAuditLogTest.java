package com.wuyulbw.dimensionmanagement.audit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class QuarantineAuditLogTest {
    @TempDir
    Path tempDir;

    @Test
    void readsRecentActionsInOrder() {
        Path file = this.tempDir.resolve("quarantine.log");
        QuarantineAuditLog.append(file, line("return", "Steve", "Alex", "entry-a"));
        QuarantineAuditLog.append(file, line("destroy", "Alex", "", "entry-b"));

        List<String> lines = QuarantineAuditLog.readRecent(file, 10);

        assertEquals(2, lines.size());
        assertTrue(lines.get(0).contains("return"));
        assertTrue(lines.get(0).contains("Steve"));
        assertTrue(lines.get(0).contains("entry-a"));
        assertTrue(lines.get(1).contains("destroy"));
        assertTrue(lines.get(1).contains("entry-b"));
    }

    @Test
    void skipsCorruptLinesAndHonoursLimit() throws Exception {
        Path file = this.tempDir.resolve("quarantine.log");
        QuarantineAuditLog.append(file, line("return", "Steve", "Alex", "entry-a"));
        Files.writeString(
                file,
                "not json\n",
                StandardCharsets.UTF_8,
                StandardOpenOption.CREATE,
                StandardOpenOption.APPEND
        );
        QuarantineAuditLog.append(file, line("claim", "Alex", "Alex", "entry-b"));

        List<String> lines = QuarantineAuditLog.readRecent(file, 1);

        assertEquals(1, lines.size());
        assertTrue(lines.get(0).contains("claim"));
    }

    private static JsonObject line(String action, String actor, String target, String entry) {
        JsonObject line = new JsonObject();
        line.addProperty("time", "2026-12-05T12:00:00Z");
        line.addProperty("action", action);
        line.addProperty("actor_name", actor);
        line.addProperty("target", target);
        line.addProperty("entry", entry);
        line.addProperty("message", "ok");
        return line;
    }
}
