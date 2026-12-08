package net.runelite.client.plugins.microbot.queue;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;

/** One journal file per profile under {@code dir}, replaced atomically so a crash never leaves half a file. */
@Slf4j
public final class QueueJournal {
    private static final Gson GSON = new Gson();
    private final Path dir;

    public QueueJournal(Path dir) {
        this.dir = dir;
    }

    /** Letters, digits and "-" stay; anything else becomes _XX (hex), so two profiles never share a file. */
    static String fileName(String profile) {
        StringBuilder out = new StringBuilder();
        for (char c : (profile == null ? "" : profile).toCharArray()) {
            if (c < 128 && (Character.isLetterOrDigit(c) || c == '-')) {
                out.append(c);
            } else {
                out.append('_').append(String.format("%02X", (int) c));
            }
        }
        return (out.length() == 0 ? "_" : out.toString()) + ".json";
    }

    private Path file(String profile) {
        return dir.resolve(fileName(profile));
    }

    /** The journal for this profile, or empty when missing, unreadable, from another profile or another version. */
    public Optional<JournalState> read(String profile) {
        return parse(profile).filter(s -> s.version == JournalState.VERSION && profile != null && profile.equals(s.profile));
    }

    /** Break handlers recorded by any readable journal of this profile, whatever its version: they must never stay off. */
    public Map<String, Boolean> readBreakHandlers(String profile) {
        return parse(profile)
            .filter(s -> profile != null && profile.equals(s.profile) && s.breakHandlersBefore != null)
            .map(s -> s.breakHandlersBefore)
            .orElse(Map.of());
    }

    private Optional<JournalState> parse(String profile) {
        Path file = file(profile);
        if (!Files.isRegularFile(file)) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), JournalState.class));
        } catch (IOException | JsonParseException e) {
            log.warn("Ignoring unreadable queue journal {}: {}", file, e.getMessage());
            return Optional.empty();
        }
    }

    public void write(JournalState state) {
        try {
            Files.createDirectories(dir);
            Path target = file(state.profile);
            Path tmp = Files.createTempFile(dir, target.getFileName().toString(), ".tmp");
            try {
                Files.writeString(tmp, GSON.toJson(state), StandardCharsets.UTF_8);
                Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(tmp);
            }
        } catch (IOException e) {
            // the queue keeps running; only crash recovery loses this step's progress
            log.warn("Could not save the queue journal: {}", e.getMessage());
        }
    }

    public void clear(String profile) {
        try {
            Files.deleteIfExists(file(profile));
        } catch (IOException e) {
            log.warn("Could not remove the queue journal: {}", e.getMessage());
        }
    }
}
