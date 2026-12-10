package io.github.brooswitminecraft.smoothslopes;

/**
 * MINECRAFT-630 Zippy acceptance: {@link ChunkSmoothing}'s overall per-call step budget
 * ({@code CHUNK_STEP_BUDGET}) happened to equal the surface pass's own total column count (256),
 * so every one of a chunk's surface-pass block WRITES still landed in a single, unbudgeted-in-
 * effect call -- exactly the eager-write load the live JFR evidence (coinstalled with Sable, which
 * hooks every block change) sampled as the expensive path. A shared budget that merely happens not
 * to exceed a phase's own size is not actually bounding that phase; it needs its OWN cap, smaller
 * than its total, so even a single chunk's surface pass is guaranteed to span more than one tick.
 *
 * <p>Pure so it is directly unit-testable without booting (same pattern as
 * {@link UndergroundTransitionScan} and {@link HaloColumnScan}): {@link #capThisCall} is the
 * linear-cursor cap {@link ChunkSmoothing#continueChunk} uses to decide how many more surface
 * columns it may write this call, independent of -- and never larger than -- the phase's own
 * per-call cap.
 */
final class SurfaceWriteBudget {
    private SurfaceWriteBudget() {}

    /**
     * @return the cursor value at or before which this call must stop writing: {@code cursor +
     *         perCallCap}, clamped to {@code total} so a cursor already near the end never reports
     *         a limit past it.
     */
    static int capThisCall(int cursor, int total, int perCallCap) {
        return Math.min(total, cursor + perCallCap);
    }
}
