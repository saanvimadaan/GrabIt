package com.grabit.web;

import com.grabit.exception.GrabItException;
import com.grabit.exception.InvalidOrderException;
import com.grabit.exception.OrderNotFoundException;
import com.grabit.exception.OutOfStockException;
import com.grabit.exception.PaymentException;
import com.grabit.exception.ValidationException;
import com.grabit.model.MenuItem;
import com.grabit.model.Order;
import com.grabit.service.AnalyticsService;
import com.grabit.service.KitchenService;
import com.grabit.service.MenuService;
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
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Back end of GrabIt: a small REST API plus static files for the front end,
 * built on the HTTP server that ships with the JDK (no frameworks).
 *
 *   GET    /api/menu?day=MONDAY&q=chai&category=Beverages
 *   POST   /api/orders                      {"name":"Riya","items":[{"id":"B01","qty":2}],"promo":"GRAB10","payment":{"method":"UPI","upiId":"riya@okbank"}}
 *   GET    /api/promos                      list of promo codes
 *   GET    /api/promo?code=GRAB10&subtotal=240   discount preview for the cart page
 *   GET    /api/orders/{token}              order + queue position + ETA
 *   DELETE /api/orders/{token}              cancel (only while still PLACED)
 *   GET    /api/kitchen                     board + cook thread states
 *   POST   /api/kitchen/auto                {"enabled":true|false}
 *   POST   /api/kitchen/{token}/advance     manual PLACED -> PREPARING -> READY -> COLLECTED
 *   GET    /api/analytics                   today's sales dashboard data
 */
public class WebServer {

    private static final int MAX_BODY_BYTES = 64 * 1024;

    private static final Map<String, String> CONTENT_TYPES = Map.of(
            ".html", "text/html; charset=utf-8",
            ".css", "text/css; charset=utf-8",
            ".js", "application/javascript; charset=utf-8",
            ".svg", "image/svg+xml",
            ".png", "image/png",
            ".ico", "image/x-icon",
            ".json", "application/json; charset=utf-8");

    private final HttpServer server;
    private final ExecutorService pool = Executors.newFixedThreadPool(8);
    private final Path webRoot;
    private final MenuService menu;
    private final OrderService orders;
    private final KitchenService kitchen;
    private final AnalyticsService analytics;

    public WebServer(int port, Path webRoot, MenuService menu, OrderService orders,
                     KitchenService kitchen, AnalyticsService analytics) throws IOException {
        this.webRoot = webRoot.toAbsolutePath().normalize();
        this.menu = menu;
        this.orders = orders;
        this.kitchen = kitchen;
        this.analytics = analytics;
        this.server = HttpServer.create(new InetSocketAddress(port), 0);
        this.server.createContext("/api/", this::handleApi);
        this.server.createContext("/", this::handleStatic);
        this.server.setExecutor(pool);
    }

    public void start() { server.start(); }

    public void stop() {
        server.stop(0);
        pool.shutdownNow();
    }

    // ------------------------------------------------------------------ API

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
        } catch (Exception e) {
            e.printStackTrace();
            status = 500;
            body = Map.of("error", "Something went wrong on the server");
        }
        try {
            sendJson(ex, status, body);
        } finally {
            ex.close();
        }
    }

    private Object route(HttpExchange ex) throws GrabItException, IOException {
        String method = ex.getRequestMethod().toUpperCase();
        String path = ex.getRequestURI().getPath().replaceFirst("^/api/?", "");
        String[] p = path.isEmpty() ? new String[0] : path.split("/");
        Map<String, String> query = parseQuery(ex.getRequestURI().getRawQuery());

        if (p.length >= 1 && p[0].equals("menu") && p.length == 1 && method.equals("GET")) {
            return menuResponse(query);
        }
        if (p.length >= 1 && p[0].equals("orders")) {
            if (p.length == 1 && method.equals("POST")) {
                return placeOrder(readBody(ex));
            }
            if (p.length == 2 && method.equals("GET")) {
                return orderView(p[1]);
            }
            if (p.length == 2 && method.equals("DELETE")) {
                return orders.cancel(p[1]).toMap();
            }
            if (p.length == 3 && method.equals("POST") && p[2].equals("cancel")) {
                return orders.cancel(p[1]).toMap();
            }
            if (p.length == 3 && method.equals("POST") && p[2].equals("collect")) {
                return orders.collect(p[1]).toMap();
            }
        }
        if (p.length >= 1 && p[0].equals("kitchen")) {
            if (p.length == 1 && method.equals("GET")) {
                Map<String, Object> board = orders.board();
                board.put("cookThreads", kitchen.cookStates());
                return board;
            }
            if (p.length == 2 && method.equals("POST") && p[1].equals("auto")) {
                Object parsed = Json.parse(readBody(ex));
                if (!(parsed instanceof Map<?, ?> m) || !(m.get("enabled") instanceof Boolean enabled)) {
                    throw new ValidationException("Expected {\"enabled\": true|false}");
                }
                orders.setAutoMode(enabled);
                return Map.of("autoMode", enabled);
            }
            if (p.length == 3 && method.equals("POST") && p[2].equals("advance")) {
                return orders.advance(p[1]).toMap();
            }
        }
        if (p.length == 1 && p[0].equals("promos") && method.equals("GET")) {
            return Map.of("offers", Promotions.describeAll());
        }
        if (p.length == 1 && p[0].equals("promo") && method.equals("GET")) {
            return promoCheck(query);
        }
        if (p.length == 1 && p[0].equals("analytics") && method.equals("GET")) {
            return analytics.today();
        }
        throw new GrabItException("Unknown endpoint: " + method + " /api/" + path, 404);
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
        List<Map<String, Object>> items = new ArrayList<>();
        for (MenuItem item : menu.menuFor(day, query.get("q"), query.get("category"))) {
            Map<String, Object> m = item.toMap();
            if (day != today) {
                m.put("stock", item.getDailyStock());   // live stock only makes sense for today
            }
            items.add(m);
        }
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("day", day.name());
        res.put("today", today.name());
        res.put("orderable", day == today);
        res.put("categories", MenuService.CATEGORIES);
        res.put("items", items);
        return res;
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
        Order order = orders.place(name, lines, method, payment, promo);
        try {
            return orderView(order.getToken());
        } catch (OrderNotFoundException e) {
            throw new IllegalStateException(e);       // cannot happen: we just created it
        }
    }

    private Map<String, Object> orderView(String token) throws OrderNotFoundException {
        Map<String, Object> view = orders.get(token).toMap();
        view.put("queue", orders.queueInfo(token));
        return view;
    }

    private static String readBody(HttpExchange ex) throws IOException {
        byte[] bytes = ex.getRequestBody().readNBytes(MAX_BODY_BYTES + 1);
        if (bytes.length > MAX_BODY_BYTES) {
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
}
