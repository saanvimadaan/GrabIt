package com.grabit.web;

import com.grabit.exception.DatabaseException;
import com.grabit.exception.GrabItException;
import com.grabit.exception.InvalidOrderException;
import com.grabit.exception.OrderNotFoundException;
import com.grabit.exception.OutOfStockException;
import com.grabit.exception.PaymentException;
import com.grabit.exception.ValidationException;
import com.grabit.io.BackupService;
import com.grabit.io.CsvService;
import com.grabit.io.QuickOrderParser;
import com.grabit.model.Feedback;
import com.grabit.model.MenuItem;
import com.grabit.model.MenuItemFactory;
import com.grabit.model.Order;
import com.grabit.model.OrderStatus;
import com.grabit.service.OrderService;
import com.grabit.service.Promotions;
import com.grabit.util.Json;
import com.grabit.util.Validator;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Instant;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IntSummaryStatistics;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Back end of GrabIt: a small REST API plus static files for the front end, built on the HTTP server that
 * ships with the JDK (no frameworks).
 *
 * PUBLIC (students)
 *   GET  /api/info                      college name, today
 *   GET  /api/menu?day=&q=&category=    menu with trending flag and ratings
 *   POST /api/quick-order               {"text":"2 chai, samosa x3"}  -> cart lines (StreamTokenizer)
 *   GET  /api/promos | /api/promo?code=&subtotal=
 *   POST /api/orders                    place an order
 *   GET|DELETE /api/orders/{token}      status + queue position / cancel
 *   POST /api/orders/{token}/feedback   {"rating":5,"comment":"..."}
 *   GET  /api/orders/{token}/receipt    text receipt (download)
 *   GET  /api/history?name=&page=&size= a student's past orders (skip/limit paging)
 *   GET  /api/board                     counter display (tokens + first names only)
 *   GET  /api/announcements?n=          latest announcements
 * STAFF (header X-Staff-Token after POST /api/staff/login {"pin":"..."})
 *   GET  /api/kitchen, POST /api/kitchen/auto, POST /api/kitchen/{token}/advance
 *   GET  /api/invoices                  today's orders, for printing bills at the counter
 *   GET  /api/analytics
 *   GET|POST /api/admin/menu, PUT|DELETE /api/admin/menu/{id}
 *   GET  /api/admin/export/menu.csv | orders.csv, POST /api/admin/import/menu (CSV text)
 *   POST /api/admin/backup, GET /api/admin/backups
 *   GET  /api/admin/sql-report, /api/admin/summary, /api/admin/log
 */
public class WebServer {

    private static final int MAX_BODY_BYTES = 64 * 1024;
    private static final int MAX_IMPORT_BYTES = 256 * 1024;

    private static final Map<String, String> CONTENT_TYPES = Map.of(
            ".html", "text/html; charset=utf-8",
            ".css", "text/css; charset=utf-8",
            ".js", "application/javascript; charset=utf-8",
            ".svg", "image/svg+xml",
            ".png", "image/png",
            ".woff2", "font/woff2",
            ".ico", "image/x-icon",
            ".json", "application/json; charset=utf-8");

    /** A non-JSON answer (CSV or text download). */
    private record TextReply(String contentType, String filename, String body) { }

    /** A file answer streamed with a byte stream. */
    private record FileReply(String contentType, String filename, Path file) { }

    private final HttpServer server;
    private final ExecutorService pool = Executors.newFixedThreadPool(8);
    private final Path webRoot;
    private final AppContext app;

    public WebServer(int port, Path webRoot, AppContext app) throws IOException {
        this.webRoot = webRoot.toAbsolutePath().normalize();
        this.app = app;
        this.server = HttpServer.create(new InetSocketAddress(port), 0);
        this.server.createContext("/api/", this::handleApi);
        this.server.createContext("/", this::handleStatic);
        this.server.setExecutor(pool);
    }

    public void start() { server.start(); }

    public int port() { return server.getAddress().getPort(); }

    public void stop() {
        server.stop(0);
        pool.shutdownNow();
    }

    // ------------------------------------------------------------------ API plumbing

