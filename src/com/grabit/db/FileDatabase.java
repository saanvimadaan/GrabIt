package com.grabit.db;

import com.grabit.exception.DatabaseException;
import com.grabit.io.CsvService;
import com.grabit.model.Feedback;
import com.grabit.model.MenuItem;
import com.grabit.model.Order;
import com.grabit.model.OrderLine;
import com.grabit.model.OrderStatus;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Plain-text database that needs no installation and no driver (start GrabIt with --storage file).
 *
 *   data/orders.db      one order per line:  token|student|STATUS|placed|started|ready|collected|lines|payMethod|payStatus|payRef|promo|discount
 *   data/menu_stock.db  first line "date=YYYY-MM-DD", then "itemId|portionsLeft"
 *   data/menu.csv       the menu, one dish per row (same format as the admin CSV export)
 *   data/feedback.db    token|rating|createdAt|comment
 *
 * Every save writes a temp file and then renames it, so a crash can never leave half a file.
 */
public class FileDatabase implements Database {

    private final Path ordersFile;
    private final Path stockFile;
    private final Path menuFile;
    private final Path feedbackFile;

    public FileDatabase(Path directory) throws IOException {
        Files.createDirectories(directory);
        this.ordersFile = directory.resolve("orders.db");
        this.stockFile = directory.resolve("menu_stock.db");
        this.menuFile = directory.resolve("menu.csv");
        this.feedbackFile = directory.resolve("feedback.db");
    }

    @Override
    public String describe() {
        return "Text files  (" + ordersFile.getParent() + ")";
    }

    // ------------------------------------------------------------------ menu

    @Override
    public synchronized List<MenuItem> loadMenu() {
        if (!Files.exists(menuFile)) {
            return new ArrayList<>();
        }
        try {
            return new ArrayList<>(CsvService.readMenu(new StringReader(Files.readString(menuFile, StandardCharsets.UTF_8))).accepted());
        } catch (IOException e) {
            throw new DatabaseException("Cannot read " + menuFile, e);
        }
    }

    @Override
    public synchronized void saveMenuItem(MenuItem item) {
        List<MenuItem> all = loadMenu();
        all.removeIf(existing -> existing.getId().equals(item.getId()));
        all.add(item);
        all.sort(java.util.Comparator.comparing(MenuItem::getId));
        writeMenu(all);
    }

    @Override
    public synchronized boolean deleteMenuItem(String id) {
        List<MenuItem> all = loadMenu();
        boolean removed = all.removeIf(existing -> existing.getId().equals(id));
        if (removed) {
            writeMenu(all);
        }
        return removed;
    }

    private void writeMenu(List<MenuItem> items) {
        try {
            StringWriter text = new StringWriter();
            CsvService.writeMenu(text, items);
            writeAtomically(menuFile, List.of(text.toString().stripTrailing()));
        } catch (IOException e) {
            throw new DatabaseException("Cannot write " + menuFile, e);
        }
    }

    // ------------------------------------------------------------------ feedback

    @Override
    public synchronized void saveFeedback(Feedback f) {
        List<Feedback> all = loadFeedback();
        all.removeIf(old -> old.token().equals(f.token()));
        all.add(f);
        List<String> out = new ArrayList<>();
        for (Feedback x : all) {
            out.add(x.token() + "|" + x.rating() + "|" + x.createdAt() + "|"
                    + x.comment().replace('|', '/').replace('\n', ' '));
        }
        writeAtomically(feedbackFile, out);
    }

    @Override
    public synchronized List<Feedback> loadFeedback() {
        List<Feedback> result = new ArrayList<>();
        if (!Files.exists(feedbackFile)) {
            return result;
        }
        for (String line : readLines(feedbackFile)) {
            String[] p = line.split("\\|", 4);
            try {
                result.add(new Feedback(p[0], Integer.parseInt(p[1]), p.length > 3 ? p[3] : "", Long.parseLong(p[2])));
            } catch (RuntimeException e) {
                System.err.println("Skipping damaged feedback record: " + e);
            }
        }
        return result;
    }

    // ------------------------------------------------------------------ orders

    @Override
    public synchronized void saveOrders(Collection<Order> orders) {
        List<String> out = new ArrayList<>();
        out.add("# GrabIt orders: token|student|status|placed|started|ready|collected|items|payMethod|payStatus|payRef|promo|discount");
        for (Order o : orders) {
            out.add(encode(o));
        }
        writeAtomically(ordersFile, out);
    }

