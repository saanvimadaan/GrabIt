package com.grabit.db;

import com.grabit.exception.DatabaseException;
import com.grabit.model.Feedback;
import com.grabit.model.MenuItem;
import com.grabit.model.MenuItemFactory;
import com.grabit.model.Order;
import com.grabit.model.OrderLine;
import com.grabit.model.OrderStatus;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;

/**
 * The JDBC database. JDBC = Java DataBase Connectivity, the standard API between Java and a SQL database.
 *
 * ARCHITECTURE (top to bottom):
 *   our code  ->  JDBC API (java.sql.*)  ->  DriverManager  ->  vendor DRIVER jar  ->  database
 *
 *   URL    jdbc:sqlite:data/grabit.db           (jdbc:mysql://localhost:3306/grabit for MySQL)
 *   Driver org.sqlite.JDBC                       (com.mysql.cj.jdbc.Driver)   found in lib/*.jar
 *   DriverManager.getConnection(url, props) hands out a Connection; Connection creates Statements;
 *   a query returns a ResultSet whose cursor we move with next().
 *
 * Every operation opens its own short-lived Connection with try-with-resources (no leaks, no shared state
 * between threads). The four DAOs below each own one part of the schema.
 */
public class JdbcDatabase implements Database {

    private final String url;
    private final String user;
    private final String password;
    private final boolean sqlite;

    private final MenuDao menuDao = new MenuDao();
    private final OrderDao orderDao = new OrderDao();
    private final StockDao stockDao = new StockDao();
    private final FeedbackDao feedbackDao = new FeedbackDao();

    /** Embedded SQLite file: zero installation. */
    public static JdbcDatabase sqlite(Path file) {
        return new JdbcDatabase("jdbc:sqlite:" + file.toString().replace('\\', '/'), "", "");
    }

    public JdbcDatabase(String url, String user, String password) {
        this.url = url;
        this.user = user == null ? "" : user;
        this.password = password == null ? "" : password;
        this.sqlite = url.startsWith("jdbc:sqlite:");
        loadDriver(url);
        if (sqlite) {
            createParentFolder(url.substring("jdbc:sqlite:".length()));
        }
        createSchema();
    }

    // ------------------------------------------------------------------ driver, connection, schema

    private static void loadDriver(String url) {
        String driver;
        if (url.startsWith("jdbc:sqlite:")) {
            driver = "org.sqlite.JDBC";
        } else if (url.startsWith("jdbc:mysql:")) {
            driver = "com.mysql.cj.jdbc.Driver";
        } else if (url.startsWith("jdbc:postgresql:")) {
            driver = "org.postgresql.Driver";
        } else {
            throw new DatabaseException("Unsupported JDBC url: " + url);
        }
        try {
            Class.forName(driver);          // registers the driver with DriverManager (newer drivers also do it themselves)
        } catch (ClassNotFoundException e) {
            throw new DatabaseException("JDBC driver " + driver + " not found. Put its .jar into the lib/ folder "
                    + "(or start with --storage file).", e);
        }
    }

    private static void createParentFolder(String file) {
        try {
            Path parent = Path.of(file).toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
        } catch (IOException e) {
            throw new DatabaseException("Cannot create the database folder", e);
        }
    }

    /** DriverManager.getConnection: the one place where a Connection is created. */
    Connection open() throws SQLException {
        Properties props = new Properties();
        if (sqlite) {
            props.setProperty("foreign_keys", "true");       // SQLite checks FOREIGN KEY only when asked
            props.setProperty("busy_timeout", "8000");       // wait for a lock instead of failing at once
            props.setProperty("journal_mode", "WAL");        // readers do not block the writer
            props.setProperty("synchronous", "NORMAL");
            return DriverManager.getConnection(url, props);
        }
        return DriverManager.getConnection(url, user, password);
    }

    /** Statement (not PreparedStatement) is right here: fixed DDL text, no user input, no parameters. */
    private void createSchema() {
        try (Connection c = open(); Statement st = c.createStatement()) {
            for (String ddl : Schema.TABLES) {
                st.executeUpdate(ddl);
            }
            for (String index : Schema.INDEXES) {
                try {
                    st.executeUpdate(index);
                } catch (SQLException alreadyThere) {
                    // the index exists from an earlier start: that is fine
                }
            }
        } catch (SQLException e) {
            throw new DatabaseException("Cannot create the tables: " + e.getMessage(), e);
        }
    }

