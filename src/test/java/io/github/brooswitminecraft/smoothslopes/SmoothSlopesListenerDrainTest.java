package io.github.brooswitminecraft.smoothslopes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * MINECRAFT-619 live findings: {@link SmoothSlopesListener#onLevelTick} must never (a) drain its
 * whole per-level queue in one tick -- pregeneration/fast exploration can enqueue arbitrarily many
 * chunks between ticks, and processing all of them synchronously recreates the exact
 * ServerHangWatchdog risk an earlier version actually hit -- or (b) process (or drop) a queued
 * position whose chunk has unloaded again before its turn (Wroosbit review): processing it anyway
 * forces a reload from the main thread, the same blocking risk; dropping it means a genuinely new
 * chunk is never smoothed at all, since a later ordinary reload is not {@code isNewChunk()}. This
 * exercises {@link SmoothSlopesListener#drain} directly against a plain queue and a fake
 * readiness predicate, with no Minecraft types involved at all.
 */
class SmoothSlopesListenerDrainTest {
    @Test
    void processesAtMostTheProcessingBoundWhenMoreReadyWorkIsQueued() {
        Deque<Integer> queue = new ArrayDeque<>(List.of(1, 2, 3, 4, 5));
        List<Integer> processed = new ArrayList<>();

        int count = SmoothSlopesListener.drain(queue, 3, 100, always -> true, processed::add);

        assertEquals(3, count);
        assertEquals(List.of(1, 2, 3), processed);
        assertEquals(List.of(4, 5), new ArrayList<>(queue), "the remainder must stay queued, not be dropped");
    }

    @Test
    void processesEverythingWhenFewerThanTheBoundIsQueued() {
        Deque<Integer> queue = new ArrayDeque<>(List.of(1, 2));
        List<Integer> processed = new ArrayList<>();

        int count = SmoothSlopesListener.drain(queue, 16, 64, always -> true, processed::add);

        assertEquals(2, count);
        assertEquals(List.of(1, 2), processed);
        assertEquals(List.of(), new ArrayList<>(queue));
    }

    @Test
    void anEmptyQueueProcessesNothing() {
        Deque<Integer> queue = new ArrayDeque<>();
        List<Integer> processed = new ArrayList<>();

        int count = SmoothSlopesListener.drain(queue, 16, 64, always -> true, processed::add);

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
            SmoothSlopesListener.drain(queue, SmoothSlopesListener.MAX_CHUNKS_PER_TICK,
                    SmoothSlopesListener.MAX_CHUNKS_INSPECTED_PER_TICK, always -> true, processed::add);
            calls++;
            if (calls > 100) {
                throw new AssertionError("drain never emptied the queue");
            }
        }
        assertEquals(40, processed.size());
    }

    @Test
    void anItemThatIsNotYetReadyIsNeitherProcessedNorDropped() {
        Deque<Integer> queue = new ArrayDeque<>(List.of(1, 2, 3));
        Set<Integer> notReadyYet = Set.of(2);
        List<Integer> processed = new ArrayList<>();

        int count = SmoothSlopesListener.drain(queue, 16, 64, item -> !notReadyYet.contains(item), processed::add);

        assertEquals(2, count);
        assertEquals(List.of(1, 3), processed, "only the ready items were processed");
        assertEquals(List.of(2), new ArrayList<>(queue), "the not-ready item went back on the queue, not dropped");
    }

    @Test
    void aNotReadyItemIsRetriedOnATickWhereItBecomesReady() {
        Deque<Integer> queue = new ArrayDeque<>(List.of(1, 2, 3));
        boolean[] chunkTwoLoaded = {false};
        List<Integer> processed = new ArrayList<>();

        SmoothSlopesListener.drain(queue, 16, 64, item -> item != 2 || chunkTwoLoaded[0], processed::add);
        assertEquals(List.of(1, 3), processed, "2 was deferred, not processed, while its chunk was unloaded");
        assertEquals(List.of(2), new ArrayList<>(queue));

        chunkTwoLoaded[0] = true; // the chunk loads again before the next tick's drain
        SmoothSlopesListener.drain(queue, 16, 64, item -> item != 2 || chunkTwoLoaded[0], processed::add);

        assertEquals(List.of(1, 3, 2), processed, "2 was finally processed once its chunk became ready, never dropped");
        assertTrue(queue.isEmpty());
    }

    @Test
    void inspectionIsBoundedSeparatelyFromProcessingSoAnUnreadyBacklogCannotMakeATickExpensive() {
        // An enormous backlog that is entirely not-ready yet must not make one tick inspect all of
        // it -- only up to maxInspected positions are even checked, the rest wait for a later tick.
        Deque<Integer> queue = new ArrayDeque<>();
        for (int i = 0; i < 1000; i++) {
            queue.add(i);
        }
        List<Integer> processed = new ArrayList<>();

        int count = SmoothSlopesListener.drain(queue, 16, 64, always -> false, processed::add);

        assertEquals(0, count);
        assertEquals(1000, queue.size(), "every item is preserved, just not inspected past the bound");
    }
}
