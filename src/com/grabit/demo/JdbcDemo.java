package com.grabit.demo;

import com.grabit.db.JdbcDatabase;
import com.grabit.model.Order;
import com.grabit.model.OrderLine;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * UNITS X to XII: JDBC step by step, written with plain java.sql calls (no helper classes) so every line
 * of the textbook flow is visible:  URL -> DriverManager -> Connection -> Statement -> ResultSet -> close.
 */
public class JdbcDemo {

    /** A Java object that one row of the dish table is mapped to. */
    record Dish(int id, String name, double price, int stock) { }

    public static void run() throws Exception {
        Path file = Files.createTempFile("jdbc-demo-", ".db");
        String url = "jdbc:sqlite:" + file.toString().replace('\\', '/');
        Demo.title("JDBC architecture: URL, driver, DriverManager, Connection");
        System.out.println("URL pattern : jdbc:<subprotocol>:<database>   ->  " + url);
        Class.forName("org.sqlite.JDBC");                          // loads the vendor driver from lib/sqlite-jdbc.jar
        System.out.println("Drivers     : " + java.util.Collections.list(DriverManager.getDrivers()).stream()
                .map(d -> d.getClass().getName()).toList());

        try (Connection con = DriverManager.getConnection(url)) { // try-with-resources closes the connection
            DatabaseMetaData meta = con.getMetaData();
            System.out.println("Connected to: " + meta.getDatabaseProductName() + " " + meta.getDatabaseProductVersion()
                    + " using driver " + meta.getDriverName());

            create(con);
            insert(con);
            read(con);
            update(con);
            delete(con);
            transaction(con);
        }
        injection(file);
        Files.deleteIfExists(file);
    }

    /** Statement: fixed SQL without parameters. executeUpdate returns a row count (0 for DDL). */
    static void create(Connection con) throws SQLException {
        Demo.title("CREATE: Statement.executeUpdate (DDL)");
        try (Statement st = con.createStatement()) {
            st.executeUpdate("DROP TABLE IF EXISTS dish");
            int r = st.executeUpdate("CREATE TABLE dish (id INTEGER PRIMARY KEY, name VARCHAR(40) NOT NULL, "
                    + "price DECIMAL(8,2) NOT NULL CHECK (price > 0), stock INT NOT NULL)");
            System.out.println("CREATE TABLE returned " + r);
        }
    }

    /** PreparedStatement: SQL with ? placeholders. The driver sends values separately from the SQL text. */
    static void insert(Connection con) throws SQLException {
        Demo.title("INSERT: PreparedStatement, parameter binding, batch");
        String sql = "INSERT INTO dish (id, name, price, stock) VALUES (?, ?, ?, ?)";
        try (PreparedStatement ps = con.prepareStatement(sql)) {
            Object[][] rows = {{1, "Masala Chai", 12.0, 150}, {2, "Samosa", 20.0, 80}, {3, "Veg Thali", 70.0, 40}, {4, "Brownie", 45.0, 30}};
            for (Object[] row : rows) {
                ps.setInt(1, (Integer) row[0]);                    // parameter indexes start at 1, not 0
                ps.setString(2, (String) row[1]);
                ps.setDouble(3, (Double) row[2]);
                ps.setInt(4, (Integer) row[3]);
                ps.addBatch();
            }
            int[] counts = ps.executeBatch();
            System.out.println("batch inserted " + counts.length + " rows");
        }
    }

