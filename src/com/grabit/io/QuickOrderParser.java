package com.grabit.io;

import com.grabit.model.MenuItem;

import java.io.IOException;
import java.io.StreamTokenizer;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * FILE HANDLING / STRINGS: turns free text such as
 *
 *      "2 masala chai, samosa x3 and 1 veg thali"
 *
 * into cart lines, using java.io.StreamTokenizer.
 *
 * StreamTokenizer reads a character stream (here a StringReader, it could just as well be a FileReader)
 * and hands back tokens: TT_NUMBER (value in nval), TT_WORD (text in sval), or a single ordinary character
 * such as ','. resetSyntax() + wordChars() + parseNumbers() tell it what a word and a number look like.
 *
 * Both "2 chai" (quantity first) and "chai 2" / "chai x2" (quantity after) are understood.
 */
public final class QuickOrderParser {

    public static final int MAX_PER_ITEM = 10;

    /** One recognised cart line. */
    public record Line(String itemId, String name, int qty) { }

    /** lines = what was understood, problems = phrases that matched no dish or had to be limited. */
    public record Result(List<Line> lines, List<String> problems) { }

    /** Filler words that carry no meaning for the order. */
    private static final Set<String> NOISE = Set.of("x", "of", "a", "an", "the", "please", "plz", "with", "plate",
            "plates", "cup", "cups", "glass", "glasses", "piece", "pieces", "pcs", "pc", "bowl", "i", "want", "need",
            "get", "me", "give", "order", "one", "for");

    private QuickOrderParser() { }

    public static Result parse(String text, Collection<MenuItem> menu) {
        Map<String, Line> merged = new LinkedHashMap<>();
        List<String> problems = new ArrayList<>();
        State state = new State(menu, merged, problems);

        StreamTokenizer st = new StreamTokenizer(new StringReader(text == null ? "" : text));
        st.resetSyntax();
        st.wordChars('a', 'z');
        st.wordChars('A', 'Z');
        st.wordChars('0', '9');                 // so "x2" arrives as one word, handled below
        st.whitespaceChars(0, ' ');
        st.parseNumbers();                      // a token that STARTS with a digit is a number
        st.eolIsSignificant(true);              // a line break reports TT_EOL, so every line is its own item

        try {
            int token;
            while ((token = st.nextToken()) != StreamTokenizer.TT_EOF) {
                if (token == StreamTokenizer.TT_NUMBER) {
                    state.number((int) st.nval);
                } else if (token == StreamTokenizer.TT_WORD) {
                    String word = st.sval.toLowerCase(Locale.ROOT);
                    if (word.matches("x\\d{1,3}")) {
                        state.number(Integer.parseInt(word.substring(1)));
                    } else if (word.equals("and")) {
                        state.flush();
                    } else if (!NOISE.contains(word)) {
                        state.words.add(word);
                    }
                } else if (token == StreamTokenizer.TT_EOL) {
                    state.flush();
                } else if (token == ',' || token == '+' || token == '&' || token == ';') {
                    state.flush();
                }
                // any other punctuation is ignored
            }
        } catch (IOException e) {
            throw new IllegalStateException("Reading from a String cannot fail", e);
        }
        state.flush();
        return new Result(new ArrayList<>(merged.values()), problems);
    }

    private static final class State {
        final Collection<MenuItem> menu;
        final Map<String, Line> merged;
        final List<String> problems;
        final List<String> words = new ArrayList<>();
        int qty = 0;                            // 0 = not given yet

        State(Collection<MenuItem> menu, Map<String, Line> merged, List<String> problems) {
            this.menu = menu;
            this.merged = merged;
            this.problems = problems;
        }

        void number(int n) {
            if (!words.isEmpty() && qty == 0) {   // "chai 2": the number belongs to the words we already have
                qty = n;
                flush();
            } else {                              // "2 chai": the number starts a new item
                flush();
                qty = n;
            }
        }

        void flush() {
            if (!words.isEmpty()) {
                String phrase = String.join(" ", words);
                int wanted = qty == 0 ? 1 : qty;
                Optional<MenuItem> found = find(phrase);
                if (found.isEmpty()) {
                    problems.add("No dish matches \"" + phrase + "\"");
                } else if (wanted < 1) {
                    problems.add("Quantity for " + found.get().getName() + " must be at least 1");
                } else {
                    MenuItem item = found.get();
                    int total = wanted + (merged.containsKey(item.getId()) ? merged.get(item.getId()).qty() : 0);
                    if (total > MAX_PER_ITEM) {
                        problems.add(item.getName() + " is limited to " + MAX_PER_ITEM + " per order");
                        total = MAX_PER_ITEM;
                    }
                    merged.put(item.getId(), new Line(item.getId(), item.getName(), total));
                }
            }
            words.clear();
            qty = 0;
        }

        /** Dish whose name contains every word (plural "s" ignored); the shortest name wins ties. */
        private Optional<MenuItem> find(String phrase) {
            String[] ws = phrase.split(" ");
            return menu.stream()
                    .filter(item -> {
                        String name = item.getName().toLowerCase(Locale.ROOT);
                        for (String w : ws) {
                            boolean hit = name.contains(w)
                                    || (w.length() > 3 && w.endsWith("s") && name.contains(w.substring(0, w.length() - 1)));
                            if (!hit) return false;
                        }
                        return true;
                    })
                    .min(Comparator.comparingInt((MenuItem i) -> i.getName().length()));
        }
    }
}
