package net.runelite.client.plugins.microbot.droefficientwalker;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;

class IntCollectionsTest {
    @Test
    void matchesJavaUtilAcrossGrowthAndWrapAround() {
        Random random = new Random(7);
        Map<Integer, Integer> expected = new HashMap<>();
        IntCollections.IntIntMap ints = new IntCollections.IntIntMap();
        ints.defaultReturnValue(Integer.MAX_VALUE);
        IntCollections.IntObjectMap<Integer> objects = new IntCollections.IntObjectMap<>();
        IntCollections.IntSet set = new IntCollections.IntSet();
        ArrayDeque<Integer> expectedQueue = new ArrayDeque<>();
        IntCollections.IntQueue queue = new IntCollections.IntQueue();

        for (int step = 0; step < 200_000; step++) {
            int key = random.nextInt(50_000) - 25_000;
            int value = random.nextInt();
            expected.put(key, value);
            ints.put(key, value);
            objects.put(key, value);
            set.add(key);
            queue.enqueue(key);
            expectedQueue.add(key);
            if (random.nextInt(3) == 0) assertEquals((int) expectedQueue.poll(), queue.dequeueInt());
        }

        assertEquals(expected.size(), ints.size());
        for (int key = -25_000; key < 25_000; key++) {
            Integer value = expected.get(key);
            assertEquals(value == null ? Integer.MAX_VALUE : value, ints.get(key));
            assertEquals(value, objects.get(key));
            assertEquals(value != null, set.contains(key));
        }
        assertNull(objects.get(99_999));
        while (!expectedQueue.isEmpty()) assertEquals((int) expectedQueue.poll(), queue.dequeueInt());
        assertTrue(queue.isEmpty());
    }
}
