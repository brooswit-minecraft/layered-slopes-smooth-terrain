package io.github.brooswitminecraft.smoothslopes;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * MINECRAFT-619 live finding: {@link SmoothSlopesListener#onLevelTick} must never drain its whole
 * per-level queue in one tick -- pregeneration/fast exploration can enqueue arbitrarily many
 * chunks between ticks, and processing all of them synchronously recreates the exact
 * ServerHangWatchdog risk the earlier unbounded version actually hit. This exercises
 * {@link SmoothSlopesListener#drain} directly against a plain queue, with no Minecraft types
 * involved at all.
 */
class SmoothSlopesListenerDrainTest {
    @Test
    void processesAtMostTheBoundWhenMoreIsQueued() {
        Deque<Integer> queue = new ArrayDeque<>(List.of(1, 2, 3, 4, 5));
        List<Integer> processed = new ArrayList<>();

        int count = SmoothSlopesListener.drain(queue, 3, processed::add);

        assertEquals(3, count);
        assertEquals(List.of(1, 2, 3), processed);
        assertEquals(List.of(4, 5), new ArrayList<>(queue), "the remainder must stay queued, not be dropped");
    }

    @Test
    void processesEverythingWhenFewerThanTheBoundIsQueued() {
        Deque<Integer> queue = new ArrayDeque<>(List.of(1, 2));
        List<Integer> processed = new ArrayList<>();

        int count = SmoothSlopesListener.drain(queue, 16, processed::add);

        assertEquals(2, count);
        assertEquals(List.of(1, 2), processed);
        assertEquals(List.of(), new ArrayList<>(queue));
    }

    @Test
    void anEmptyQueueProcessesNothing() {
        Deque<Integer> queue = new ArrayDeque<>();
        List<Integer> processed = new ArrayList<>();

        int count = SmoothSlopesListener.drain(queue, 16, processed::add);

        assertEquals(0, count);
        assertEquals(List.of(), processed);
    }

    @Test
    void repeatedBoundedCallsEventuallyDrainAQueueLargerThanTheBound() {
        // The remainder left behind by one bounded call must itself be fully drainable across
        // further calls -- nothing silently stuck forever.
        Deque<Integer> queue = new ArrayDeque<>();
        for (int i = 0; i < 40; i++) {
            queue.add(i);
        }
        List<Integer> processed = new ArrayList<>();

        int calls = 0;
        while (!queue.isEmpty()) {
            SmoothSlopesListener.drain(queue, SmoothSlopesListener.MAX_CHUNKS_PER_TICK, processed::add);
            calls++;
            if (calls > 100) {
                throw new AssertionError("drain never emptied the queue");
            }
        }
        assertEquals(40, processed.size());
    }
}