    /** Replaces the line of this token (or appends a new one). The whole file is rewritten atomically. */
    @Override
    public synchronized void saveOrder(Order order) {
        List<String> out = new ArrayList<>();
        boolean replaced = false;
        if (Files.exists(ordersFile)) {
            for (String line : readLines(ordersFile)) {
                if (line.startsWith(order.getToken() + "|")) {
                    out.add(encode(order));
                    replaced = true;
                } else if (!line.isBlank()) {
                    out.add(line);
                }
            }
        }
        if (out.isEmpty() || !out.get(0).startsWith("#")) {
            out.add(0, "# GrabIt orders: token|student|status|placed|started|ready|collected|items|payMethod|payStatus|payRef|promo|discount");
        }
        if (!replaced) {
            out.add(encode(order));
        }
        writeAtomically(ordersFile, out);
    }

    @Override
    public synchronized List<Order> loadOrders() {
        List<Order> result = new ArrayList<>();
        if (!Files.exists(ordersFile)) {
            return result;
        }
        for (String line : readLines(ordersFile)) {
            if (line.isBlank() || line.startsWith("#")) {
                continue;
            }
            try {
                result.add(decode(line));
            } catch (RuntimeException e) {          // NumberFormatException, ArrayIndexOutOfBounds, ...
                System.err.println("Skipping damaged order record: " + e);
            }
        }
        return result;
    }

    private static String encode(Order o) {
        StringBuilder sb = new StringBuilder();
        sb.append(o.getToken()).append('|')
          .append(o.getStudentName()).append('|')
          .append(o.getStatus().name()).append('|')
          .append(o.getPlacedAt()).append('|')
          .append(o.getStartedAt()).append('|')
          .append(o.getReadyAt()).append('|')
          .append(o.getCollectedAt()).append('|');
        List<OrderLine> lines = o.getLines();
        for (int i = 0; i < lines.size(); i++) {
            OrderLine l = lines.get(i);
            if (i > 0) sb.append(';');
            sb.append(l.getItemId()).append('~').append(l.getName()).append('~')
              .append(l.getCategory()).append('~').append(l.getUnitPrice()).append('~')
              .append(l.getQty()).append('~').append(l.getPrepMinutes());
        }
        sb.append('|').append(o.getPaymentMethod())
          .append('|').append(o.getPaymentStatus())
          .append('|').append(o.getPaymentRef())
          .append('|').append(o.getPromoCode())
          .append('|').append(o.getDiscount());
        return sb.toString();
    }

    private static Order decode(String line) {
        String[] f = line.split("\\|", -1);
        List<OrderLine> lines = new ArrayList<>();
        for (String part : f[7].split(";")) {
            String[] p = part.split("~");
            lines.add(new OrderLine(p[0], p[1], p[2], Double.parseDouble(p[3]),
                    Integer.parseInt(p[4]), Integer.parseInt(p[5])));
        }
        OrderStatus status = OrderStatus.valueOf(f[2]);
        long placed = Long.parseLong(f[3]);
        long started = Long.parseLong(f[4]);
        long ready = Long.parseLong(f[5]);
        long collected = Long.parseLong(f[6]);
        if (f.length >= 13) {                       // newer records carry the payment receipt
            return new Order(f[0], f[1], lines, status, placed, started, ready, collected,
                    f[8], f[9], f[10], f[11], Double.parseDouble(f[12]));
        }
        return new Order(f[0], f[1], lines, status, placed, started, ready, collected);   // old record
    }

    // ------------------------------------------------------------------ stock

    @Override
    public synchronized void saveStock(LocalDate day, Map<String, Integer> stock) {
        List<String> out = new ArrayList<>();
        out.add("date=" + day);
        for (Map.Entry<String, Integer> e : stock.entrySet()) {
            out.add(e.getKey() + "|" + e.getValue());
        }
        writeAtomically(stockFile, out);
    }

    @Override
    public synchronized Map<String, Integer> loadStock(LocalDate day) {
        Map<String, Integer> stock = new LinkedHashMap<>();
        if (!Files.exists(stockFile)) {
            return stock;
        }
        List<String> lines = readLines(stockFile);
        if (lines.isEmpty() || !lines.get(0).equals("date=" + day)) {
            return stock;                           // saved on an older day: start the day fresh
        }
        for (int i = 1; i < lines.size(); i++) {
            String[] p = lines.get(i).split("\\|");
            if (p.length == 2) {
                try {
                    stock.put(p[0], Integer.valueOf(p[1]));
                } catch (NumberFormatException ignored) {
                    // damaged line: ignore it
                }
            }
        }
        return stock;
    }

    // ------------------------------------------------------------------ file helpers

    private static List<String> readLines(Path file) {
        try {
            return Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + file, e);
        }
    }

    private static void writeAtomically(Path target, List<String> lines) {
        Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
        try {
            Files.write(tmp, lines, StandardCharsets.UTF_8);
            try {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot write " + target, e);
        }
    }
}