    private void handleApi(HttpExchange ex) throws IOException {
        int status = 200;
        Object body;
        try {
            body = route(ex);
        } catch (OutOfStockException | InvalidOrderException e) {   // multi-catch: same handling, status from the exception
            status = e.getStatusCode();
            body = Map.of("error", e.getMessage());
        } catch (OrderNotFoundException e) {
            status = 404;
            body = Map.of("error", e.getMessage());
        } catch (GrabItException e) {
            status = e.getStatusCode();
            body = Map.of("error", e.getMessage());
        } catch (ValidationException e) {                           // unchecked: bad input
            status = 400;
            body = Map.of("error", e.getMessage());
        } catch (DatabaseException e) {                             // unchecked: storage problem, details stay in the log
            e.printStackTrace();
            status = 500;
            body = Map.of("error", "The database could not complete that request");
        } catch (Exception e) {
            e.printStackTrace();
            status = 500;
            body = Map.of("error", "Something went wrong on the server");
        }
        try {
            if (body instanceof TextReply t) {
                sendText(ex, status, t);
            } else if (body instanceof FileReply f) {
                sendFile(ex, f);
            } else {
                sendJson(ex, status, body);
            }
        } finally {
            ex.close();
        }
    }

    private Object route(HttpExchange ex) throws Exception {
        String method = ex.getRequestMethod().toUpperCase();
        String path = ex.getRequestURI().getPath().replaceFirst("^/api/?", "");
        String[] p = path.isEmpty() ? new String[0] : path.split("/");
        Map<String, String> query = parseQuery(ex.getRequestURI().getRawQuery());
        String staffToken = ex.getRequestHeaders().getFirst("X-Staff-Token");

        if (p.length == 0) {
            throw new GrabItException("Unknown endpoint: " + method + " /api/", 404);
        }
        switch (p[0]) {
            case "info" -> {
                return Map.of("college", app.college(), "today", LocalDate.now().getDayOfWeek().name(),
                        "storage", app.db().describe().split("  \\(")[0]);
            }
            case "menu" -> {
                if (p.length == 1 && method.equals("GET")) return menuResponse(query);
            }
            case "quick-order" -> {
                if (p.length == 1 && method.equals("POST")) return quickOrder(readBody(ex));
            }
            case "orders" -> {
                Object r = ordersRoute(ex, method, p);
                if (r != null) return r;
            }
            case "history" -> {
                if (p.length == 1 && method.equals("GET")) {
                    return app.orders().history(query.get("name"), intParam(query, "page", 1), intParam(query, "size", 5))
                            .toMap(o -> {
                                Map<String, Object> m = o.toMap();
                                m.remove("paymentRef");
                                return m;
                            });
                }
            }
            case "board" -> {
                if (p.length == 1 && method.equals("GET")) return app.orders().publicBoard();
            }
            case "announcements" -> {
                if (p.length == 1 && method.equals("GET")) {
                    return Map.of("items", app.announcements().recent(intParam(query, "n", 10)));
                }
            }
            case "promos" -> {
                if (p.length == 1 && method.equals("GET")) return Map.of("offers", Promotions.describeAll());
            }
            case "promo" -> {
                if (p.length == 1 && method.equals("GET")) return promoCheck(query);
            }
            case "staff" -> {
                Object r = staffRoute(ex, method, p, staffToken);
                if (r != null) return r;
            }
            case "kitchen" -> {
                app.staff().require(staffToken);
                Object r = kitchenRoute(ex, method, p);
                if (r != null) return r;
            }
            case "invoices" -> {
                app.staff().require(staffToken);
                if (p.length == 1 && method.equals("GET")) return invoices();
            }
            case "analytics" -> {
                app.staff().require(staffToken);
                if (p.length == 1 && method.equals("GET")) return app.analytics().today();
            }
            case "admin" -> {
                app.staff().require(staffToken);
                Object r = adminRoute(ex, method, p, query);
                if (r != null) return r;
            }
            default -> { }
        }
        throw new GrabItException("Unknown endpoint: " + method + " /api/" + path, 404);
    }

    // ------------------------------------------------------------------ student routes

