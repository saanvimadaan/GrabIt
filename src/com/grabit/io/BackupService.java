package com.grabit.io;

import com.grabit.db.Database;

import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * FILE HANDLING with BYTE streams. A database file is binary, so it has to be copied as bytes
 * (FileInputStream / FileOutputStream), never as characters.
 *
 * The flow: ask the database for a consistent snapshot, then copy it into backups/ with a time-stamped
 * name using a reusable 8 KB buffer (read(byte[]) returns how many bytes it filled; -1 means end of file).
 */
public class BackupService {

    public record BackupInfo(String name, long bytes) { }

    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    private final Path directory;

    public BackupService(Path directory) throws IOException {
        this.directory = directory;
        Files.createDirectories(directory);
    }

    public BackupInfo backup(Database db) throws IOException {
        Path snapshot = Files.createTempFile(directory, "snapshot-", ".tmp");
        try {
            Files.deleteIfExists(snapshot);                  // the database creates the file itself
            db.backupTo(snapshot);
            Path target = directory.resolve("grabit-" + LocalDateTime.now().format(STAMP) + ".db");
            long bytes = copy(snapshot, target);
            return new BackupInfo(target.getFileName().toString(), bytes);
        } finally {
            Files.deleteIfExists(snapshot);                  // finally: clean up on success AND on failure
        }
    }

    /** Byte-by-byte (well, 8 KB-by-8 KB) copy. Returns the number of bytes copied. */
    public static long copy(Path from, Path to) throws IOException {
        long total = 0;
        byte[] buffer = new byte[8192];
        try (InputStream in = new FileInputStream(from.toFile());
             OutputStream out = new FileOutputStream(to.toFile())) {
            int n;
            while ((n = in.read(buffer)) != -1) {
                out.write(buffer, 0, n);
                total += n;
            }
        }
        return total;
    }

    /** Streams a file to any OutputStream (used to send a download over HTTP). */
    public static long stream(Path file, OutputStream to) throws IOException {
        long total = 0;
        byte[] buffer = new byte[8192];
        try (InputStream in = new FileInputStream(file.toFile())) {
            int n;
            while ((n = in.read(buffer)) != -1) {
                to.write(buffer, 0, n);
                total += n;
            }
        }
        return total;
    }

    /** Newest first. */
    public List<BackupInfo> list() throws IOException {
        try (Stream<Path> files = Files.list(directory)) {
            return files.filter(p -> p.getFileName().toString().startsWith("grabit-"))
                    .sorted(Comparator.comparing((Path p) -> p.getFileName().toString()).reversed())
                    .limit(20)
                    .map(p -> new BackupInfo(p.getFileName().toString(), p.toFile().length()))
                    .toList();
        }
    }
}
