package io.github.brooswitminecraft.smoothslopes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * MINECRAFT-630 Zippy acceptance: {@code CHUNK_STEP_BUDGET} (256) happened to equal the surface
 * pass's own 256-column total, so without {@link SurfaceWriteBudget}'s own smaller cap, an entire
 * chunk's worth of expensive block writes (observed: each one costly with Sable coinstalled,
 * which hooks every block change) still landed in a single call. These tests exercise the single-
 * chunk case of {@code ChunkSmoothing}'s actual production cap (256 surface columns, a 16-write
 * budget -- the exact constants it uses, now shared per LEVEL per TICK rather than per chunk; see
 * {@link TickSurfaceWriteBudgetTest} for the multi-chunk aggregate case {@code
 * TICK_SURFACE_WRITE_BUDGET} exists for) through {@link SurfaceWriteBudget#capThisCall}, proving
 * it yields (never allows more than 16 writes per call) and still eventually finishes (repeated
 * calls write all 256 exactly once, in order, across more than one call -- i.e. spanning more than
 * one tick, never dropping any).
 */
class SurfaceWriteBudgetTest {
    private static final int CHUNK_COLUMNS = 256;
    private static final int SURFACE_STEP_BUDGET = 16;

    @Test
    void oneCallNeverWritesMoreThanTheSurfaceBudgetEvenWithTheFullChunkBudgetAvailable() {
        List<Integer> written = new ArrayList<>();
        int cursor = 0;
        int limit = SurfaceWriteBudget.capThisCall(cursor, CHUNK_COLUMNS, SURFACE_STEP_BUDGET);
        while (cursor < limit) {
            written.add(cursor);
            cursor++;
        }
        assertEquals(16, written.size(), "must yield well below a whole chunk's 256 columns, even though the shared chunk budget is also 256");
        assertEquals(16, cursor);
    }

    @Test
    void aSingleChunksSurfacePassSpansMultipleCallsNotJustOne() {
        int cursor = 0;
        int calls = 0;
        while (cursor < CHUNK_COLUMNS) {
            int limit = SurfaceWriteBudget.capThisCall(cursor, CHUNK_COLUMNS, SURFACE_STEP_BUDGET);
            assertTrue(limit > cursor, "must make forward progress every call");
            cursor = limit;
            calls++;
            assertTrue(calls <= 1000, "must actually terminate");
        }
        assertTrue(calls > 1, "one chunk's own surface pass must take more than a single call/tick -- the exact regression reported live");
        assertEquals(16, calls, "256 columns at 16 per call");
    }

    @Test
    void repeatedCallsEventuallyWriteEveryColumnExactlyOnceInOrder() {
        List<Integer> written = new ArrayList<>();
        int cursor = 0;
        int calls = 0;
        while (cursor < CHUNK_COLUMNS) {
            int limit = SurfaceWriteBudget.capThisCall(cursor, CHUNK_COLUMNS, SURFACE_STEP_BUDGET);
            for (int column = cursor; column < limit; column++) {
                written.add(column);
            }
            cursor = limit;
            calls++;
            assertTrue(calls <= 1000, "must actually terminate");
        }
        List<Integer> expected = new ArrayList<>();
        for (int i = 0; i < CHUNK_COLUMNS; i++) {
            expected.add(i);
        }
        assertEquals(expected, written, "every surface column exactly once, in order, none skipped or duplicated");
    }

    @Test
    void aCapLargerThanTheRemainingColumnsNeverOverruns() {
        assertEquals(CHUNK_COLUMNS, SurfaceWriteBudget.capThisCall(CHUNK_COLUMNS - 5, CHUNK_COLUMNS, 1000));
    }
}
