package com.grabit.demo;

import com.grabit.model.MenuItem;
import com.grabit.service.SeedData;

import java.util.ArrayList;
import java.util.List;

/** UNIT I: classes, objects, constructors, this/static, inheritance, polymorphism, abstraction, interfaces. */
public class OopDemo {

    public static void run() {
        Demo.title("OOP: classes, objects, this/static, inheritance, polymorphism, abstraction, interfaces");
        polymorphism();
        objectModelling();
    }

    /** One List&lt;MenuItem&gt;, four different classes: each call to describe() runs the subclass's own version. */
    static void polymorphism() {
        List<MenuItem> menu = SeedData.defaultMenu();
        System.out.println("Items created so far (static counter shared by all objects): " + MenuItem.getItemsCreated());
        for (MenuItem item : menu.subList(0, 19)) {
            if (item.getId().endsWith("1") || item.getId().equals("M05")) {
                System.out.printf("  %-4s %-22s prep %2d min  tag=%-10s %s%n", item.getId(), item.getName(),
                        item.getPrepMinutes(), item.getTag(), item.describe());
            }
        }
        // MenuItem is abstract: "new MenuItem(...)" does not compile. Only concrete subclasses can be created.
        System.out.println("MenuItem implements Preparable? " + (menu.get(0) instanceof com.grabit.model.Preparable));
    }

    // ---------------------------------------------------------------- short object-modelling exercise
    // "Model the canteen staff": an abstract parent, two children, an interface, a static counter,
    // constructor chaining with this(...), and a polymorphic payroll loop.

    interface Payable {
        double monthlyPay();
    }

    abstract static class Staff implements Payable {
        private static int headCount = 0;                 // static: shared by every Staff object
        private final String name;
        private final int id;

        protected Staff(String name) {
            this.name = name;
            this.id = ++headCount;
        }

        String getName() { return name; }
        int getId() { return id; }
        static int getHeadCount() { return headCount; }

        abstract String role();                           // every kind of staff must say its role

        @Override
        public String toString() {
            return String.format("#%d %-8s %-8s Rs.%,.0f", id, name, role(), monthlyPay());
        }
    }

    static class Cook extends Staff {
        private final int dishesPerDay;
        private final double ratePerDish;

        Cook(String name, int dishesPerDay) {
            this(name, dishesPerDay, 4.0);                // this(...) calls the other constructor
        }

        Cook(String name, int dishesPerDay, double ratePerDish) {
            super(name);
            this.dishesPerDay = dishesPerDay;
            this.ratePerDish = ratePerDish;
        }

        @Override String role() { return "Cook"; }
        @Override public double monthlyPay() { return 12_000 + dishesPerDay * ratePerDish * 26; }
    }

    static class Cashier extends Staff {
        Cashier(String name) { super(name); }

        @Override String role() { return "Cashier"; }
        @Override public double monthlyPay() { return 14_500; }
    }

    static void objectModelling() {
        Demo.title("Object modelling exercise: canteen staff payroll");
        List<Staff> team = new ArrayList<>();
        team.add(new Cook("Ramesh", 60));
        team.add(new Cook("Sunita", 45, 5.5));
        team.add(new Cashier("Aman"));
        double total = 0;
        for (Staff s : team) {                            // polymorphism: same call, different behaviour
            System.out.println("  " + s);
            total += s.monthlyPay();
        }
        System.out.printf("  Staff on payroll: %d, total monthly pay Rs.%,.0f%n", Staff.getHeadCount(), total);
    }
}
