package com.grabit.demo;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.ListIterator;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Queue;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/** UNITS V: collections, choosing the right one, Iterator/ListIterator, Comparable/Comparator, Collections utilities. */
public class CollectionsDemo {

    public static void run() {
        choosing();
        maps();
        queues();
        iterators();
        records();
    }

    static void choosing() {
        Demo.title("Collections: choosing the right one for GrabIt");
        List<String> menuList = new ArrayList<>(List.of("Chai", "Samosa", "Maggi"));
        System.out.println("ArrayList    (fast get(i), the menu list)         : " + menuList + " -> " + menuList.get(1));

        LinkedList<String> pickupLine = new LinkedList<>(List.of("GB-101", "GB-102"));
        pickupLine.addFirst("GB-100");
        pickupLine.removeLast();
        System.out.println("LinkedList   (cheap add/remove at the ends)       : " + pickupLine);

        List<String> raw = List.of("Samosa", "Chai", "Maggi", "Chai", "Burger");
        Set<String> hash = new HashSet<>(raw);
        Set<String> linked = new LinkedHashSet<>(raw);
        Set<String> tree = new TreeSet<>(raw);
        System.out.println("HashSet      (no duplicates, no promised order)   : " + hash.size() + " items");
        System.out.println("LinkedHashSet(no duplicates, insertion order)     : " + linked);
        System.out.println("TreeSet      (no duplicates, sorted)              : " + tree + "  first=" + ((TreeSet<String>) tree).first());
    }

    static void maps() {
        Demo.title("Maps: HashMap, LinkedHashMap, TreeMap");
        Map<String, Integer> stock = new HashMap<>();
        stock.put("B01", 150);
        stock.put("S01", 80);
        stock.merge("B01", -2, Integer::sum);
        stock.putIfAbsent("D01", 50);
        System.out.println("HashMap       id -> portions (O(1) lookup)       : B01=" + stock.get("B01") + ", size=" + stock.size());

        Map<String, Integer> insertion = new LinkedHashMap<>();
        insertion.put("tea", 1);
        insertion.put("chai", 2);
        insertion.put("coffee", 3);
        System.out.println("LinkedHashMap (remembers insertion order)        : " + insertion);
        System.out.println("TreeMap       (sorted by key)                     : " + new TreeMap<>(insertion));
        TreeMap<Integer, String> byPrice = new TreeMap<>(Map.of(12, "Chai", 30, "Jamun", 70, "Thali"));
        System.out.println("TreeMap range : floorKey(40)=" + byPrice.floorKey(40) + ", ceilingEntry(40)=" + byPrice.ceilingEntry(40)
                + ", headMap(30)=" + byPrice.headMap(30));
        for (Map.Entry<String, Integer> e : stock.entrySet()) {
            if (e.getKey().equals("D01")) System.out.println("entrySet loop : " + e.getKey() + " -> " + e.getValue());
        }
    }

    static void queues() {
        Demo.title("Queue, Deque, PriorityQueue");
        Queue<String> line = new LinkedList<>();       // FIFO: first in, first out
        line.offer("GB-101");
        line.offer("GB-102");
        System.out.println("Queue         peek=" + line.peek() + " poll=" + line.poll() + " left=" + line);

        Deque<String> undo = new ArrayDeque<>();       // used as a stack: last in, first out
        undo.push("added Chai");
        undo.push("added Samosa");
        System.out.println("Deque (stack) pop -> " + undo.pop() + ", then peek -> " + undo.peek());
        undo.addLast("tail item");
        System.out.println("Deque (both ends) first=" + undo.peekFirst() + " last=" + undo.peekLast());

        PriorityQueue<int[]> byPrep = new PriorityQueue<>((u, v) -> Integer.compare(u[1], v[1]));
        byPrep.add(new int[]{101, 8});
        byPrep.add(new int[]{102, 2});
        byPrep.add(new int[]{103, 5});
        StringBuilder order = new StringBuilder();
        while (!byPrep.isEmpty()) {
            order.append("GB-").append(byPrep.poll()[0]).append(' ');
        }
        System.out.println("PriorityQueue shortest job first                  : " + order.toString().trim());
    }

