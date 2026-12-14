package com.grabit;

import com.grabit.db.Database;
import com.grabit.db.FileDatabase;
import com.grabit.db.JdbcDatabase;
import com.grabit.io.BackupService;
import com.grabit.io.EventLog;
import com.grabit.io.ReceiptWriter;
import com.grabit.service.AnalyticsService;
import com.grabit.service.AnnouncementService;
import com.grabit.service.FeedbackService;
import com.grabit.service.KitchenService;
import com.grabit.service.MenuService;
import com.grabit.service.OrderService;
import com.grabit.service.SeedData;
import com.grabit.service.StaffAuth;
import com.grabit.web.AppContext;
import com.grabit.web.WebServer;

import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Starts GrabIt.
 *
 *   java -cp "out:lib/*" com.grabit.Main [options]
 *
 *   --port 8080            web port
 *   --speed 4              real seconds per kitchen minute (60 = real time; 4 = demo speed)
 *   --cooks 2              number of cook threads
 *   --hold 20              seconds a new order waits before a cook starts it (time to cancel)
 *   --data data            folder for the database file, receipts, backups and logs
 *   --storage jdbc|file    jdbc (default) = SQL database through JDBC, file = plain text files
 *   --db URL               JDBC url, default jdbc:sqlite:<data>/grabit.db   (e.g. jdbc:mysql://localhost:3306/grabit)
 *   --db-user / --db-pass  credentials for server databases such as MySQL
 *   --pin 1234             staff PIN for Kitchen, Sales and Admin
 *   --college "Name"       shown in the header and on receipts
 *   --migrate-legacy DIR   copy orders from an old text-file database (DIR/orders.db) into the SQL database once
 */
public class Main {

    public static void main(String[] args) throws Exception {
        int port = 8080;
        int secondsPerMinute = 4;
        int cooks = 2;
        int holdSeconds = 20;
        Path dataDir = Paths.get("data");
        Path webDir = Paths.get("web");
        String storage = "jdbc";
        String dbUrl = null;
        String dbUser = "";
        String dbPass = "";
        String pin = "1234";
        String college = "Campus Canteen";
        String legacyDir = null;

        for (int i = 0; i < args.length; i++) {
            String a = args[i];
            String next = i + 1 < args.length ? args[i + 1] : null;
            try {
                switch (a) {
                    case "--port" -> { port = Integer.parseInt(next); i++; }
                    case "--speed" -> { secondsPerMinute = Integer.parseInt(next); i++; }
                    case "--cooks" -> { cooks = Integer.parseInt(next); i++; }
                    case "--hold" -> { holdSeconds = Integer.parseInt(next); i++; }
                    case "--data" -> { dataDir = Paths.get(next); i++; }
                    case "--web" -> { webDir = Paths.get(next); i++; }
                    case "--storage" -> { storage = next.toLowerCase(); i++; }
                    case "--db" -> { dbUrl = next; i++; }
                    case "--db-user" -> { dbUser = next; i++; }
                    case "--db-pass" -> { dbPass = next; i++; }
                    case "--pin" -> { pin = next; i++; }
                    case "--college" -> { college = next; i++; }
                    case "--migrate-legacy" -> { legacyDir = next; i++; }
                    default -> System.err.println("Ignoring unknown option " + a);
                }
            } catch (NumberFormatException | NullPointerException e) {
                System.err.println("Option " + a + " needs a value. " + e.getMessage());
                return;
            }
        }

        Database db;
        try {
            if (storage.equals("file")) {
                db = new FileDatabase(dataDir);
            } else {
                db = dbUrl != null ? new JdbcDatabase(dbUrl, dbUser, dbPass)
                        : JdbcDatabase.sqlite(dataDir.resolve("grabit.db"));
            }
        } catch (RuntimeException e) {
            System.err.println("Cannot open the database: " + e.getMessage());
            return;
        }

        if (legacyDir != null) {
            Database legacy = new FileDatabase(Paths.get(legacyDir));
            if (db.loadOrders().isEmpty()) {
                var old = legacy.loadOrders();
                db.saveOrders(old);
                System.out.println("  Migrated " + old.size() + " orders from " + legacyDir);
            } else {
                System.out.println("  Migration skipped: the database already has orders");
            }
        }

        MenuService menu = new MenuService(db);
        SeedData.seedIfEmpty(db, menu);
        OrderService orders = new OrderService(menu, db, cooks, secondsPerMinute, holdSeconds * 1000L);
        FeedbackService feedback = new FeedbackService(orders, db);
        EventLog log = new EventLog(dataDir.resolve("logs").resolve("grabit.log"));
        AnnouncementService announcements = new AnnouncementService(log);
        orders.addListener(announcements::onOrderEvent);          // method reference as an OrderListener
        announcements.start();
        KitchenService kitchen = new KitchenService(orders);
        kitchen.start(cooks);
        AnalyticsService analytics = new AnalyticsService(orders, feedback);

        AppContext app = new AppContext(college, db, menu, orders, kitchen, analytics, feedback, announcements,
                new StaffAuth(pin), new BackupService(dataDir.resolve("backups")),
                new ReceiptWriter(dataDir.resolve("receipts"), college), log, dataDir.resolve("exports"));
        WebServer server = new WebServer(port, webDir, app);
        server.start();
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            server.stop();
            kitchen.stop();
            announcements.stop();
            db.close();
        }));

        log.append("[system] GrabIt started on port " + port + ", storage: " + db.describe());
        System.out.println();
        System.out.println("  GrabIt is running  ->  http://localhost:" + port);
        System.out.println("  Storage : " + db.describe());
        System.out.println("  Kitchen : 1 minute = " + secondsPerMinute + " s, cooks: " + cooks + ", cancel window: " + holdSeconds + " s");
        System.out.println("  Staff   : PIN " + pin + "  (Kitchen, Sales, Admin)");
        System.out.println("  Counter display: http://localhost:" + port + "/#board");
        System.out.println("  Press Ctrl+C to stop.");
        System.out.println();
    }
}