    @Override
    public String describe() {
        return (sqlite ? "SQLite" : url.startsWith("jdbc:mysql:") ? "MySQL" : "SQL") + " via JDBC  (" + url + ")";
    }

    // ------------------------------------------------------------------ Database interface: delegate to the DAOs

    @Override public List<MenuItem> loadMenu() { return menuDao.findAll(); }
    @Override public void saveMenuItem(MenuItem item) { menuDao.save(item); }
    @Override public boolean deleteMenuItem(String id) { return menuDao.deleteById(id); }

    @Override public void saveOrder(Order order) { orderDao.save(order); }
    @Override public void saveOrders(Collection<Order> orders) { orderDao.saveAll(orders); }
    @Override public List<Order> loadOrders() { return orderDao.findAll(); }

    @Override public void saveStock(LocalDate day, Map<String, Integer> stock) { stockDao.save(day, stock); }
    @Override public Map<String, Integer> loadStock(LocalDate day) { return stockDao.load(day); }

    @Override public void saveFeedback(Feedback feedback) { feedbackDao.save(feedback); }
    @Override public List<Feedback> loadFeedback() { return feedbackDao.findAll(); }

    // ------------------------------------------------------------------ menu

    private final class MenuDao extends JdbcDao<MenuItem, String> {
        MenuDao() { super(JdbcDatabase.this::open); }

        private static final String COLUMNS = "id, name, category, price, daily_stock, emoji, description, variant";

        @Override
        public List<MenuItem> findAll() {
            return inConnection(c -> {
                Map<String, Set<DayOfWeek>> days = loadDays(c);
                return Jdbc.query(c, "SELECT " + COLUMNS + " FROM menu_item ORDER BY id", Jdbc.NONE,
                        rs -> map(rs, days.getOrDefault(rs.getString("id"), EnumSet.allOf(DayOfWeek.class))));
            });
        }

        @Override
        public Optional<MenuItem> findById(String id) {
            return inConnection(c -> {
                Map<String, Set<DayOfWeek>> days = loadDays(c);
                return Jdbc.query(c, "SELECT " + COLUMNS + " FROM menu_item WHERE id = ?", ps -> ps.setString(1, id),
                        rs -> map(rs, days.getOrDefault(id, EnumSet.allOf(DayOfWeek.class)))).stream().findFirst();
            });
        }

        /** Typed getters turn one ResultSet row into one Java object (object mapping). */
        private MenuItem map(ResultSet rs, Set<DayOfWeek> days) throws SQLException {
            return MenuItemFactory.create(rs.getString("category"), rs.getString("id"), rs.getString("name"),
                    rs.getDouble("price"), rs.getInt("daily_stock"), rs.getString("emoji"),
                    rs.getString("description"), days, rs.getInt("variant"));
        }

        private Map<String, Set<DayOfWeek>> loadDays(Connection c) throws SQLException {
            Map<String, Set<DayOfWeek>> days = new HashMap<>();
            Jdbc.forEachRow(c, "SELECT item_id, weekday FROM menu_day", Jdbc.NONE, rs ->
                    days.computeIfAbsent(rs.getString(1), k -> EnumSet.noneOf(DayOfWeek.class))
                            .add(DayOfWeek.of(rs.getInt(2))));
            return days;
        }

