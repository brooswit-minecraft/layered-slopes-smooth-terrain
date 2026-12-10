package io.github.brooswitminecraft.smoothslopes;

import java.util.function.IntConsumer;

/**
 * MINECRAFT-630 review: {@link ChunkSmoothing}'s underground/overhang scan has no surface-relative
 * depth cutoff any more (see {@link UndergroundTransitionScan}), so a single chunk's full pass --
 * computing cave transitions for its 18x18 halo, then smoothing its own 16x16 columns -- can touch
 * an unbounded number of real Y-levels in a tall/custom dimension. {@code SmoothSlopesListener}'s
 * existing {@code MAX_CHUNKS_PER_TICK} only bounds how many *chunks* are started per tick; it does
 * nothing to bound how long any ONE of those chunks' own full-height work takes.
 *
 * <p>This is the pure, no-boot-testable cursor that fixes that: a chunk's underground work (halo
 * columns, then interior columns -- {@link ChunkSmoothing} runs both through the same cursor
 * space, halo first) is treated as a flat sequence of {@code totalItems} indexed work units.
 * {@link #advance} processes at most {@code budget} of them per call, in order, and returns where
 * it left off; the caller ({@link ChunkSmoothing#smooth}) persists that cursor per chunk and keeps
 * calling back in on later ticks (via {@code SmoothSlopesListener}'s existing queue -- a chunk
 * that isn't finished is simply re-enqueued instead of being dropped) until {@link #isDone}. No
 * work unit is ever skipped, re-ordered, or processed twice: {@code advance} always resumes
 * exactly at the cursor it returned last time, and never both yields early AND loses an item.
 */
final class BudgetedWork {
    private BudgetedWork() {}

    /**
     * Calls {@code process} once for each index in {@code [cursor, min(totalItems, cursor + budget))},
     * in order, and returns the new cursor -- {@code totalItems} once every item has been processed
     * (and never advances past that), or a smaller value if {@code budget} ran out first.
     */
    static int advance(int cursor, int totalItems, int budget, IntConsumer process) {
        int end = Math.min(totalItems, cursor + budget);
        for (int i = cursor; i < end; i++) {
            process.accept(i);
        }
        return end;
    }

    /** Whether every item in {@code [0, totalItems)} has been passed to {@code process} by {@link #advance}. */
    static boolean isDone(int cursor, int totalItems) {
        return cursor >= totalItems;
    }
}