    /** executeQuery returns a ResultSet: a cursor that starts BEFORE the first row. */
    static void read(Connection con) throws SQLException {
        Demo.title("READ: executeQuery, ResultSet cursor, typed getters, object mapping");
        List<Dish> dishes = new ArrayList<>();
        try (PreparedStatement ps = con.prepareStatement("SELECT id, name, price, stock FROM dish WHERE price >= ? ORDER BY price");
             ) {
            ps.setDouble(1, 20);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {                                // next() moves the cursor and says whether a row exists
                    dishes.add(new Dish(rs.getInt("id"), rs.getString("name"), rs.getDouble("price"), rs.getInt(4)));
                }
            }
        }
        dishes.forEach(d -> System.out.println("  mapped -> " + d));
    }

    static void update(Connection con) throws SQLException {
        Demo.title("UPDATE: executeUpdate returns the number of changed rows");
        try (PreparedStatement ps = con.prepareStatement("UPDATE dish SET price = price * ? WHERE name = ?")) {
            ps.setDouble(1, 1.10);
            ps.setString(2, "Masala Chai");
            System.out.println("rows changed: " + ps.executeUpdate());
            ps.setString(2, "No Such Dish");
            System.out.println("rows changed for a missing dish: " + ps.executeUpdate() + "  (0 = nothing matched)");
        }
        try (Statement st = con.createStatement(); ResultSet rs = st.executeQuery("SELECT price FROM dish WHERE id = 1")) {
            rs.next();
            System.out.printf("new chai price: %.2f%n", rs.getDouble(1));
        }
    }

    static void delete(Connection con) throws SQLException {
        Demo.title("DELETE");
        try (PreparedStatement ps = con.prepareStatement("DELETE FROM dish WHERE stock < ?")) {
            ps.setInt(1, 35);
            System.out.println("deleted rows: " + ps.executeUpdate());
        }
        try (Statement st = con.createStatement(); ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM dish")) {
            rs.next();
            System.out.println("rows left: " + rs.getInt(1));
        }
    }

    /** All statements of a transaction succeed together or are all undone. */
    static void transaction(Connection con) throws SQLException {
        Demo.title("TRANSACTION: setAutoCommit(false), commit, rollback");
        con.setAutoCommit(false);
        try (PreparedStatement ps = con.prepareStatement("UPDATE dish SET stock = stock + ? WHERE id = ?")) {
            ps.setInt(1, -10);
            ps.setInt(2, 1);
            ps.executeUpdate();
            ps.setInt(1, -1000);                                   // would make stock negative...
            ps.setInt(2, 2);
            ps.executeUpdate();
            try (Statement check = con.createStatement()) {
                check.executeUpdate("INSERT INTO dish VALUES (9, 'Broken', -5, 1)");   // violates CHECK (price > 0)
            }
            con.commit();
        } catch (SQLException e) {
            con.rollback();                                        // ...so everything since setAutoCommit(false) is undone
            System.out.println("failed: " + e.getMessage().split("\n")[0]);
            System.out.println("rolled back, nothing was saved");
        } finally {
            con.setAutoCommit(true);
        }
        try (Statement st = con.createStatement(); ResultSet rs = st.executeQuery("SELECT stock FROM dish WHERE id = 1")) {
            rs.next();
            System.out.println("chai stock is still " + rs.getInt(1) + " (150 means the -10 was undone)");
        }
    }

    /** The same lookup written two ways. One of them can be attacked. */
    static void injection(Path file) throws Exception {
        Demo.title("SQL injection: Statement + string concatenation versus PreparedStatement");
        JdbcDatabase db = JdbcDatabase.sqlite(file.resolveSibling("grabit-injection-demo.db"));
        db.saveOrder(new Order("GB-201", "Riya Sharma", List.of(new OrderLine("B01", "Masala Chai", "Beverages", 12, 1, 2))));
        db.saveOrder(new Order("GB-202", "Aarav Mehta", List.of(new OrderLine("S01", "Samosa", "Snacks", 20, 1, 3))));
        String attack = "nobody' OR '1'='1";
        System.out.println("user typed : " + attack);
        System.out.println("UNSAFE (string concatenation): " + db.findStudentsUnsafe(attack) + "   <- leaked every student!");
        System.out.println("SAFE   (PreparedStatement)   : " + db.findStudentsSafe(attack) + "   <- the text is only a value, no match");
        System.out.println("Normal lookup still works    : " + db.findStudentsSafe("Riya Sharma"));
        Files.deleteIfExists(file.resolveSibling("grabit-injection-demo.db"));
    }
}