        /** UPDATE first; if it changed 0 rows the item is new, so INSERT. Works on every SQL database. */
        @Override
        public void save(MenuItem item) {
            inTransaction(c -> {
                int changed = Jdbc.update(c,
                        "UPDATE menu_item SET name = ?, category = ?, price = ?, daily_stock = ?, emoji = ?, "
                                + "description = ?, variant = ? WHERE id = ?",
                        ps -> {
                            ps.setString(1, item.getName());
                            ps.setString(2, item.getCategory());
                            ps.setDouble(3, item.getPrice());
                            ps.setInt(4, item.getDailyStock());
                            ps.setString(5, item.getEmoji());
                            ps.setString(6, item.getDescription());
                            ps.setInt(7, item.getVariant());
                            ps.setString(8, item.getId());
                        });
                if (changed == 0) {
                    Jdbc.update(c, "INSERT INTO menu_item (" + COLUMNS + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?)", ps -> {
                        ps.setString(1, item.getId());
                        ps.setString(2, item.getName());
                        ps.setString(3, item.getCategory());
                        ps.setDouble(4, item.getPrice());
                        ps.setInt(5, item.getDailyStock());
                        ps.setString(6, item.getEmoji());
                        ps.setString(7, item.getDescription());
                        ps.setInt(8, item.getVariant());
                    });
                }
                Jdbc.update(c, "DELETE FROM menu_day WHERE item_id = ?", ps -> ps.setString(1, item.getId()));
                try (PreparedStatement ps = c.prepareStatement("INSERT INTO menu_day (item_id, weekday) VALUES (?, ?)")) {
                    for (DayOfWeek d : item.getDays()) {
                        ps.setString(1, item.getId());
                        ps.setInt(2, d.getValue());       // 1 = Monday ... 7 = Sunday
                        ps.addBatch();                    // collect, then send all rows in one go
                    }
                    ps.executeBatch();
                }
                return null;
            });
        }

        @Override
        public boolean deleteById(String id) {
            return inTransaction(c -> {
                // children first (the FOREIGN KEY ... ON DELETE CASCADE would also do this, we are explicit)
                Jdbc.update(c, "DELETE FROM menu_day WHERE item_id = ?", ps -> ps.setString(1, id));
                Jdbc.update(c, "DELETE FROM stock_level WHERE item_id = ?", ps -> ps.setString(1, id));
                return Jdbc.update(c, "DELETE FROM menu_item WHERE id = ?", ps -> ps.setString(1, id)) > 0;
            });
        }

        @Override
        public long count() {
            return countRows("menu_item");
        }
    }

    // ------------------------------------------------------------------ orders

    private final class OrderDao extends JdbcDao<Order, String> {
        OrderDao() { super(JdbcDatabase.this::open); }

        private static final String ORDER_COLUMNS = "token, student_name, status, placed_at, started_at, ready_at, "
                + "collected_at, pay_method, pay_status, pay_ref, promo_code, discount";

        @Override
        public List<Order> findAll() {
            return inConnection(c -> {
                Map<String, List<OrderLine>> linesByToken = new HashMap<>();
                Jdbc.forEachRow(c, "SELECT token, item_id, item_name, category, unit_price, qty, prep_minutes "
                        + "FROM order_line ORDER BY token, line_no", Jdbc.NONE, rs ->
                        linesByToken.computeIfAbsent(rs.getString("token"), k -> new ArrayList<>())
                                .add(new OrderLine(rs.getString("item_id"), rs.getString("item_name"),
                                        rs.getString("category"), rs.getDouble("unit_price"),
                                        rs.getInt("qty"), rs.getInt("prep_minutes"))));
                return Jdbc.query(c, "SELECT " + ORDER_COLUMNS + " FROM customer_order ORDER BY placed_at, token",
                        Jdbc.NONE, rs -> map(rs, linesByToken.getOrDefault(rs.getString("token"), List.of())));
            });
        }

        @Override
        public Optional<Order> findById(String token) {
            return inConnection(c -> {
                List<OrderLine> lines = Jdbc.query(c, "SELECT item_id, item_name, category, unit_price, qty, prep_minutes "
                        + "FROM order_line WHERE token = ? ORDER BY line_no", ps -> ps.setString(1, token),
                        rs -> new OrderLine(rs.getString(1), rs.getString(2), rs.getString(3),
                                rs.getDouble(4), rs.getInt(5), rs.getInt(6)));
                return Jdbc.query(c, "SELECT " + ORDER_COLUMNS + " FROM customer_order WHERE token = ?",
                        ps -> ps.setString(1, token), rs -> map(rs, lines)).stream().findFirst();
            });
        }

        private Order map(ResultSet rs, List<OrderLine> lines) throws SQLException {
            return new Order(rs.getString("token"), rs.getString("student_name"), lines,
                    OrderStatus.valueOf(rs.getString("status")), rs.getLong("placed_at"), rs.getLong("started_at"),
                    rs.getLong("ready_at"), rs.getLong("collected_at"), rs.getString("pay_method"),
                    rs.getString("pay_status"), rs.getString("pay_ref"), rs.getString("promo_code"),
                    rs.getDouble("discount"));
        }

        @Override
        public void save(Order order) {
            inTransaction(c -> {
                store(c, order);
                return null;
            });
        }

        void saveAll(Collection<Order> orders) {
            inTransaction(c -> {
                for (Order o : orders) {
                    store(c, o);
                }
                return null;
            });
        }

        /** Only the progress columns can change after an order is placed, so UPDATE touches just those. */
        private void store(Connection c, Order o) throws SQLException {
            int changed = Jdbc.update(c,
                    "UPDATE customer_order SET status = ?, started_at = ?, ready_at = ?, collected_at = ? WHERE token = ?",
                    ps -> {
                        ps.setString(1, o.getStatus().name());
                        ps.setLong(2, o.getStartedAt());
                        ps.setLong(3, o.getReadyAt());
                        ps.setLong(4, o.getCollectedAt());
                        ps.setString(5, o.getToken());
                    });
            if (changed > 0) {
                return;
            }
            Jdbc.update(c, "INSERT INTO customer_order (" + ORDER_COLUMNS + ") VALUES (?,?,?,?,?,?,?,?,?,?,?,?)", ps -> {
                ps.setString(1, o.getToken());
                ps.setString(2, o.getStudentName());
                ps.setString(3, o.getStatus().name());
                ps.setLong(4, o.getPlacedAt());
                ps.setLong(5, o.getStartedAt());
                ps.setLong(6, o.getReadyAt());
                ps.setLong(7, o.getCollectedAt());
                ps.setString(8, o.getPaymentMethod());
                ps.setString(9, o.getPaymentStatus());
                ps.setString(10, o.getPaymentRef());
                ps.setString(11, o.getPromoCode());
                ps.setDouble(12, o.getDiscount());
            });
            try (PreparedStatement ps = c.prepareStatement("INSERT INTO order_line (token, line_no, item_id, item_name, "
                    + "category, unit_price, qty, prep_minutes) VALUES (?,?,?,?,?,?,?,?)")) {
                int lineNo = 1;
                for (OrderLine l : o.getLines()) {
                    ps.setString(1, o.getToken());
                    ps.setInt(2, lineNo++);
                    ps.setString(3, l.getItemId());
                    ps.setString(4, l.getName());
                    ps.setString(5, l.getCategory());
                    ps.setDouble(6, l.getUnitPrice());
                    ps.setInt(7, l.getQty());
                    ps.setInt(8, l.getPrepMinutes());
                    ps.addBatch();
                }
                ps.executeBatch();
            }
        }

        @Override
        public boolean deleteById(String token) {
            return inTransaction(c -> {
                Jdbc.update(c, "DELETE FROM feedback WHERE token = ?", ps -> ps.setString(1, token));
                Jdbc.update(c, "DELETE FROM order_line WHERE token = ?", ps -> ps.setString(1, token));
                return Jdbc.update(c, "DELETE FROM customer_order WHERE token = ?", ps -> ps.setString(1, token)) > 0;
            });
        }

        @Override
        public long count() {
            return countRows("customer_order");
        }
    }

    // ------------------------------------------------------------------ stock

    private final class StockDao extends JdbcSupport {
        StockDao() { super(JdbcDatabase.this::open); }

        void save(LocalDate day, Map<String, Integer> stock) {
            inTransaction(c -> {
                for (Map.Entry<String, Integer> e : stock.entrySet()) {
                    int changed = Jdbc.update(c, "UPDATE stock_level SET remaining = ? WHERE item_id = ? AND stock_date = ?",
                            ps -> {
                                ps.setInt(1, e.getValue());
                                ps.setString(2, e.getKey());
                                ps.setString(3, day.toString());
                            });
                    if (changed == 0) {
                        Jdbc.update(c, "INSERT INTO stock_level (item_id, stock_date, remaining) VALUES (?, ?, ?)", ps -> {
                            ps.setString(1, e.getKey());
                            ps.setString(2, day.toString());
                            ps.setInt(3, e.getValue());
                        });
                    }
                }
                return null;
            });
        }

        Map<String, Integer> load(LocalDate day) {
            return inConnection(c -> {
                Map<String, Integer> stock = new LinkedHashMap<>();
                Jdbc.forEachRow(c, "SELECT item_id, remaining FROM stock_level WHERE stock_date = ? ORDER BY item_id",
                        ps -> ps.setString(1, day.toString()), rs -> stock.put(rs.getString(1), rs.getInt(2)));
                return stock;
            });
        }

        long count() { return countRows("stock_level"); }
    }

    // ------------------------------------------------------------------ feedback

    private final class FeedbackDao extends JdbcDao<Feedback, String> {
        FeedbackDao() { super(JdbcDatabase.this::open); }

        @Override
        public void save(Feedback f) {
            inTransaction(c -> {
                int changed = Jdbc.update(c, "UPDATE feedback SET rating = ?, comment_text = ?, created_at = ? WHERE token = ?",
                        ps -> {
                            ps.setInt(1, f.rating());
                            ps.setString(2, f.comment());
                            ps.setLong(3, f.createdAt());
                            ps.setString(4, f.token());
                        });
                if (changed == 0) {
                    Jdbc.update(c, "INSERT INTO feedback (token, rating, comment_text, created_at) VALUES (?,?,?,?)", ps -> {
                        ps.setString(1, f.token());
                        ps.setInt(2, f.rating());
                        ps.setString(3, f.comment());
                        ps.setLong(4, f.createdAt());
                    });
                }
                return null;
            });
        }

        @Override
        public Optional<Feedback> findById(String token) {
            return inConnection(c -> Jdbc.query(c, "SELECT token, rating, comment_text, created_at FROM feedback WHERE token = ?",
                    ps -> ps.setString(1, token), this::map).stream().findFirst());
        }

        @Override
        public List<Feedback> findAll() {
            return inConnection(c -> Jdbc.query(c, "SELECT token, rating, comment_text, created_at FROM feedback "
                    + "ORDER BY created_at", Jdbc.NONE, this::map));
        }

        private Feedback map(ResultSet rs) throws SQLException {
            return new Feedback(rs.getString("token"), rs.getInt("rating"), rs.getString("comment_text"),
                    rs.getLong("created_at"));
        }

        @Override
        public boolean deleteById(String token) {
            return inConnection(c -> Jdbc.update(c, "DELETE FROM feedback WHERE token = ?", ps -> ps.setString(1, token)) > 0);
        }

        @Override
        public long count() {
            return countRows("feedback");
        }
    }

    // ------------------------------------------------------------------ reports, counts, backup

    private static final List<String> TABLE_NAMES =
            List.of("menu_item", "menu_day", "stock_level", "customer_order", "order_line", "feedback");

    /**
     * SQL identifiers (table names) cannot be bound with ?, so they must never come from user input.
     * Here the name is checked against a fixed whitelist before it is put into the text.
     */
    private long countRows(String table) {
        if (!TABLE_NAMES.contains(table)) {
            throw new IllegalArgumentException("Unknown table " + table);
        }
        try (Connection c = open(); Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM " + table)) {
            return rs.next() ? rs.getLong(1) : 0;
        } catch (SQLException e) {
            throw new DatabaseException("Cannot count " + table, e);
        }
    }

    @Override
    public Map<String, Long> tableCounts() {
        Map<String, Long> counts = new LinkedHashMap<>();
        for (String t : TABLE_NAMES) {
            counts.put(t, countRows(t));
        }
        return counts;
    }

    @Override
    public Map<String, Object> sqlReport() {
        long startOfToday = LocalDateTime.of(LocalDate.now(), java.time.LocalTime.MIN)
                .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        long weekAgo = startOfToday - 6L * 24 * 3600 * 1000;
        List<Map<String, Object>> reports = new ArrayList<>();
        reports.add(report("Dish sales by section, last 7 days",
                "SELECT l.category AS section, SUM(l.qty) AS portions, SUM(l.unit_price * l.qty) AS sales\n"
                        + "FROM order_line l JOIN customer_order o ON o.token = l.token\n"
                        + "WHERE o.status <> 'CANCELLED' AND o.placed_at >= ?\n"
                        + "GROUP BY l.category ORDER BY sales DESC",
                ps -> ps.setLong(1, weekAgo)));
        reports.add(report("Five best sellers, last 7 days",
                "SELECT l.item_name AS dish, SUM(l.qty) AS portions\n"
                        + "FROM order_line l JOIN customer_order o ON o.token = l.token\n"
                        + "WHERE o.status <> 'CANCELLED' AND o.placed_at >= ?\n"
                        + "GROUP BY l.item_name ORDER BY portions DESC, dish LIMIT 5",
                ps -> ps.setLong(1, weekAgo)));
        reports.add(report("Best rated dishes (needs at least 2 ratings)",
                "SELECT l.item_name AS dish, ROUND(AVG(f.rating), 1) AS avg_rating, COUNT(*) AS ratings\n"
                        + "FROM feedback f JOIN order_line l ON l.token = f.token\n"
                        + "GROUP BY l.item_name HAVING COUNT(*) >= 2\n"
                        + "ORDER BY avg_rating DESC, ratings DESC LIMIT 5",
                Jdbc.NONE));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("available", true);
        out.put("database", describe());
        out.put("reports", reports);
        return out;
    }

    /** ResultSetMetaData lets one method print ANY query: it asks the result for its column names. */
    private Map<String, Object> report(String title, String sql, Jdbc.Binder binder) {
        try (Connection c = open(); PreparedStatement ps = c.prepareStatement(sql)) {
            binder.bind(ps);
            try (ResultSet rs = ps.executeQuery()) {
                ResultSetMetaData meta = rs.getMetaData();
                int cols = meta.getColumnCount();
                List<String> names = new ArrayList<>();
                for (int i = 1; i <= cols; i++) {
                    names.add(meta.getColumnLabel(i));
                }
                List<List<Object>> rows = new ArrayList<>();
                while (rs.next()) {
                    List<Object> row = new ArrayList<>();
                    for (int i = 1; i <= cols; i++) {
                        row.add(rs.getObject(i));
                    }
                    rows.add(row);
                }
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("title", title);
                m.put("sql", sql);
                m.put("columns", names);
                m.put("rows", rows);
                return m;
            }
        } catch (SQLException e) {
            throw new DatabaseException("Report failed: " + e.getMessage(), e);
        }
    }

    @Override
    public void backupTo(Path target) throws IOException {
        if (!sqlite) {
            throw new UnsupportedOperationException("Backup is available for the SQLite database only");
        }
        String quoted = target.toAbsolutePath().toString().replace('\\', '/').replace("'", "''");
        try (Connection c = open(); Statement st = c.createStatement()) {
            st.executeUpdate("backup to '" + quoted + "'");      // SQLite's online backup: a consistent copy
        } catch (SQLException e) {
            throw new IOException("Backup failed: " + e.getMessage(), e);
        }
    }

    /** Teaching helper for the console demo and the tests: the very same query written both ways. */
    public List<String> findStudentsUnsafe(String nameFromUser) throws SQLException {
        // DO NOT DO THIS: user text becomes part of the SQL. The input  x' OR '1'='1  returns every row.
        String sql = "SELECT DISTINCT student_name FROM customer_order WHERE student_name = '" + nameFromUser + "'";
        List<String> names = new ArrayList<>();
        try (Connection c = open(); Statement st = c.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            while (rs.next()) {
                names.add(rs.getString(1));
            }
        }
        return names;
    }

    public List<String> findStudentsSafe(String nameFromUser) throws SQLException {
        // The ? is filled by the driver as a VALUE, never as SQL, so quotes inside the name are harmless.
        try (Connection c = open()) {
            return Jdbc.query(c, "SELECT DISTINCT student_name FROM customer_order WHERE student_name = ?",
                    ps -> ps.setString(1, nameFromUser), rs -> rs.getString(1));
        }
    }
}