    static void iterators() {
        Demo.title("Iterator and ListIterator");
        List<Integer> qty = new ArrayList<>(List.of(1, 0, 3, 0, 2));
        Iterator<Integer> it = qty.iterator();
        while (it.hasNext()) {
            if (it.next() == 0) {
                it.remove();                              // the only safe way to remove while looping
            }
        }
        System.out.println("Iterator.remove() dropped the zeros : " + qty);
        try {
            for (Integer q : qty) {
                if (q == 1) qty.remove(q);                 // modifying the list inside a for-each
            }
        } catch (java.util.ConcurrentModificationException e) {
            System.out.println("for-each + list.remove() -> " + e.getClass().getSimpleName() + " (fail-fast)");
        }
        List<String> tokens = new ArrayList<>(List.of("GB-101", "GB-102", "GB-103"));
        ListIterator<String> li = tokens.listIterator();
        while (li.hasNext()) {
            int position = li.nextIndex() + 1;            // 1-based place in the line, as the queue page shows
            String token = li.next();
            li.set(token + " (#" + position + ")");        // ListIterator can also REPLACE and ADD
        }
        System.out.print("ListIterator backwards                : ");
        while (li.hasPrevious()) {
            System.out.print(li.previous() + "  ");
        }
        System.out.println();
    }

    // ---------------------------------------------------------------- record management with Comparable / Comparator

    /** A record is a compact immutable class. Comparable gives it ONE natural order (by roll number). */
    record Student(int roll, String name, String branch, double cgpa) implements Comparable<Student> {
        @Override
        public int compareTo(Student other) {
            return Integer.compare(roll, other.roll);
        }
    }

    static void records() {
        Demo.title("Record management: Comparable, Comparator, Collections utilities");
        List<Student> students = new ArrayList<>(List.of(
                new Student(31, "Meera", "CSE", 8.9),
                new Student(12, "Aarav", "ECE", 7.4),
                new Student(27, "Diya", "CSE", 9.1),
                new Student(5, "Kabir", "ECE", 7.4),
                new Student(40, "Riya", "IT", 8.2)));

        Collections.sort(students);                         // natural order: Comparable
        System.out.println("by roll (Comparable)          : " + names(students));

        students.sort(Comparator.comparing(Student::name));  // Comparator: any other order, chosen at the call
        System.out.println("by name                       : " + names(students));

        students.sort(Comparator.comparingDouble(Student::cgpa).reversed().thenComparing(Student::name));
        System.out.println("by CGPA desc, then name       : " + names(students));

        students.sort(Comparator.comparing(Student::branch).thenComparing(Student::cgpa, Comparator.reverseOrder()));
        System.out.println("by branch, CGPA desc          : " + names(students));

        System.out.println("Collections.max (by CGPA)     : " + Collections.max(students, Comparator.comparingDouble(Student::cgpa)).name());
        System.out.println("Collections.min (by roll)     : " + Collections.min(students).name());
        List<String> branches = new ArrayList<>();
        students.forEach(s -> branches.add(s.branch()));
        System.out.println("Collections.frequency(CSE)    : " + Collections.frequency(branches, "CSE"));
        Collections.reverse(students);
        Collections.swap(students, 0, students.size() - 1);
        System.out.println("after reverse + swap          : " + names(students));
        Collections.shuffle(students, new java.util.Random(7));
        Collections.sort(students);
        int found = Collections.binarySearch(students, new Student(27, "", "", 0));   // list must be sorted first
        System.out.println("binarySearch(roll 27) index   : " + found + " -> " + students.get(found).name());
        List<Student> readOnly = Collections.unmodifiableList(students);
        try {
            readOnly.add(new Student(1, "X", "X", 0));
        } catch (UnsupportedOperationException e) {
            System.out.println("unmodifiableList.add()        : " + e.getClass().getSimpleName());
        }
        TreeSet<Student> byCgpaSet = new TreeSet<>(Comparator.comparingDouble(Student::cgpa).thenComparing(Student::roll));
        byCgpaSet.addAll(students);
        System.out.println("TreeSet with a Comparator     : lowest=" + byCgpaSet.first().name() + ", highest=" + byCgpaSet.last().name());
    }

    private static List<String> names(List<Student> list) {
        List<String> out = new ArrayList<>();
        for (Student s : list) out.add(s.name());
        return out;
    }
}
