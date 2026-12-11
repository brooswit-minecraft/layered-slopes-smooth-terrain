package io.github.brooswitminecraft.smoothslopes;

/**
 * MINECRAFT-630 review: the mutable, per-level, per-tick remaining surface-write allotment
 * {@link ChunkSmoothing} actually shares across every chunk drained in the same tick. Previously a
 * bare {@code int[1]} decremented once per COLUMN; that undercounted a rising grass/snow column,
 * which calls {@code set} twice (the new layered cell, then the dirt/snow conversion underneath)
 * -- so the promised cap was never an actual limit on real block writes. This now tracks and
 * charges the REAL number of writes a column needs ({@link #canAfford}/{@link #consume}), and a
 * column whose own whole operation doesn't fit in what remains must be deferred completely intact
 * (no partial write, cursor unchanged) rather than split -- {@link #canAfford} is how a caller
 * checks that BEFORE performing any part of a multi-write operation.
 *
 * <p>Pure (no Minecraft types) and stateful -- unlike a free function, this is the actual object
 * instance {@link ChunkSmoothing} mutates in production, kept in its own class specifically so a
 * test can hold and drive the SAME instance (not reimplement its bookkeeping) to exercise the real
 * reset/consume policy without booting.
 *
 * <p>MINECRAFT-630 review (Zippy, comments 58273/58275): a fixed WRITE-COUNT cap alone does not
 * truthfully bound processing TIME -- the ticket's own original requirement -- when a coinstalled
 * mod's write hook (confirmed live: Sable's {@code LevelAccelerator.grabChunkFast} sampled
 * alongside {@code ChunkSmoothing.applySurfacePlan} in 13 server samples of a stalled tick) makes
 * each real {@code setBlock} far more expensive than assumed. {@link #timeRemains} adds a genuine
 * wall-clock ceiling alongside the existing count: once it elapses, no matter how much count
 * remains, further writes stop for this tick and resume on a later one -- the one thing that stays
 * true regardless of how expensive any given write turns out to be.
 */
final class TickWriteBudget {
    private int remaining;
    private long deadlineNanos = Long.MAX_VALUE;

    TickWriteBudget(int total) {
        this.remaining = total;
    }

    /** Resets this budget to {@code total} for a new tick, discarding whatever was left of the previous one, with no time ceiling. */
    void reset(int total) {
        this.remaining = total;
        this.deadlineNanos = Long.MAX_VALUE;
    }

    /**
     * Resets this budget to {@code total}, AND to a wall-clock ceiling of {@code nowNanos +
     * timeBudgetNanos} -- see {@link #timeRemains}.
     */
    void reset(int total, long nowNanos, long timeBudgetNanos) {
        this.remaining = total;
        this.deadlineNanos = nowNanos + timeBudgetNanos;
    }

    /** @return whether a column needing exactly {@code cost} writes can be performed right now without exceeding what remains. */
    boolean canAfford(int cost) {
        return cost <= remaining;
    }

    /** @return whether {@code nowNanos} is still within this budget's own time ceiling (always true after the no-ceiling {@link #reset(int)}). */
    boolean timeRemains(long nowNanos) {
        return nowNanos < deadlineNanos;
    }

    /** Charges {@code cost} writes against what remains. Callers must only call this after {@link #canAfford} confirmed it fits. */
    void consume(int cost) {
        remaining -= cost;
    }

    int remaining() {
        return remaining;
    }
}
