package com.grabit.demo;

import com.grabit.db.FileDatabase;
import com.grabit.exception.GrabItException;
import com.grabit.model.MenuItem;
import com.grabit.model.Order;
import com.grabit.service.MenuService;
import com.grabit.service.OrderService;
import com.grabit.service.OrderService.LineRequest;

import java.nio.file.Files;
import java.time.DayOfWeek;
import java.util.List;
import java.util.Map;

/** Everything together, no web server: menu, orders, queue positions, cancel, rejection. */
public class GrabItDemo {

    public static void run() throws Exception {
        Demo.title("GrabIt in the console");
        FileDatabase db = new FileDatabase(Files.createTempDirectory("grabit-demo"));
        MenuService menu = new MenuService(db);
        OrderService orders = new OrderService(menu, db, 2, 1, 0);
        orders.setAutoMode(false);               // we only want to look at the queue, not cook anything

        System.out.println("Menu for MONDAY:");
        for (MenuItem item : menu.menuFor(DayOfWeek.MONDAY, null, null)) {
            System.out.println("  " + item.describe());
        }

        Order riya = orders.place("Riya", List.of(new LineRequest("M01", 1), new LineRequest("B01", 2)));
        Order dev = orders.place("Dev", List.of(new LineRequest("S02", 2)));
        Order nisha = orders.place("Nisha", List.of(new LineRequest("D02", 1)));
        for (Order o : List.of(riya, dev, nisha)) {
            Map<String, Object> q = orders.queueInfo(o.getToken());
            System.out.printf("%s %-6s position #%s, about %s min%n",
                    o.getToken(), o.getStudentName(), q.get("position"), q.get("etaMinutes"));
        }
        orders.cancel(dev.getToken());
        System.out.println("After " + dev.getToken() + " cancels: " + nisha.getToken() + " is now #"
                + orders.queueInfo(nisha.getToken()).get("position"));
        try {
            orders.place("Karan", List.of(new LineRequest("ZZ9", 1)));
        } catch (GrabItException e) {
            System.out.println("Rejected: " + e.getMessage());
        }
        orders.shutdown();
    }
}
