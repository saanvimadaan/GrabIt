package com.grabit.util;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * INTER-THREAD COMMUNICATION: the classic bounded buffer (producer-consumer) built by hand with
 * wait(), notify() and a GUARDED BLOCK.
 *
 * Rules that make it correct:
 *   1. Every method is synchronized, so the buffer's own monitor (intrinsic lock) protects the queue.
 *   2. wait() is always called inside a {@code while} loop that re-checks the condition. A woken thread
 *      may find that somebody else already took the slot (spurious wake-ups exist too).
 *   3. Producers and consumers wait on the SAME monitor for DIFFERENT conditions (full / empty), so we
 *      call notifyAll(): notify() could wake a thread of the wrong kind and the wake-up would be lost.
 *
 * GENERICS: {@code BoundedBuffer<T>} holds any element type.
 */
public class BoundedBuffer<T> {

    private final Deque<T> queue = new ArrayDeque<>();
    private final int capacity;

    public BoundedBuffer(int capacity) {
        if (capacity < 1) {
            throw new IllegalArgumentException("capacity must be at least 1");
        }
        this.capacity = capacity;
    }

    /** Blocks (state WAITING) while the buffer is full. */
    public synchronized void put(T item) throws InterruptedException {
        while (queue.size() == capacity) {          // guarded block: the guard is "there is room"
            wait();
        }
        queue.addLast(item);
        notifyAll();                                // a consumer may be waiting for an item
    }

    /** Never blocks: returns false when full. Used by threads that must not stall (they hold a lock). */
    public synchronized boolean offer(T item) {
        if (queue.size() == capacity) {
            return false;
        }
        queue.addLast(item);
        notifyAll();
        return true;
    }

    /** Blocks (state WAITING) while the buffer is empty. */
    public synchronized T take() throws InterruptedException {
        while (queue.isEmpty()) {                   // guarded block: the guard is "there is something to take"
            wait();
        }
        T item = queue.removeFirst();
        notifyAll();                                // a producer may be waiting for room
        return item;
    }

    public synchronized int size() {
        return queue.size();
    }

    public int capacity() {
        return capacity;
    }
}
