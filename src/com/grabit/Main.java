package com.grabit;

import com.grabit.db.Database;
import com.grabit.db.FileDatabase;
import com.grabit.service.AnalyticsService;
import com.grabit.service.KitchenService;
import com.grabit.service.MenuService;
import com.grabit.service.OrderService;
import com.grabit.service.SeedData;
import com.grabit.web.WebServer;

import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Starts GrabIt.
 *
 *   java -cp out com.grabit.Main [--port 8080] [--speed 4] [--cooks 2] [--hold 20] [--data data] [--web web]
 *
 * --speed is "real seconds per kitchen minute". 60 = real time; the default (4) runs the kitchen
 * 15x faster so the whole order flow can be demonstrated in a few minutes.
 * --hold is how many seconds a new order waits before a cook may start it (time to cancel).
 */
public class Main {

    public static void main(String[] args) throws Exception {
        int port = 8080;
        int secondsPerMinute = 4;
        int cooks = 2;
        int holdSeconds = 20;
        Path dataDir = Paths.get("data");
        Path webDir = Paths.get("web");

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
                    default -> System.err.println("Ignoring unknown option " + a);
                }
            } catch (NumberFormatException | NullPointerException e) {
                System.err.println("Option " + a + " needs a value. " + e.getMessage());
                return;
            }
        }

        Database db = new FileDatabase(dataDir);
        MenuService menu = new MenuService(db);
        SeedData.seedIfEmpty(db, menu);
        OrderService orders = new OrderService(menu, db, cooks, secondsPerMinute, holdSeconds * 1000L);
        KitchenService kitchen = new KitchenService(orders);
        kitchen.start(cooks);
        AnalyticsService analytics = new AnalyticsService(orders);

        WebServer server = new WebServer(port, webDir, menu, orders, kitchen, analytics);
        server.start();
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            server.stop();
            kitchen.stop();
        }));

        System.out.println();
        System.out.println("  GrabIt is running  ->  http://localhost:" + port);
        System.out.println("  Kitchen speed: 1 minute = " + secondsPerMinute + " s, cooks: " + cooks
                + ", cancel window: " + holdSeconds + " s");
        System.out.println("  Press Ctrl+C to stop.");
        System.out.println();
    }
}