    private Object ordersRoute(HttpExchange ex, String method, String[] p) throws Exception {
        if (p.length == 1 && method.equals("POST")) {
            return placeOrder(readBody(ex));
        }
        if (p.length == 2 && method.equals("GET")) {
            return orderView(p[1]);
        }
        if (p.length == 2 && method.equals("DELETE")) {
            return app.orders().cancel(p[1]).toMap();
        }
        if (p.length == 3 && method.equals("POST") && p[2].equals("cancel")) {
            return app.orders().cancel(p[1]).toMap();
        }
        if (p.length == 3 && method.equals("POST") && p[2].equals("collect")) {
            return app.orders().collect(p[1]).toMap();
        }
        if (p.length == 3 && method.equals("POST") && p[2].equals("feedback")) {
            Object parsed = Json.parse(readBody(ex));
            if (!(parsed instanceof Map<?, ?> json)) {
                throw new ValidationException("Expected a JSON object");
            }
            Feedback f = app.feedback().submit(p[1], json.get("rating"), json.get("comment"));
            app.announcements().publish("info", f.token() + " was rated " + f.rating() + " stars");
            return f.toMap();
        }
        if (p.length == 3 && method.equals("GET") && p[2].equals("receipt")) {
            Order order = app.orders().get(p[1]);
            Path file = app.receipts().write(order);                     // FileWriter: saved under receipts/
            return new TextReply("text/plain; charset=utf-8", order.getToken() + "-receipt.txt", app.receipts().read(file));
        }
        return null;
    }

    private Object menuResponse(Map<String, String> query) {
        DayOfWeek today = LocalDate.now().getDayOfWeek();
        DayOfWeek day = today;
        String requested = query.get("day");
        if (requested != null && !requested.isBlank()) {
            try {
                day = DayOfWeek.valueOf(requested.trim().toUpperCase());
            } catch (IllegalArgumentException e) {
                throw new ValidationException("Unknown day: " + requested);
            }
        }
        Set<String> trending = app.analytics().trendingIds(3);
        Map<String, IntSummaryStatistics> ratings = app.feedback().byDish(app.orders().allOrders());
        List<Map<String, Object>> items = new ArrayList<>();
        for (MenuItem item : app.menu().menuFor(day, query.get("q"), query.get("category"))) {
            Map<String, Object> m = item.toMap();
            if (day != today) {
                m.put("stock", item.getDailyStock());   // live stock only makes sense for today
            }
            m.put("trending", trending.contains(item.getId()));
            IntSummaryStatistics r = ratings.get(item.getId());
            m.put("rating", r == null ? 0.0 : Math.round(r.getAverage() * 10) / 10.0);
            m.put("votes", r == null ? 0 : r.getCount());
            items.add(m);
        }
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("day", day.name());
        res.put("today", today.name());
        res.put("orderable", day == today);
        res.put("categories", MenuServiceCategories.LIST);
        res.put("items", items);
        return res;
    }

