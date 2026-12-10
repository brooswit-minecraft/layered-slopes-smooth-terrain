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
 */
final class TickWriteBudget {
    private int remaining;

    TickWriteBudget(int total) {
        this.remaining = total;
    }

    /** Resets this budget to {@code total} for a new tick, discarding whatever was left of the previous one. */
    void reset(int total) {
        this.remaining = total;
    }

    /** @return whether a column needing exactly {@code cost} writes can be performed right now without exceeding what remains. */
    boolean canAfford(int cost) {
        return cost <= remaining;
    }

    /** Charges {@code cost} writes against what remains. Callers must only call this after {@link #canAfford} confirmed it fits. */
    void consume(int cost) {
        remaining -= cost;
    }

    int remaining() {
        return remaining;
    }
}
