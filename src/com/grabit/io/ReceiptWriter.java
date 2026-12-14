package com.grabit.io;

import com.grabit.model.Order;
import com.grabit.model.OrderLine;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * FILE HANDLING: writes a plain-text receipt for an order to receipts/GB-101.txt.
 * PrintWriter over FileWriter (character streams) for writing, BufferedReader over FileReader for reading it back.
 * The text itself is built with StringBuilder and String.format (fixed-width columns).
 */
public class ReceiptWriter {

    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("dd MMM yyyy, hh:mm a");
    private static final int WIDTH = 40;

    private final Path directory;
    private final String college;

    public ReceiptWriter(Path directory, String college) throws IOException {
        this.directory = directory;
        this.college = college;
        Files.createDirectories(directory);
    }

    public Path write(Order order) throws IOException {
        Path file = directory.resolve(order.getToken() + ".txt");
        try (PrintWriter out = new PrintWriter(new FileWriter(file.toFile(), StandardCharsets.UTF_8))) {
            out.print(render(order));
        }
        return file;
    }

    /** Reads a saved receipt back, line by line. */
    public String read(Path file) throws IOException {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader in = new BufferedReader(new FileReader(file.toFile(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = in.readLine()) != null) {
                sb.append(line).append('\n');
            }
        }
        return sb.toString();
    }

    public String render(Order o) {
        StringBuilder sb = new StringBuilder();
        String rule = "-".repeat(WIDTH);
        sb.append(center(college.toUpperCase())).append('\n')
          .append(center("GrabIt pre-order receipt")).append('\n')
          .append(rule).append('\n')
          .append(String.format("Token     : %s%n", o.getToken()))
          .append(String.format("Name      : %s%n", o.getStudentName()))
          .append(String.format("Placed    : %s%n", STAMP.format(Instant.ofEpochMilli(o.getPlacedAt()).atZone(ZoneId.systemDefault()))))
          .append(String.format("Status    : %s%n", o.getStatus().getLabel()))
          .append(rule).append('\n');
        for (OrderLine l : o.getLines()) {
            String left = l.getQty() + " x " + l.getName();
            if (left.length() > 28) {
                left = left.substring(0, 27) + ".";
            }
            sb.append(String.format("%-28s %9.2f%n", left, l.getSubtotal()));
        }
        sb.append(rule).append('\n')
          .append(String.format("%-28s %9.2f%n", "Subtotal", o.getSubtotal()));
        if (o.getDiscount() > 0) {
            sb.append(String.format("%-28s %9.2f%n", "Promo " + o.getPromoCode(), -o.getDiscount()));
        }
        sb.append(String.format("%-28s %9.2f%n", "TOTAL (Rs.)", o.getTotal()))
          .append(rule).append('\n');
        if ("PAID".equals(o.getPaymentStatus())) {
            sb.append(String.format("Paid by %s, ref %s%n", o.getPaymentMethod(), o.getPaymentRef()));
        } else {
            sb.append("Pay at the counter when you collect.\n");
        }
        sb.append(center("Show this token at the counter")).append('\n');
        return sb.toString();
    }

    private static String center(String text) {
        int pad = Math.max(0, (WIDTH - text.length()) / 2);
        return " ".repeat(pad) + text;
    }
}
