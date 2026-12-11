package io.github.brooswitminecraft.smoothslopes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;

import org.junit.jupiter.api.Test;

/**
 * MINECRAFT-630 review: two corrections to the shared surface-write budget, both exercised here
 * against the real {@link TickWriteBudget} instance {@link ChunkSmoothing} itself mutates (not a
 * parallel reimplementation of its reset/consume bookkeeping -- {@code ChunkSmoothing} cannot be
 * referenced directly from this fast, no-boot test module at all: linking it pulls in Minecraft
 * types this module's classpath doesn't have, confirmed live by a {@code NoClassDefFoundError}
 * from calling even an unrelated static method on it. {@link TickWriteBudget} is the actual
 * stateful object the production code owns and mutates, extracted specifically so this module CAN
 * hold and drive that same instance):
 * <ul>
 * <li>a per-chunk cap alone still let {@code MAX_CHUNKS_PER_TICK} (16) ready chunks each spend
 * their own full share in one tick -- 256 aggregate writes, the same exposure just spread across
 * chunks. Fixed by one {@link TickWriteBudget} shared across every chunk drained in a tick.
 * <li>the budget charged once per COLUMN, not per real write -- a rising grass/snow column calls
 * {@code set} twice ({@code RISE_WITH_GRASS_CONVERSION}/{@code RISE_WITH_SNOW_CONVERSION}), so the
 * promised cap was never an actual limit on real writes. Fixed by charging the column's real cost
 * (0, 1, or 2, matching {@code ChunkSmoothing.surfaceWriteCost}) and deferring a column WHOLE --
 * cursor unchanged, nothing written -- whenever its own entire cost doesn't fit what remains,
 * exactly mirroring {@code ChunkSmoothing.stepSurfaceColumn}'s own policy.
 * </ul>
 * {@link #advanceChunk} is that same policy, pure and no-boot-testable, driving the real {@link
 * TickWriteBudget}; production's {@code stepSurfaceColumn} differs only in where the per-column
 * cost comes from (a real {@code SmoothColumnRules.Plan} there, a supplied array here).
 */
class TickSurfaceWriteBudgetTest {
    private static final int TICK_SURFACE_WRITE_BUDGET = 16; // matches ChunkSmoothing.TICK_SURFACE_WRITE_BUDGET
    private static final int CHUNKS_PER_TICK = 16; // matches SmoothSlopesListener.MAX_CHUNKS_PER_TICK

    /**
     * Advances {@code cursor} through {@code columnCosts} in order against the real,
     * shared {@code budget}: a column whose own cost doesn't fit what remains stops advancement
     * HERE, cursor unchanged and nothing charged for it -- never a partial write for a multi-write
     * column. Mirrors {@code ChunkSmoothing.stepSurfaceColumn}/{@code continueChunk} exactly.
     */
    private static int advanceChunk(int cursor, int[] columnCosts, TickWriteBudget budget) {
        while (cursor < columnCosts.length) {
            int cost = columnCosts[cursor];
            if (!budget.canAfford(cost)) {
                break; // defer this column (and the rest of this chunk, this tick) intact
            }
            budget.consume(cost);
            cursor++;
        }
        return cursor;
    }

    private static int[] uniformChunk(int columns, int costPerColumn) {
        int[] costs = new int[columns];
        Arrays.fill(costs, costPerColumn);
        return costs;
    }

    @Test
    void aggregateRealWritesAcrossEveryChunkActiveInOneTickNeverExceedTheSharedBudget() {
        TickWriteBudget budget = new TickWriteBudget(TICK_SURFACE_WRITE_BUDGET);
        int[] cursors = new int[CHUNKS_PER_TICK];
        for (int chunk = 0; chunk < CHUNKS_PER_TICK; chunk++) {
            cursors[chunk] = advanceChunk(0, uniformChunk(256, 1), budget);
        }
        int totalWritten = 0;
        for (int cursor : cursors) {
            totalWritten += cursor; // one-cost columns: cursor advance == writes charged
        }
        assertEquals(TICK_SURFACE_WRITE_BUDGET, totalWritten,
                "the whole tick's combined surface writes, across every chunk, must not exceed the shared budget");
        assertEquals(0, budget.remaining());
    }

