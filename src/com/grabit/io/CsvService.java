package com.grabit.io;

import com.grabit.exception.ValidationException;
import com.grabit.model.MenuItem;
import com.grabit.model.MenuItemFactory;
import com.grabit.model.Order;
import com.grabit.model.OrderLine;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.FileWriter;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * FILE HANDLING + COLLECTIONS: reads and writes comma-separated files.
 *
 *  - Writing uses the CHARACTER streams FileWriter / BufferedWriter inside try-with-resources, so the file
 *    is closed even when an exception is thrown halfway.
 *  - Reading uses Reader / BufferedReader and VALIDATES every row. A bad row never stops the import:
 *    it is collected into an error list with its line number, good rows are returned.
 *  - Import/export converts between files and collections (List, Map, Collection&lt;MenuItem&gt;).
 *
 * Limitation (documented, on purpose): a cell cannot contain a line break.
 */
public final class CsvService {

    private static final int MAX_ROWS = 1000;
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private CsvService() { }

    /** GENERICS + FUNCTIONAL: result of an import, for any row type T. */
    public record ImportResult<T>(List<T> accepted, List<String> errors) {
        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("imported", accepted.size());
            m.put("rejected", errors.size());
            m.put("errors", errors);
            return m;
        }
    }

    // ------------------------------------------------------------------ one line

    /** Quotes a cell when it contains a comma, quote or line break; doubles inner quotes. */
    public static String formatRow(Collection<?> cells) {
        StringBuilder sb = new StringBuilder();
        boolean first = true;
        for (Object cell : cells) {
            if (!first) {
                sb.append(',');
            }
            first = false;
            sb.append(escape(cell));
        }
        return sb.toString();
    }

    private static String escape(Object cell) {
        String text = cell == null ? "" : String.valueOf(cell);
        // spreadsheet formula injection: a text cell starting with = + - @ would be run as a formula in Excel
        if (!(cell instanceof Number) && !text.isEmpty() && "=+-@".indexOf(text.charAt(0)) >= 0) {
            text = "'" + text;
        }
        if (text.contains(",") || text.contains("\"") || text.contains("\n") || text.contains("\r")) {
            return "\"" + text.replace("\"", "\"\"") + "\"";
        }
        return text;
    }

    /** Splits one CSV line into cells, understanding "quoted, cells" and doubled quotes. */
    public static List<String> parseLine(String line) {
        List<String> cells = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (quoted) {
                if (c == '"' && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    cell.append('"');
                    i++;
                } else if (c == '"') {
                    quoted = false;
                } else {
                    cell.append(c);
                }
            } else if (c == '"') {
                quoted = true;
            } else if (c == ',') {
                cells.add(cell.toString());
                cell.setLength(0);
            } else {
                cell.append(c);
            }
        }
        if (quoted) {
            throw new ValidationException("a quote was opened but never closed");
        }
        cells.add(cell.toString());
        return cells;
    }

    // ------------------------------------------------------------------ whole files: import

    /**
     * Reads a CSV with a header row. Each data row becomes a Map header -> cell and is handed to
     * {@code rowMapper}. If the mapper throws a ValidationException (or the line is malformed) the row is
     * rejected with its line number and reading continues.
     */
    public static <T> ImportResult<T> read(Reader source, Function<Map<String, String>, T> rowMapper) throws IOException {
        List<T> accepted = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        try (BufferedReader in = new BufferedReader(source)) {
            List<String> header = null;
            String line;
            int lineNo = 0;
            while ((line = in.readLine()) != null) {
                lineNo++;
                if (line.isBlank() || line.startsWith("#")) {
                    continue;
                }
                if (lineNo == 1 && line.startsWith("\uFEFF")) {
                    line = line.substring(1);                        // Excel adds an invisible byte-order mark
                }
                try {
                    List<String> cells = parseLine(line);
                    if (header == null) {
                        header = cells.stream().map(h -> h.trim().toLowerCase()).collect(Collectors.toList());
                        continue;
                    }
                    if (accepted.size() + errors.size() >= MAX_ROWS) {
                        errors.add("Line " + lineNo + ": too many rows (limit " + MAX_ROWS + "), the rest was ignored");
                        break;
                    }
                    if (cells.size() != header.size()) {
                        throw new ValidationException("expected " + header.size() + " columns but found " + cells.size());
                    }
                    Map<String, String> row = new LinkedHashMap<>();
                    for (int i = 0; i < header.size(); i++) {
                        row.put(header.get(i), cells.get(i).trim());
                    }
                    accepted.add(rowMapper.apply(row));
                } catch (ValidationException e) {
                    errors.add("Line " + lineNo + ": " + e.getMessage());
                }
            }
            if (header == null) {
                errors.add("The file is empty");
            }
        }
        return new ImportResult<>(accepted, errors);
    }

    public static ImportResult<MenuItem> readMenu(Reader source) throws IOException {
        // HashSet: add() returns false when the element is already there, a one-line "seen before?" test
        Set<String> seenIds = new HashSet<>();
        return read(source, row -> {
            MenuItem item = MenuItemFactory.fromInput(row);
            if (!seenIds.add(item.getId())) {
                throw new ValidationException("id " + item.getId() + " appears twice in this file");
            }
            return item;
        });
    }

    // ------------------------------------------------------------------ whole files: export

    public static void writeMenu(Writer out, Collection<MenuItem> items) throws IOException {
        out.write("id,name,category,price,stock,emoji,description,days,variant\n");
        for (MenuItem i : items) {
            out.write(formatRow(List.of(i.getId(), i.getName(), i.getCategory(), i.getPrice(), i.getDailyStock(),
                    i.getEmoji(), i.getDescription(), MenuItemFactory.daysToText(i.getDays()), i.getVariant())));
            out.write('\n');
        }
    }

    public static void writeOrders(Writer out, Collection<Order> orders, ZoneId zone) throws IOException {
        out.write("token,student,status,placed_at,items,subtotal,discount,total,payment_method,payment_status,promo\n");
        for (Order o : orders) {
            String items = o.getLines().stream()
                    .map((OrderLine l) -> l.getQty() + " x " + l.getName())
                    .collect(Collectors.joining("; "));
            String placed = STAMP.format(Instant.ofEpochMilli(o.getPlacedAt()).atZone(zone));
            out.write(formatRow(List.of(o.getToken(), o.getStudentName(), o.getStatus().name(), placed, items,
                    o.getSubtotal(), o.getDiscount(), o.getTotal(), o.getPaymentMethod(), o.getPaymentStatus(),
                    o.getPromoCode())));
            out.write('\n');
        }
    }

    /** Convenience: writes the menu to a file with a FileWriter (character stream) and closes it safely. */
    public static void exportMenu(Path file, Collection<MenuItem> items) throws IOException {
        try (Writer out = new BufferedWriter(new FileWriter(file.toFile(), StandardCharsets.UTF_8))) {
            writeMenu(out, items);
        }
    }

    public static void exportOrders(Path file, Collection<Order> orders) throws IOException {
        try (Writer out = new BufferedWriter(new FileWriter(file.toFile(), StandardCharsets.UTF_8))) {
            writeOrders(out, orders, ZoneId.systemDefault());
        }
    }
}
