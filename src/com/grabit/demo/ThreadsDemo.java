package com.grabit.demo;

import com.grabit.util.BoundedBuffer;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** UNITS VI to IX: program/process/thread, Thread and Runnable, life-cycle, synchronization, wait/notify. */
public class ThreadsDemo {

    public static void run() throws Exception {
        lifecycle();
        allStates();
        daemonAndPriority();
        sequentialVersusConcurrent();
        raceCondition();
        visibility();
        producerConsumer();
    }

    static void lifecycle() throws InterruptedException {
        Demo.title("Threads: Runnable, start(), sleep(), join(), interrupt()");
        System.out.println("Program = file on disk. Process = running program with its own memory. Thread = one path of execution inside a process.");
        System.out.println("main runs in thread: " + Thread.currentThread().getName());

        Runnable cook = () -> {
            try {
                Thread.sleep(300);
                System.out.println("  " + Thread.currentThread().getName() + " finished cooking");
            } catch (InterruptedException e) {
                System.out.println("  " + Thread.currentThread().getName() + " was interrupted while sleeping");
            }
        };
        Thread t = new Thread(cook, "cook-1");
        System.out.println("after new        : " + t.getState());
        t.start();                                  // start() makes a NEW thread; calling run() would just run on main
        Thread.sleep(80);
        System.out.println("while sleeping   : " + t.getState());
        t.join();                                   // main waits here until cook-1 is done
        System.out.println("after join       : " + t.getState());

        Thread t2 = new Thread(cook, "cook-2");
        t2.start();
        Thread.sleep(50);
        t2.interrupt();                             // wakes the sleeper with an InterruptedException
        t2.join();
    }

    /** Shows every Thread.State at least once. */
    static void allStates() throws InterruptedException {
        Demo.title("Thread life-cycle: NEW, RUNNABLE, BLOCKED, WAITING, TIMED_WAITING, TERMINATED");
        Object lock = new Object();
        Thread waiter = new Thread(() -> {
            synchronized (lock) {
                try {
                    lock.wait();                    // WAITING: until somebody calls notify()
                } catch (InterruptedException ignored) { }
            }
        }, "waiter");
        Thread sleeper = new Thread(() -> {
            try {
                Thread.sleep(400);                  // TIMED_WAITING
            } catch (InterruptedException ignored) { }
        }, "sleeper");
        Thread spinner = new Thread(() -> {
            long end = System.currentTimeMillis() + 300;
            while (System.currentTimeMillis() < end) { /* busy */ }   // RUNNABLE
        }, "spinner");
        Thread blocked;
        System.out.println("waiter  before start : " + waiter.getState());
        waiter.start();
        sleeper.start();
        spinner.start();
        Thread.sleep(100);
        System.out.println("waiter  in wait()    : " + waiter.getState());
        System.out.println("sleeper in sleep()   : " + sleeper.getState());
        System.out.println("spinner computing    : " + spinner.getState());

        synchronized (lock) {                       // main now owns the lock...
            blocked = new Thread(() -> {
                synchronized (lock) { /* needs the lock main is holding */ }
            }, "blocked");
            blocked.start();
            Thread.sleep(100);
            System.out.println("blocked wants a lock : " + blocked.getState());   // BLOCKED
            lock.notify();                          // wake the waiter (it must re-acquire the lock first)
        }
        waiter.join();
        sleeper.join();
        spinner.join();
        blocked.join();
        System.out.println("all finished         : " + waiter.getState() + " / " + blocked.getState());
    }

    static void daemonAndPriority() throws InterruptedException {
        Demo.title("Daemon threads and priorities");
        Thread daemon = new Thread(() -> {
            while (true) {
                try {
                    Thread.sleep(1000);
                } catch (InterruptedException e) {
                    return;
                }
            }
        }, "background-announcer");
        daemon.setDaemon(true);                      // the JVM may exit even though this loop never ends
        daemon.setPriority(Thread.MIN_PRIORITY);     // only a HINT to the scheduler, never a guarantee
        daemon.start();
        System.out.println("daemon=" + daemon.isDaemon() + " priority=" + daemon.getPriority()
                + " (MIN=" + Thread.MIN_PRIORITY + ", NORM=" + Thread.NORM_PRIORITY + ", MAX=" + Thread.MAX_PRIORITY + ")");
        System.out.println("main is a user thread, daemon=" + Thread.currentThread().isDaemon()
                + ", the JVM waits for user threads only. GrabIt's cooks and the announcer are daemons.");
    }