    @Test
    void aTwoWriteColumnIsDeferredWhollyIntactWhenOnlyOneWriteRemains() {
        // column 0 costs 1 (an ordinary rise/drop), column 1 costs 2 (a rising grass/snow
        // conversion), column 2 costs 1 again.
        int[] columnCosts = {1, 2, 1};
        TickWriteBudget budget = new TickWriteBudget(1);

        int cursor = advanceChunk(0, columnCosts, budget);
        assertEquals(1, cursor, "the first, 1-write column was processed");
        assertEquals(0, budget.remaining(), "its single write was charged");

        // Resume on a later tick: 1 remaining still can't cover the 2-write column.
        budget.reset(1);
        cursor = advanceChunk(cursor, columnCosts, budget);
        assertEquals(1, cursor, "the two-write column must not move the cursor or spend anything when it doesn't fit");
        assertEquals(1, budget.remaining(), "not even partially charged for the deferred column");

        // Another later tick, now with enough (2) for the whole two-write operation at once.
        budget.reset(2);
        cursor = advanceChunk(cursor, columnCosts, budget);
        assertEquals(2, cursor, "the two-write column is applied as a whole, not split across calls");
        assertEquals(0, budget.remaining(), "both of its writes charged together, exactly once");

        budget.reset(TICK_SURFACE_WRITE_BUDGET);
        cursor = advanceChunk(cursor, columnCosts, budget);
        assertEquals(3, cursor, "the chunk's surface pass eventually finishes, including its two-write column");
    }

    @Test
    void aTwoWriteColumnNeverConsumesPartialBudgetWhenDeferredFromTheStartOfAChunk() {
        TickWriteBudget budget = new TickWriteBudget(1);
        int[] columnCosts = {2}; // only a two-write column; a 1-remaining budget can't cover any of it
        int cursor = advanceChunk(0, columnCosts, budget);
        assertEquals(0, cursor, "deferred entirely -- cursor must not move");
        assertEquals(1, budget.remaining(), "not even partially charged");
    }

    @Test
    void everyChunksSurfacePassEventuallyFinishesAcrossEnoughTicksIncludingTwoWriteColumns() {
        TickWriteBudget budget = new TickWriteBudget(TICK_SURFACE_WRITE_BUDGET);
        int[][] chunks = new int[CHUNKS_PER_TICK][];
        for (int chunk = 0; chunk < CHUNKS_PER_TICK; chunk++) {
            int[] costs = uniformChunk(256, 1);
            costs[10] = 2; // one rising grass/snow (two-write) column mixed into each chunk
            chunks[chunk] = costs;
        }
        int[] cursors = new int[CHUNKS_PER_TICK];
        int ticks = 0;
        while (!allDone(cursors, chunks)) {
            budget.reset(TICK_SURFACE_WRITE_BUDGET);
            for (int chunk = 0; chunk < CHUNKS_PER_TICK; chunk++) {
                if (cursors[chunk] >= chunks[chunk].length) {
                    continue; // already finished; wouldn't be drained again
                }
                cursors[chunk] = advanceChunk(cursors[chunk], chunks[chunk], budget);
            }
            ticks++;
            assertTrue(ticks <= 1_000_000, "must actually terminate");
        }
        for (int chunk = 0; chunk < CHUNKS_PER_TICK; chunk++) {
            assertEquals(chunks[chunk].length, cursors[chunk],
                    "every chunk's own surface pass must fully finish, none starved or dropped, two-write column included");
        }
    }

    private static boolean allDone(int[] cursors, int[][] chunks) {
        for (int chunk = 0; chunk < cursors.length; chunk++) {
            if (cursors[chunk] < chunks[chunk].length) {
                return false;
            }
        }
        return true;
    }

    /**
     * MINECRAFT-630 review (Zippy, comments 58273/58275): a real coinstalled playtest showed the
     * write-COUNT cap alone is not a truthful time bound when a coinstalled mod makes each real
     * write far more expensive than assumed. {@link TickWriteBudget#timeRemains} adds a genuine
     * wall-clock ceiling on top of the existing count; these pin down that it actually defers
     * further columns once elapsed (even with count still remaining) and that a column deferred
     * for running out of TIME still eventually resumes and completes on a later tick, the same
     * guarantee {@link #everyChunksSurfacePassEventuallyFinishesAcrossEnoughTicksIncludingTwoWriteColumns}
     * already pins down for running out of count.
     *
     * <p>MINECRAFT-630 review (task-review-opus, found on 93da708): the ceiling alone could
     * LIVELOCK a persistently busy tick -- if upstream overhead alone consistently ate the whole
     * ceiling before this was ever checked, EVERY tick would find time already expired before the
     * very first column, deferring forever with zero progress. {@link TickWriteBudget#timeRemains}
     * now exempts the first column of each tick from the ceiling specifically to prevent that; see
     * {@link #aPersistentlyBusyTickNeverLivelocksAndStillFinishesOneColumnPerTick}.
     */
    private static int advanceChunkWithTimeCeiling(int cursor, int[] columnCosts, TickWriteBudget budget, long nowNanos) {
        while (cursor < columnCosts.length) {
            int cost = columnCosts[cursor];
            if (!budget.canAfford(cost) || !budget.timeRemains(nowNanos)) {
                break; // defer this column (and the rest of this chunk, this tick) intact
            }
            budget.consume(cost);
            cursor++;
        }
        return cursor;
    }

