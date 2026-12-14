package com.grabit;

import com.grabit.demo.CollectionsDemo;
import com.grabit.demo.ExceptionsDemo;
import com.grabit.demo.FileDemo;
import com.grabit.demo.GenericsDemo;
import com.grabit.demo.GrabItDemo;
import com.grabit.demo.JdbcDemo;
import com.grabit.demo.OopDemo;
import com.grabit.demo.StreamsDemo;
import com.grabit.demo.StringsDemo;
import com.grabit.demo.ThreadsDemo;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Short console programs, one per syllabus unit, for revision and for the viva.
 *
 *   ./run.sh console             run everything
 *   ./run.sh console jdbc        run one topic:  oop strings exceptions collections threads jdbc streams generics files grabit
 */
public class ConsoleDemo {

    @FunctionalInterface
    interface Topic {
        void run() throws Exception;
    }

    public static void main(String[] args) throws Exception {
        Map<String, Topic> topics = new LinkedHashMap<>();
        topics.put("oop", OopDemo::run);
        topics.put("strings", StringsDemo::run);
        topics.put("exceptions", ExceptionsDemo::run);
        topics.put("collections", CollectionsDemo::run);
        topics.put("threads", ThreadsDemo::run);
        topics.put("jdbc", JdbcDemo::run);
        topics.put("streams", StreamsDemo::run);
        topics.put("generics", GenericsDemo::run);
        topics.put("files", FileDemo::run);
        topics.put("grabit", GrabItDemo::run);

        if (args.length == 0 || args[0].equals("all")) {
            for (Topic t : topics.values()) {
                t.run();
            }
            return;
        }
        Topic chosen = topics.get(args[0].toLowerCase());
        if (chosen == null) {
            System.out.println("Unknown topic '" + args[0] + "'. Choose one of: " + String.join(", ", topics.keySet()));
            return;
        }
        chosen.run();
    }
}
