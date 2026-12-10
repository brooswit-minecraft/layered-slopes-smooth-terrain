package io.github.brooswitminecraft.smoothslopes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * MINECRAFT-630 review (follow-up): a per-chunk surface-write cap alone still lets
 * {@code MAX_CHUNKS_PER_TICK} (16) ready chunks each spend their own full share in the same tick
 * -- 16 chunks x 16 writes = 256 aggregate Sable-hooked surface writes in one tick, exactly the
 * same exposure the per-chunk cap was meant to remove, just spread across chunks instead of
 * within one. {@code ChunkSmoothing} fixes this with a single {@code int[]} shared across every
 * chunk drained in the same tick ({@code SURFACE_WRITES_REMAINING_THIS_TICK}, reset once per tick
 * by {@code beginTick}): each chunk's own call caps itself at the REMAINING share of that one
 * counter, via the same {@link SurfaceWriteBudget#capThisCall} primitive {@link
 * SurfaceWriteBudgetTest} already covers for the single-chunk case.
 *
 * <p>This test drives that exact shared-counter policy directly (no Minecraft types, pure
 * simulation of multiple chunks' cursors plus one shared remaining-this-tick int), proving both
 * required properties: the AGGREGATE writes across every chunk active in one tick never exceed
 * the shared budget, and -- across enough simulated ticks (the counter reset fresh each time) --
 * every chunk's own surface pass still eventually finishes, none starved or dropped.
 */
class TickSurfaceWriteBudgetTest {
    private static final int CHUNK_COLUMNS = 256;
    private static final int TICK_SURFACE_WRITE_BUDGET = 16;
    private static final int CHUNKS_PER_TICK = 16; // matches SmoothSlopesListener.MAX_CHUNKS_PER_TICK

    /** One simulated tick: drains {@code cursors} in order, sharing one remaining-budget counter, stopping each chunk as soon as it runs out. */
    private static int runOneTick(int[] cursors, int tickBudget) {
        int remaining = tickBudget;
        int totalWritten = 0;
        for (int chunk = 0; chunk < cursors.length && remaining > 0; chunk++) {
            if (cursors[chunk] >= CHUNK_COLUMNS) {
                continue; // already finished; wouldn't be drained again
            }
            int limit = SurfaceWriteBudget.capThisCall(cursors[chunk], CHUNK_COLUMNS, remaining);
            int written = limit - cursors[chunk];
            cursors[chunk] = limit;
            remaining -= written;
            totalWritten += written;
        }
        return totalWritten;
    }

    @Test
    void aggregateWritesAcrossEveryChunkActiveInOneTickNeverExceedTheSharedBudget() {
        // All 16 chunks fully fresh and ready in the same tick -- the exact scenario reported:
        // MAX_CHUNKS_PER_TICK chunks, each with a full 256-column surface pass still to do.
        int[] cursors = new int[CHUNKS_PER_TICK];
        int writtenThisTick = runOneTick(cursors, TICK_SURFACE_WRITE_BUDGET);
        assertEquals(TICK_SURFACE_WRITE_BUDGET, writtenThisTick,
                "the whole tick's combined surface writes, across every chunk, must not exceed the shared budget");
    }

    @Test
    void mostChunksMakeNoProgressAtAllOnceTheSharedBudgetIsExhaustedByEarlierOnes() {
        int[] cursors = new int[CHUNKS_PER_TICK];
        runOneTick(cursors, TICK_SURFACE_WRITE_BUDGET);
        // With a 16-write shared budget and 16 chunks each wanting a full 256, only the first
        // chunk(s) drained get any writes at all this tick -- the rest stay at cursor 0, to be
        // drained again (still not done) on a later tick, never silently dropped.
        assertEquals(TICK_SURFACE_WRITE_BUDGET, cursors[0], "the first-drained chunk gets the whole budget here");
        for (int chunk = 1; chunk < cursors.length; chunk++) {
            assertEquals(0, cursors[chunk], "a later chunk in the same tick gets none of the already-exhausted budget");
        }
    }

    @Test
    void everyChunksSurfacePassEventuallyFinishesAcrossEnoughTicksNoneDroppedOrStarved() {
        int[] cursors = new int[CHUNKS_PER_TICK];
        int ticks = 0;
        while (!allDone(cursors)) {
            runOneTick(cursors, TICK_SURFACE_WRITE_BUDGET);
            ticks++;
            assertTrue(ticks <= 100_000, "must actually terminate");
        }
        for (int chunk = 0; chunk < cursors.length; chunk++) {
            assertEquals(CHUNK_COLUMNS, cursors[chunk], "every chunk's own surface pass must fully finish, none starved");
        }
        // Total work is CHUNKS_PER_TICK * CHUNK_COLUMNS, at TICK_SURFACE_WRITE_BUDGET per tick.
        assertEquals((CHUNKS_PER_TICK * CHUNK_COLUMNS) / TICK_SURFACE_WRITE_BUDGET, ticks);
    }

    private static boolean allDone(int[] cursors) {
        for (int cursor : cursors) {
            if (cursor < CHUNK_COLUMNS) {
                return false;
            }
        }
        return true;
    }
}