    @Test
    void aTimeCeilingDefersColumnsAfterTheFirstOneEvenWithWriteBudgetStillRemaining() {
        TickWriteBudget budget = new TickWriteBudget(TICK_SURFACE_WRITE_BUDGET);
        long tickStart = 1_000_000_000L;
        budget.reset(TICK_SURFACE_WRITE_BUDGET, tickStart, 2_000_000L); // 2ms ceiling

        // Plenty of write budget left (16), and "now" is already past the 2ms ceiling -- as if a
        // coinstalled mod's write hook made the FIRST write alone take this long. The very first
        // column of the tick is still admitted (the livelock-prevention exemption), but every
        // column after it is genuinely bound by the ceiling.
        long now = tickStart + 3_000_000L;
        int cursor = advanceChunkWithTimeCeiling(0, uniformChunk(256, 1), budget, now);

        assertEquals(1, cursor, "the tick's first column is still admitted despite the elapsed ceiling");
        assertEquals(TICK_SURFACE_WRITE_BUDGET - 1, budget.remaining(), "only that one column's write was charged");
    }

    @Test
    void aColumnDeferredForRunningOutOfTimeEventuallyResumesAndCompletesOnALaterTick() {
        TickWriteBudget budget = new TickWriteBudget(TICK_SURFACE_WRITE_BUDGET);
        int[] columnCosts = uniformChunk(5, 1);
        long tickStart = 1_000_000_000L;

        // This tick's time ceiling has already elapsed by the time of the check -- only the
        // livelock-prevention exemption lets the first column through; the rest defer.
        budget.reset(TICK_SURFACE_WRITE_BUDGET, tickStart, 2_000_000L);
        int cursor = advanceChunkWithTimeCeiling(0, columnCosts, budget, tickStart + 3_000_000L);
        assertEquals(1, cursor, "only the first column is admitted; the rest defer to the elapsed ceiling");

        // A later tick: fresh budget, fresh ceiling, "now" is well within it this time.
        budget.reset(TICK_SURFACE_WRITE_BUDGET, tickStart + 1_000_000_000L, 2_000_000L);
        cursor = advanceChunkWithTimeCeiling(cursor, columnCosts, budget, tickStart + 1_000_000_000L + 100L);

        assertEquals(columnCosts.length, cursor, "the whole chunk's surface pass must eventually finish once time allows");
    }

    @Test
    void aPersistentlyBusyTickNeverLivelocksAndStillFinishesOneColumnPerTick() {
        // Worst case: EVERY tick's own upstream overhead alone already exceeds the ceiling by the
        // time stepSurfaceColumn is first reached -- "now" is always already past the deadline,
        // every single tick, forever. Without the livelock-prevention exemption this would defer
        // the same cursor indefinitely with zero progress; with it, exactly one column advances
        // per tick, so the whole chunk still finishes in a bounded, finite number of ticks.
        TickWriteBudget budget = new TickWriteBudget(TICK_SURFACE_WRITE_BUDGET);
        int[] columnCosts = uniformChunk(20, 1);
        int cursor = 0;
        int ticks = 0;
        long tickStart = 1_000_000_000L;
        while (cursor < columnCosts.length) {
            budget.reset(TICK_SURFACE_WRITE_BUDGET, tickStart, 2_000_000L);
            int before = cursor;
            cursor = advanceChunkWithTimeCeiling(cursor, columnCosts, budget, tickStart + 3_000_000L); // always already "late"
            assertEquals(before + 1, cursor, "a persistently busy tick must still admit exactly one column, never zero");
            tickStart += 50_000_000L; // the next ordinary 50ms tick, still arbitrarily "busy"
            ticks++;
            assertTrue(ticks <= columnCosts.length, "must finish in at most one tick per column -- never loop forever");
        }
        assertEquals(columnCosts.length, ticks, "one column of real progress per tick, no faster and no slower, but never stalled");
    }
}