    static void sequentialVersusConcurrent() throws InterruptedException {
        Demo.title("Sequential versus concurrent execution");
        int dishes = 4;
        long start = System.nanoTime();
        for (int i = 0; i < dishes; i++) {
            Thread.sleep(150);                       // one cook, one dish after the other
        }
        long sequential = (System.nanoTime() - start) / 1_000_000;

        start = System.nanoTime();
        List<Thread> cooks = new ArrayList<>();
        for (int i = 0; i < dishes; i++) {
            Thread c = new Thread(() -> {
                try {
                    Thread.sleep(150);
                } catch (InterruptedException ignored) { }
            });
            cooks.add(c);
            c.start();
        }
        for (Thread c : cooks) c.join();
        long concurrent = (System.nanoTime() - start) / 1_000_000;
        System.out.println("4 dishes, 1 cook  (sequential): " + sequential + " ms");
        System.out.println("4 dishes, 4 cooks (concurrent): " + concurrent + " ms");
        System.out.println("Concurrency = several tasks IN PROGRESS together (can even happen on one core by time slicing).");
        System.out.println("Parallelism = several tasks running AT THE SAME INSTANT on different cores (here: " + Runtime.getRuntime().availableProcessors() + " cores available).");
    }

    static class Counter {
        int plain;
        int value;

        /** Not synchronized: read, (maybe pause), write. Two threads can both read 7 and both write 8. */
        void bumpUnsafe() {
            int seen = plain;                       // 1. read
            if ((seen & 15) == 0) {
                Thread.yield();                     // lets another thread in between read and write, even on one CPU core
            }
            plain = seen + 1;                       // 2. write (the other thread's update is overwritten = "lost")
        }

        synchronized void increment() { value++; }
    }

    static void raceCondition() throws InterruptedException {
        Demo.title("Race condition, critical section, synchronized, atomicity");
        Counter unsafe = new Counter();
        Counter safe = new Counter();
        AtomicInteger atomic = new AtomicInteger();
        Runnable work = () -> {
            for (int i = 0; i < 100_000; i++) {
                unsafe.bumpUnsafe();            // read-modify-write is NOT atomic -> lost updates
                safe.increment();               // synchronized method: only one thread inside at a time
                atomic.incrementAndGet();       // lock-free atomic
            }
        };
        List<Thread> workers = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            Thread w = new Thread(work);
            workers.add(w);
            w.start();
        }
        for (Thread w : workers) w.join();
        System.out.println("expected 400000 | plain int: " + unsafe.plain + " (less: updates were lost)"
                + " | synchronized: " + safe.value + " | AtomicInteger: " + atomic.get());
    }

    private static volatile boolean closing = false;

    static void visibility() throws InterruptedException {
        Demo.title("Visibility: volatile");
        Thread watcher = new Thread(() -> {
            long spins = 0;
            while (!closing) {                    // without volatile this loop may never see the change
                spins++;
            }
            System.out.println("  watcher saw closing=true after " + (spins > 0 ? "some" : "no") + " spins");
        });
        watcher.start();
        Thread.sleep(100);
        closing = true;                           // volatile write: immediately visible to other threads
        watcher.join();
    }

    static void producerConsumer() throws InterruptedException {
        Demo.title("Inter-thread communication: wait(), notifyAll(), producer-consumer");
        BoundedBuffer<String> shelf = new BoundedBuffer<>(2);        // the "ready shelf" holds only 2 trays
        Thread cook = new Thread(() -> {
            try {
                for (int i = 1; i <= 5; i++) {
                    shelf.put("tray-" + i);                           // blocks while the shelf is full
                    System.out.println("  cook   put  tray-" + i + "   (shelf size " + shelf.size() + ")");
                }
            } catch (InterruptedException ignored) { }
        }, "cook");
        Thread waiter = new Thread(() -> {
            try {
                for (int i = 1; i <= 5; i++) {
                    Thread.sleep(120);                                // the waiter is slower than the cook
                    System.out.println("  waiter took " + shelf.take());   // blocks while the shelf is empty
                }
            } catch (InterruptedException ignored) { }
        }, "waiter");
        cook.start();
        waiter.start();
        cook.join();
        waiter.join();
        System.out.println("The cook was forced to wait whenever the shelf was full. GrabIt's announcer thread uses the same buffer.");
    }
}