    private Object quickOrder(String body) {
        Object parsed = Json.parse(body);
        if (!(parsed instanceof Map<?, ?> json) || !(json.get("text") instanceof String text) || text.isBlank()) {
            throw new ValidationException("Type what you want, for example: 2 chai, 1 veg thali");
        }
        if (text.length() > 300) {
            throw new ValidationException("That is too long. Keep it under 300 characters");
        }
        DayOfWeek today = LocalDate.now().getDayOfWeek();
        QuickOrderParser.Result r = QuickOrderParser.parse(text, app.menu().menuFor(today, null, null));
        Map<String, Object> out = new LinkedHashMap<>();
        List<Map<String, Object>> lines = new ArrayList<>();
        r.lines().forEach(l -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", l.itemId());
            m.put("name", l.name());
            m.put("qty", l.qty());
            lines.add(m);
        });
        out.put("lines", lines);
        out.put("problems", r.problems());
        return out;
    }

    /** Lets the cart page preview a promo code before the student pays. */
    private Object promoCheck(Map<String, String> query) throws InvalidOrderException {
        double subtotal;
        try {
            subtotal = Double.parseDouble(query.getOrDefault("subtotal", "0"));
        } catch (NumberFormatException e) {
            throw new ValidationException("Subtotal must be a number");
        }
        String code = Promotions.normalise(query.get("code"));
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("code", code);
        res.put("discount", Promotions.discountFor(code, subtotal));
        return res;
    }

    private Object placeOrder(String body) throws InvalidOrderException, OutOfStockException, PaymentException {
        Object parsed = Json.parse(body);
        if (!(parsed instanceof Map<?, ?> json)) {
            throw new ValidationException("Expected a JSON object");
        }
        String name = Validator.requireName(json.get("name"));
        if (!(json.get("items") instanceof List<?> list) || list.isEmpty()) {
            throw new InvalidOrderException("Your tray is empty");
        }
        List<OrderService.LineRequest> lines = new ArrayList<>();
        for (Object entry : list) {
            if (!(entry instanceof Map<?, ?> m) || !(m.get("id") instanceof String id)) {
                throw new ValidationException("Each item needs an id and a qty");
            }
            lines.add(new OrderService.LineRequest(id, Validator.requireQty(m.get("qty"))));
        }
        Map<?, ?> payment = json.get("payment") instanceof Map<?, ?> pm ? pm : Map.of();
        String method = payment.get("method") instanceof String ms ? ms : "COUNTER";
        String promo = json.get("promo") instanceof String ps ? ps : "";
        Order order = app.orders().place(name, lines, method, payment, promo);
        try {
            return orderView(order.getToken());
        } catch (OrderNotFoundException e) {
            throw new IllegalStateException(e);       // cannot happen: we just created it
        }
    }

    private Map<String, Object> orderView(String token) throws OrderNotFoundException {
        Map<String, Object> view = app.orders().get(token).toMap();
        view.put("queue", app.orders().queueInfo(token));
        app.feedback().find(view.get("token").toString()).ifPresent(f -> view.put("feedback", f.toMap()));
        return view;
    }

    // ------------------------------------------------------------------ staff routes

    /** Today's orders that need a bill (cancelled ones do not), newest first. */
    private Object invoices() {
        LocalDate today = LocalDate.now();
        List<Map<String, Object>> items = app.orders().allOrders().stream()
                .filter(o -> o.getStatus() != OrderStatus.CANCELLED)
                .filter(o -> LocalDate.ofInstant(Instant.ofEpochMilli(o.getPlacedAt()), ZoneId.systemDefault()).equals(today))
                .sorted(Comparator.reverseOrder())
                .map(Order::toMap)
                .toList();
        return Map.of("college", app.college(), "items", items);
    }

    private Object staffRoute(HttpExchange ex, String method, String[] p, String token) throws Exception {
        if (p.length == 2 && p[1].equals("login") && method.equals("POST")) {
            Object parsed = Json.parse(readBody(ex));
            String pin = parsed instanceof Map<?, ?> m && m.get("pin") instanceof String s ? s : "";
            return Map.of("token", app.staff().login(pin));
        }
        if (p.length == 2 && p[1].equals("logout") && method.equals("POST")) {
            app.staff().logout(token);
            return Map.of("ok", true);
        }
        if (p.length == 2 && p[1].equals("session") && method.equals("GET")) {
            return Map.of("signedIn", app.staff().isValid(token));
        }
        return null;
    }

    private Object kitchenRoute(HttpExchange ex, String method, String[] p) throws Exception {
        if (p.length == 1 && method.equals("GET")) {
            Map<String, Object> board = app.orders().board();
            board.put("cookThreads", app.kitchen().cookStates());
            board.put("announcer", Map.of("state", app.announcements().threadState(),
                    "delivered", app.announcements().getDelivered()));
            return board;
        }
        if (p.length == 2 && method.equals("POST") && p[1].equals("auto")) {
            Object parsed = Json.parse(readBody(ex));
            if (!(parsed instanceof Map<?, ?> m) || !(m.get("enabled") instanceof Boolean enabled)) {
                throw new ValidationException("Expected {\"enabled\": true|false}");
            }
            app.orders().setAutoMode(enabled);
            return Map.of("autoMode", enabled);
        }
        if (p.length == 3 && method.equals("POST") && p[2].equals("advance")) {
            return app.orders().advance(p[1]).toMap();
        }
        return null;
    }

    private Object adminRoute(HttpExchange ex, String method, String[] p, Map<String, String> query) throws Exception {
        String section = p.length > 1 ? p[1] : "";
        switch (section) {
            case "menu" -> {
                if (p.length == 2 && method.equals("GET")) {
                    return Map.of("items", app.menu().all().stream().map(this::adminItem).toList());
                }
                if (p.length == 2 && method.equals("POST")) {
                    MenuItem created = app.menu().add(MenuItemFactory.fromInput(jsonObject(readBody(ex))));
                    return adminItem(created);
                }
                if (p.length == 3 && method.equals("PUT")) {
                    Map<String, Object> in = new LinkedHashMap<>(jsonObject(readBody(ex)));
                    in.put("id", p[2]);                                        // the URL decides which dish
                    Integer stockToday = in.get("stockToday") == null || "".equals(in.get("stockToday")) ? null
                            : Validator.requireInt("Portions left", in.get("stockToday"), 0, 500);
                    return adminItem(app.menu().update(MenuItemFactory.fromInput(in), stockToday));
                }
                if (p.length == 3 && method.equals("DELETE")) {
                    app.menu().remove(p[2].toUpperCase());
                    return Map.of("deleted", p[2].toUpperCase());
                }
            }
            case "export" -> {
                if (p.length == 3 && method.equals("GET")) {
                    Files.createDirectories(app.exportDir());
                    if (p[2].equals("menu.csv")) {
                        Path file = app.exportDir().resolve("menu-" + LocalDate.now() + ".csv");
                        CsvService.exportMenu(file, app.menu().all());
                        return new FileReply("text/csv; charset=utf-8", file.getFileName().toString(), file);
                    }
                    if (p[2].equals("orders.csv")) {
                        Path file = app.exportDir().resolve("orders-" + LocalDate.now() + ".csv");
                        CsvService.exportOrders(file, app.orders().allOrders());
                        return new FileReply("text/csv; charset=utf-8", file.getFileName().toString(), file);
                    }
                }
            }
            case "import" -> {
                if (p.length == 3 && p[2].equals("menu") && method.equals("POST")) {
                    String csv = readBody(ex, MAX_IMPORT_BYTES);
                    CsvService.ImportResult<MenuItem> result = CsvService.readMenu(new java.io.StringReader(csv));
                    int[] counts = app.menu().importItems(result.accepted());
                    Map<String, Object> out = new LinkedHashMap<>(result.toMap());
                    out.put("created", counts[0]);
                    out.put("updated", counts[1]);
                    app.log().append("[admin] menu import: " + counts[0] + " new, " + counts[1] + " updated, "
                            + result.errors().size() + " rejected");
                    return out;
                }
            }
            case "backup" -> {
                if (p.length == 2 && method.equals("POST")) {
                    BackupService.BackupInfo info = app.backups().backup(app.db());
                    app.log().append("[admin] backup " + info.name() + " (" + info.bytes() + " bytes)");
                    return Map.of("name", info.name(), "bytes", info.bytes());
                }
            }
            case "backups" -> {
                if (p.length == 2 && method.equals("GET")) {
                    return Map.of("items", app.backups().list().stream()
                            .map(b -> Map.<String, Object>of("name", b.name(), "bytes", b.bytes())).toList());
                }
            }
            case "sql-report" -> {
                if (p.length == 2 && method.equals("GET")) return app.db().sqlReport();
            }
            case "summary" -> {
                if (p.length == 2 && method.equals("GET")) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("storage", app.db().describe());
                    m.put("tables", app.db().tableCounts());
                    m.put("announcer", Map.of("state", app.announcements().threadState(),
                            "delivered", app.announcements().getDelivered()));
                    return m;
                }
            }
            case "log" -> {
                if (p.length == 2 && method.equals("GET")) {
                    return Map.of("lines", app.log().tail(intParam(query, "n", 30)));
                }
            }
            default -> { }
        }
        return null;
    }

    private Map<String, Object> adminItem(MenuItem item) {
        Map<String, Object> m = item.toMap();
        m.put("dailyStock", item.getDailyStock());
        m.put("variant", item.getVariant());
        m.put("days", MenuItemFactory.daysToText(item.getDays()));
        Set<DayOfWeek> days = item.getDays();
        m.put("dayList", days.stream().map(DayOfWeek::getValue).sorted().toList());
        return m;
    }

    // ------------------------------------------------------------------ small helpers

    private static Map<String, Object> jsonObject(String body) {
        Object parsed = Json.parse(body);
        if (!(parsed instanceof Map<?, ?> json)) {
            throw new ValidationException("Expected a JSON object");
        }
        Map<String, Object> copy = new HashMap<>();
        json.forEach((k, v) -> copy.put(String.valueOf(k), v));
        return copy;
    }

    private static int intParam(Map<String, String> query, String key, int fallback) {
        try {
            return query.containsKey(key) ? Integer.parseInt(query.get(key).trim()) : fallback;
        } catch (NumberFormatException e) {
            throw new ValidationException(key + " must be a number");
        }
    }

    private static String readBody(HttpExchange ex) throws IOException {
        return readBody(ex, MAX_BODY_BYTES);
    }

    private static String readBody(HttpExchange ex, int limit) throws IOException {
        byte[] bytes = ex.getRequestBody().readNBytes(limit + 1);
        if (bytes.length > limit) {
            throw new ValidationException("Request is too large");
        }
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private static Map<String, String> parseQuery(String raw) {
        Map<String, String> map = new HashMap<>();
        if (raw == null || raw.isEmpty()) {
            return map;
        }
        for (String pair : raw.split("&")) {
            int eq = pair.indexOf('=');
            String key = eq < 0 ? pair : pair.substring(0, eq);
            String value = eq < 0 ? "" : pair.substring(eq + 1);
            map.put(URLDecoder.decode(key, StandardCharsets.UTF_8), URLDecoder.decode(value, StandardCharsets.UTF_8));
        }
        return map;
    }

    private static void sendJson(HttpExchange ex, int status, Object body) throws IOException {
        byte[] bytes = Json.stringify(body).getBytes(StandardCharsets.UTF_8);
        Headers h = ex.getResponseHeaders();
        h.set("Content-Type", "application/json; charset=utf-8");
        h.set("Cache-Control", "no-store");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }

    private static void sendText(HttpExchange ex, int status, TextReply reply) throws IOException {
        byte[] bytes = reply.body().getBytes(StandardCharsets.UTF_8);
        Headers h = ex.getResponseHeaders();
        h.set("Content-Type", reply.contentType());
        h.set("Content-Disposition", "attachment; filename=\"" + reply.filename() + "\"");
        h.set("Cache-Control", "no-store");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }

    /** Byte stream: the file is copied to the HTTP response 8 KB at a time. */
    private static void sendFile(HttpExchange ex, FileReply reply) throws IOException {
        Headers h = ex.getResponseHeaders();
        h.set("Content-Type", reply.contentType());
        h.set("Content-Disposition", "attachment; filename=\"" + reply.filename() + "\"");
        h.set("Cache-Control", "no-store");
        ex.sendResponseHeaders(200, Files.size(reply.file()));
        try (OutputStream os = ex.getResponseBody()) {
            BackupService.stream(reply.file(), os);
        }
    }

    // ------------------------------------------------------------------ static files (the front end)

    private void handleStatic(HttpExchange ex) throws IOException {
        try {
            String path = ex.getRequestURI().getPath();
            if (path.equals("/")) {
                path = "/index.html";
            }
            Path file;
            try {
                file = webRoot.resolve(path.substring(1)).normalize();
            } catch (InvalidPathException e) {
                respondText(ex, 400, "Bad path");
                return;
            }
            if (!file.startsWith(webRoot) || !Files.isRegularFile(file)) {   // blocks ../ tricks
                respondText(ex, 404, "Not found");
                return;
            }
            String name = file.getFileName().toString();
            int dot = name.lastIndexOf('.');
            String type = dot < 0 ? "application/octet-stream"
                    : CONTENT_TYPES.getOrDefault(name.substring(dot).toLowerCase(), "application/octet-stream");
            byte[] bytes = Files.readAllBytes(file);
            ex.getResponseHeaders().set("Content-Type", type);
            ex.getResponseHeaders().set("Cache-Control", "no-cache");
            ex.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = ex.getResponseBody()) {
                os.write(bytes);
            }
        } finally {
            ex.close();
        }
    }

    private static void respondText(HttpExchange ex, int status, String text) throws IOException {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "text/plain; charset=utf-8");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }

    /** Section names for the menu response, shared from MenuItemFactory. */
    private static final class MenuServiceCategories {
        static final List<String> LIST = MenuItemFactory.CATEGORIES;
    }
}
