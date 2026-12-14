package com.grabit.io;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * FILE HANDLING: an append-only text log (logs/grabit.log). FileWriter(file, true) means "append".
 * tail(n) reads the file and keeps only the last n lines using a Deque as a sliding window.
 */
public class EventLog {

    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final Path file;

    public EventLog(Path file) throws IOException {
        this.file = file;
        Path parent = file.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
    }

    public synchronized void append(String message) {
        try (BufferedWriter out = new BufferedWriter(new FileWriter(file.toFile(), StandardCharsets.UTF_8, true))) {
            out.write(LocalDateTime.now().format(STAMP) + "  " + message);
            out.newLine();
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot write the log " + file, e);
        }
    }

    public synchronized List<String> tail(int n) {
        if (!Files.exists(file)) {
            return List.of();
        }
        Deque<String> window = new ArrayDeque<>();
        try (BufferedReader in = new BufferedReader(new FileReader(file.toFile(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = in.readLine()) != null) {
                window.addLast(line);
                if (window.size() > n) {
                    window.removeFirst();
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read the log " + file, e);
        }
        return new ArrayList<>(window);
    }
}
