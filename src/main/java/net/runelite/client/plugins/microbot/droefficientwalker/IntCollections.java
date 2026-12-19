package net.runelite.client.plugins.microbot.droefficientwalker;

import java.util.Arrays;
import java.util.function.IntFunction;

/**
 * Primitive int collections for the route planners. The client no longer ships fastutil, and the
 * planners search up to millions of tiles, so boxed java.util maps would cost too much memory and time.
 * Open addressing with linear probing; no removal, which the planners never need.
 */
public final class IntCollections {
    private IntCollections() {
    }

    private static int slot(int key, int mask) {
        int hash = key * 0x9E3779B9;
        return (hash ^ hash >>> 16) & mask;
    }

    /** int to int map; {@link #get} returns the default return value (0 unless set) for a missing key. */
    public static final class IntIntMap {
        private int[] keys = new int[16];
        private int[] values = new int[16];
        private boolean[] used = new boolean[16];
        private int size;
        private int missing;

        public void defaultReturnValue(int value) {
            this.missing = value;
        }

        public int size() {
            return size;
        }

        public int get(int key) {
            int mask = keys.length - 1;
            for (int i = slot(key, mask); used[i]; i = i + 1 & mask) {
                if (keys[i] == key) return values[i];
            }
            return missing;
        }

        public void put(int key, int value) {
            int mask = keys.length - 1;
            int i = slot(key, mask);
            for (; used[i]; i = i + 1 & mask) {
                if (keys[i] == key) {
                    values[i] = value;
                    return;
                }
            }
            keys[i] = key;
            values[i] = value;
            used[i] = true;
            if (++size * 4 > keys.length * 3) grow();
        }

        private void grow() {
            int[] oldKeys = keys;
            int[] oldValues = values;
            boolean[] oldUsed = used;
            keys = new int[oldKeys.length * 2];
            values = new int[keys.length];
            used = new boolean[keys.length];
            int mask = keys.length - 1;
            for (int j = 0; j < oldKeys.length; j++) {
                if (!oldUsed[j]) continue;
                int i = slot(oldKeys[j], mask);
                while (used[i]) i = i + 1 & mask;
                keys[i] = oldKeys[j];
                values[i] = oldValues[j];
                used[i] = true;
            }
        }
    }

    /** int to object map; {@link #get} returns null for a missing key. Null values are not supported. */
    public static final class IntObjectMap<V> {
        private int[] keys = new int[16];
        private Object[] values = new Object[16];
        private int size;

        public int size() {
            return size;
        }

        public boolean isEmpty() {
            return size == 0;
        }

        @SuppressWarnings("unchecked")
        public V get(int key) {
            int mask = keys.length - 1;
            for (int i = slot(key, mask); values[i] != null; i = i + 1 & mask) {
                if (keys[i] == key) return (V) values[i];
            }
            return null;
        }

        public void put(int key, V value) {
            if (value == null) throw new IllegalArgumentException("null value");
            int mask = keys.length - 1;
            int i = slot(key, mask);
            for (; values[i] != null; i = i + 1 & mask) {
                if (keys[i] == key) {
                    values[i] = value;
                    return;
                }
            }
            keys[i] = key;
            values[i] = value;
            if (++size * 4 > keys.length * 3) grow();
        }

        public V computeIfAbsent(int key, IntFunction<V> factory) {
            V value = get(key);
            if (value == null) {
                value = factory.apply(key);
                put(key, value);
            }
            return value;
        }

        private void grow() {
            int[] oldKeys = keys;
            Object[] oldValues = values;
            keys = new int[oldKeys.length * 2];
            values = new Object[keys.length];
            int mask = keys.length - 1;
            for (int j = 0; j < oldKeys.length; j++) {
                if (oldValues[j] == null) continue;
                int i = slot(oldKeys[j], mask);
                while (values[i] != null) i = i + 1 & mask;
                keys[i] = oldKeys[j];
                values[i] = oldValues[j];
            }
        }
    }

    /** int set. */
    public static final class IntSet {
        private final IntIntMap members = new IntIntMap();

        public void add(int value) {
            members.put(value, 1);
        }

        public boolean contains(int value) {
            return members.get(value) == 1;
        }
    }

    /** Growable int FIFO ring buffer. */
    public static final class IntQueue {
        private int[] items = new int[16];
        private int head;
        private int size;

        public boolean isEmpty() {
            return size == 0;
        }

        public void enqueue(int value) {
            if (size == items.length) {
                int[] grown = Arrays.copyOfRange(items, head, head + items.length * 2);
                System.arraycopy(items, 0, grown, items.length - head, head);
                items = grown;
                head = 0;
            }
            items[(head + size++) & items.length - 1] = value;
        }

        public int firstInt() {
            if (size == 0) throw new IllegalStateException("empty queue");
            return items[head];
        }

        public int dequeueInt() {
            int value = firstInt();
            head = head + 1 & items.length - 1;
            size--;
            return value;
        }
    }
}
