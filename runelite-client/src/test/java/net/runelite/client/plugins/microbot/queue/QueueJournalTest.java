package net.runelite.client.plugins.microbot.queue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class QueueJournalTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();
    private Path dir;
    private QueueJournal journal;

    @Before public void setUp() {
        dir = folder.getRoot().toPath().resolve("microbot-queue");
        journal = new QueueJournal(dir);
    }

    private JournalState state(String profile) {
        JournalState s = new JournalState();
        s.runId = "run-1";
        s.profile = profile;
        s.recipe = RecipeValidatorTest.recipe(RecipeValidatorTest.login());
        s.stepIndex = 1;
        s.phase = "RUNNING";
        s.activeMsSoFar = 3_600_000L;
        s.baselines.put("xp:SMITHING", 1_000_000L);
        s.breakHandlersBefore.put("BreakHandlerV2Plugin", true);
        s.state = "RUNNING";
        return s;
    }

    @Test public void roundTrip() {
        journal.write(state("Testacct#"));
        JournalState back = journal.read("Testacct#").orElseThrow();
        assertEquals("run-1", back.runId);
        assertEquals(1, back.stepIndex);
        assertEquals(3_600_000L, back.activeMsSoFar);
        assertEquals(Long.valueOf(1_000_000L), back.baselines.get("xp:SMITHING"));
        assertEquals(Map.of("BreakHandlerV2Plugin", true), back.breakHandlersBefore);
        assertEquals(1, back.recipe.steps.size());
    }

    @Test public void writeIsAtomic() throws IOException {
        journal.write(state("Testacct#"));
        journal.write(state("Testacct#"));
        try (Stream<Path> files = Files.list(dir)) {
            assertTrue(files.noneMatch(p -> p.getFileName().toString().endsWith(".tmp")));
        }
        assertTrue(journal.read("Testacct#").isPresent());
    }

    @Test public void foreignOrCorruptJournalIgnored() throws IOException {
        journal.write(state("Other"));
        Files.move(dir.resolve("Other.json"), dir.resolve("Testacct_23.json"));
        assertFalse("another profile's journal", journal.read("Testacct#").isPresent());

        Files.writeString(dir.resolve("Testacct_23.json"), "{not json", StandardCharsets.UTF_8);
        assertFalse("corrupt", journal.read("Testacct#").isPresent());

        JournalState old = state("Testacct#");
        old.version = 0;
        journal.write(old);
        assertFalse("older version", journal.read("Testacct#").isPresent());
    }

    @Test public void readTolerantVariantForRestoreOnly() throws IOException {
        // an old-version file still yields its break-handler record so a crash never leaves them off
        JournalState old = state("Testacct#");
        old.version = 0;
        journal.write(old);
        assertEquals(Map.of("BreakHandlerV2Plugin", true), journal.readBreakHandlers("Testacct#"));
        Files.writeString(dir.resolve("Testacct_23.json"), "{not json", StandardCharsets.UTF_8);
        assertEquals(Map.of(), journal.readBreakHandlers("Testacct#"));
    }

    @Test public void missingFileIsEmpty() {
        assertFalse(journal.read("Nobody").isPresent());
    }

    @Test public void profileNameSanitised() {
        assertEquals("Testacct_23.json", QueueJournal.fileName("Testacct#"));
        assertNotEquals("no collisions", QueueJournal.fileName("a b"), QueueJournal.fileName("a_b"));
        assertEquals("_.json", QueueJournal.fileName(""));
    }

    @Test public void clearRemovesFile() {
        journal.write(state("Testacct#"));
        journal.clear("Testacct#");
        assertFalse(Files.exists(dir.resolve("Testacct_23.json")));
    }
}
