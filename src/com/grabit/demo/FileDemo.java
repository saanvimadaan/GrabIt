package com.grabit.demo;

import com.grabit.io.BackupService;
import com.grabit.io.CsvService;
import com.grabit.io.QuickOrderParser;
import com.grabit.model.MenuItem;
import com.grabit.service.SeedData;

import java.io.BufferedReader;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.io.StreamTokenizer;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** UNITS XVI and XVII: byte streams, character streams, StreamTokenizer, text/CSV files with validation. */
public class FileDemo {

    public static void run() throws IOException {
        Path dir = Files.createTempDirectory("grabit-files");
        byteStreams(dir);
        characterStreams(dir);
        tokenizer(dir);
        csv(dir);
    }

    static void byteStreams(Path dir) throws IOException {
        Demo.title("Byte streams: FileOutputStream / FileInputStream");
        Path bin = dir.resolve("token.bin");
        byte[] data = {71, 66, 45, 49, 48, 49, (byte) 0xFF, 0x00};         // "GB-101" then two non-text bytes
        try (FileOutputStream out = new FileOutputStream(bin.toFile())) {
            out.write(data);                                               // bytes in, bytes out: no encoding involved
        }
        try (FileInputStream in = new FileInputStream(bin.toFile())) {
            int b;
            StringBuilder hex = new StringBuilder();
            while ((b = in.read()) != -1) {                                // read() returns -1 at the end of the file
                hex.append(String.format("%02X ", b));
            }
            System.out.println("wrote " + data.length + " bytes, read back: " + hex.toString().trim());
        }
        Path copy = dir.resolve("token-copy.bin");
        long copied = BackupService.copy(bin, copy);                       // 8 KB buffer copy used for database backups
        System.out.println("buffered copy: " + copied + " bytes, identical = " + java.util.Arrays.equals(Files.readAllBytes(bin), Files.readAllBytes(copy)));
    }

    static void characterStreams(Path dir) throws IOException {
        Demo.title("Character streams: FileWriter / FileReader / BufferedReader");
        Path txt = dir.resolve("orders.txt");
        try (FileWriter w = new FileWriter(txt.toFile(), StandardCharsets.UTF_8)) {   // text: characters are encoded to bytes
            w.write("GB-101,Riya,2 chai\n");
            w.write("GB-102,Aarav,1 thali\n");
        }
        try (FileWriter w = new FileWriter(txt.toFile(), StandardCharsets.UTF_8, true)) {   // true = append
            w.write("GB-103,Kabir,3 samosa\n");
        }
        try (BufferedReader r = new BufferedReader(new FileReader(txt.toFile(), StandardCharsets.UTF_8))) {
            String line;
            int n = 0;
            while ((line = r.readLine()) != null) {                        // readLine strips the line break
                System.out.println("  line " + (++n) + ": " + line);
            }
        }
        System.out.println("Rule of thumb: bytes for anything (images, databases), characters for text.");
    }

    static void tokenizer(Path dir) throws IOException {
        Demo.title("StreamTokenizer: numbers and words from a stream");
        Path file = dir.resolve("quick.txt");
        Files.writeString(file, "2 chai, 1 veg thali\nsamosa x3 and 12 unicorn\n");
        try (FileReader reader = new FileReader(file.toFile())) {
            StreamTokenizer st = new StreamTokenizer(reader);
            st.eolIsSignificant(false);
            int token;
            StringBuilder seen = new StringBuilder();
            while ((token = st.nextToken()) != StreamTokenizer.TT_EOF) {
                if (token == StreamTokenizer.TT_NUMBER) seen.append("NUM(").append((int) st.nval).append(") ");
                else if (token == StreamTokenizer.TT_WORD) seen.append("WORD(").append(st.sval).append(") ");
                else seen.append("CHAR('").append((char) token).append("') ");
            }
            System.out.println("tokens: " + seen);
        }
        var menu = SeedData.defaultMenu();
        QuickOrderParser.Result r = QuickOrderParser.parse(Files.readString(file), menu);
        System.out.println("quick order -> " + r.lines() + "   problems: " + r.problems());
    }

    static void csv(Path dir) throws IOException {
        Demo.title("CSV export / import with validation and collections");
        List<MenuItem> menu = SeedData.defaultMenu();
        Path file = dir.resolve("menu.csv");
        CsvService.exportMenu(file, menu.subList(0, 3));
        System.out.println("exported 3 dishes:");
        Files.readAllLines(file).forEach(l -> System.out.println("  " + l));

        String messy = String.join("\n",
                "id,name,category,price,stock,emoji,description,days,variant",
                "S20,\"Cheese, Corn Roll\",Snacks,50,20,🌯,\"with \"\"extra\"\" cheese\",MON|WED,1",
                "S21,Bad Price,Snacks,free,20,,,ALL,0",
                "X1,Wrong Category,Pizza,50,20,,,ALL,0",
                "S22,Too Few Columns,Snacks");
        CsvService.ImportResult<MenuItem> result = CsvService.readMenu(new StringReader(messy));
        System.out.println("import: " + result.accepted().size() + " accepted, " + result.errors().size() + " rejected");
        result.accepted().forEach(i -> System.out.println("  accepted " + i.getId() + " " + i.getName() + " / " + i.getDescription()));
        result.errors().forEach(e -> System.out.println("  rejected " + e));

        StringWriter sw = new StringWriter();                              // a Writer does not have to be a file
        CsvService.writeMenu(sw, result.accepted());
        System.out.println("round trip: " + sw.toString().lines().skip(1).findFirst().orElse(""));
    }
}
