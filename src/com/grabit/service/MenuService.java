package com.grabit.service;

import com.grabit.db.Database;
import com.grabit.exception.GrabItException;
import com.grabit.exception.ValidationException;
import com.grabit.model.MenuItem;
import com.grabit.model.MenuItemFactory;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * Owns the menu in memory (a LinkedHashMap: O(1) lookup by id) and keeps it in step with the database.
 * "Daily menus" work because each item knows which weekdays it is cooked on.
 *
 * Web threads read the menu while the admin screen may change it, so every method that touches the map is
 * synchronized on this object.
 */
public class MenuService {

    public static final String[] CATEGORIES = MenuItemFactory.CATEGORIES.toArray(new String[0]);

    private final Map<String, MenuItem> items = new LinkedHashMap<>();
    private final Database db;

    public MenuService(Database db) {
        this.db = db;
        loadMenu();
        restoreStock();
    }

    /** First start: the database has no menu yet, so the standard canteen menu is stored (INSERTs). */
    private void loadMenu() {
        List<MenuItem> stored = db.loadMenu();
        if (stored.isEmpty()) {
            stored = SeedData.defaultMenu();
            stored.forEach(db::saveMenuItem);                 // method reference
        }
        for (MenuItem item : stored) {
            items.put(item.getId(), item);
        }
    }

    /** Re-applies today's remaining portions after a restart. A new day starts with full stock. */
    private void restoreStock() {
        Map<String, Integer> saved = db.loadStock(LocalDate.now());
        for (Map.Entry<String, Integer> e : saved.entrySet()) {
            MenuItem item = items.get(e.getKey());
            if (item != null) {
                item.setStock(e.getValue());
            }
        }
    }

    public synchronized void persistStock() {
        Map<String, Integer> snapshot = new LinkedHashMap<>();
        for (MenuItem item : items.values()) {
            snapshot.put(item.getId(), item.getStock());
        }
        db.saveStock(LocalDate.now(), snapshot);
    }

    public synchronized Optional<MenuItem> find(String id) {
        return Optional.ofNullable(id == null ? null : items.get(id));
    }

    /** A snapshot copy: the caller can loop over it while the admin edits the real menu. */
    public synchronized Collection<MenuItem> all() {
        return List.copyOf(items.values());
    }

    /**
     * Menu for a weekday, optionally narrowed by a search text and a category.
     * Three small Predicates are combined with and(): the filter reads like the sentence
     * "served that day AND in the category AND matching the search".
     */
    public synchronized List<MenuItem> menuFor(DayOfWeek day, String query, String category) {
        String q = query == null ? "" : query.trim().toLowerCase();
        boolean anyCategory = category == null || category.isBlank() || category.equalsIgnoreCase("All");

        Predicate<MenuItem> served = item -> item.isAvailableOn(day);
        Predicate<MenuItem> inCategory = item -> anyCategory || item.getCategory().equalsIgnoreCase(category);
        Predicate<MenuItem> matchesSearch = item -> q.isEmpty()
                || item.getName().toLowerCase().contains(q)
                || item.getDescription().toLowerCase().contains(q);

        // sort by section first, then alphabetically (Comparator chaining)
        Comparator<MenuItem> bySection = Comparator.comparingInt(i -> MenuItemFactory.CATEGORIES.indexOf(i.getCategory()));
        return items.values().stream()
                .filter(served.and(inCategory).and(matchesSearch))
                .sorted(bySection.thenComparing(Comparator.naturalOrder()))
                .toList();
    }

    // ------------------------------------------------------------------ admin: create / update / delete

    public synchronized MenuItem add(MenuItem item) {
        if (items.containsKey(item.getId())) {
            throw new ValidationException("A dish with id " + item.getId() + " already exists");
        }
        db.saveMenuItem(item);                  // database first: if it fails the in-memory menu stays unchanged
        items.put(item.getId(), item);
        persistStock();
        return item;
    }

    /**
     * Replaces a dish (MenuItem fields are final, so an edit builds a new object). Portions left today are
     * kept (never above the new daily stock) unless the admin states a new number.
     */
    public synchronized MenuItem update(MenuItem next, Integer stockToday) throws GrabItException {
        MenuItem old = items.get(next.getId());
        if (old == null) {
            throw new GrabItException("There is no dish with id " + next.getId(), 404);
        }
        next.setStock(stockToday != null ? stockToday : old.getStock());
        db.saveMenuItem(next);
        items.put(next.getId(), next);          // same key: the dish keeps its place in the map
        persistStock();
        return next;
    }

    public synchronized void remove(String id) throws GrabItException {
        if (!items.containsKey(id)) {
            throw new GrabItException("There is no dish with id " + id, 404);
        }
        db.deleteMenuItem(id);
        items.remove(id);
    }

    //new comment
    /** Bulk upsert used by the CSV import. @return {created, updated} */
    public synchronized int[] importItems(Collection<MenuItem> incoming) {
        int created = 0;
        int updated = 0;
        for (MenuItem item : incoming) {
            MenuItem old = items.get(item.getId());
            if (old == null) {
                created++;
            } else {
                item.setStock(old.getStock());
                updated++;
            }
            db.saveMenuItem(item);
            items.put(item.getId(), item);
        }
        persistStock();
        return new int[]{created, updated};
    }
}
