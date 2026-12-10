package io.github.brooswitminecraft.smoothslopes;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntPredicate;

import org.junit.jupiter.api.Test;

import io.github.brooswitminecraft.smoothslopes.UndergroundTransitionScan.Transition;

/**
 * MINECRAFT-630: {@link UndergroundTransitionScan#scan} is the pure, no-boot-testable core of
 * {@link ChunkSmoothing}'s underground/overhang scan now that it has no surface-relative depth
 * cutoff and no per-column transition-count cutoff (previously {@code MAX_UNDERGROUND_DEPTH} = 48
 * and {@code MAX_UNDERGROUND_TRANSITIONS} = 6 in {@code ChunkSmoothing}). These tests exercise the
 * exact scenarios the cutoffs used to truncate, without booting Minecraft.
 *
 * <p>{@code scan}'s own convention -- {@code startY + 1} is always solid ground -- means a column
 * that goes straight to air at {@code startY} itself always reports a leading ceiling transition
 * there (an immediately-exposed cave mouth right under the surface is a real transition, not an
 * artifact); every expected list below accounts for it rather than omitting it.
 */
class UndergroundTransitionScanTest {
    @Test
    void shallowAndNearMinimumTransitionsInTheSameColumnAreBothFound() {
        // Ground continues one block below the surface, then a single-block air pocket, then
        // solid again: the smallest possible cave, immediately under the surface.
        int startY = 100;
        IntPredicate solidAt = y -> y == 100 || y <= 98;
        List<Transition> found = UndergroundTransitionScan.scan(startY, 90, solidAt);
        assertEquals(List.of(new Transition(true, 100), new Transition(false, 98)), found);
    }

    @Test
    void aValidTransitionAfterTheOldSixthIsStillFound() {
        // 14 alternating floor/ceiling flips stacked below the surface, then stable: under the
        // old MAX_UNDERGROUND_TRANSITIONS = 6 cap, the 7th transition onward would never have
        // been scanned at all.
        int startY = 200;
        int flips = 14;
        IntPredicate solidAt = y -> {
            int steps = startY - y;
            return steps >= flips ? true : steps % 2 == 1;
        };
        List<Transition> found = UndergroundTransitionScan.scan(startY, startY - 20, solidAt);
        assertEquals(flips, found.size(), "every transition must be found, not just the first 6");
    }

    @Test
    void highDetachedTerrainWithAnExposedUndersideBeyondTheOldDepthCutoffIsFound() {
        // Surface continues briefly, then a cave void, then a detached floating mass whose top
        // (a floor, 60 blocks below the surface -- beyond the old MAX_UNDERGROUND_DEPTH = 48
        // cutoff) and whose underside (a ceiling, 65 blocks below) must both still be found.
        int startY = 100;
        IntPredicate solidAt = y -> y == startY || (y >= 35 && y <= 40);
        List<Transition> found = UndergroundTransitionScan.scan(startY, 0, solidAt);
        assertEquals(List.of(new Transition(true, 100), new Transition(false, 40), new Transition(true, 35)), found);
    }

    @Test
    void scanStopsExactlyAtANonstandardMinBuildHeight() {
        // A solid floor sitting exactly at a nonstandard dimension's own min build height: the
        // scan must reach and report it, but never probe past minY.
        int startY = 50;
        int minY = -2032;
        List<Integer> probed = new ArrayList<>();
        IntPredicate solidAt = y -> {
            probed.add(y);
            return y == minY;
        };
        List<Transition> found = UndergroundTransitionScan.scan(startY, minY, solidAt);
        assertEquals(List.of(new Transition(true, startY + 1), new Transition(false, minY)), found);
        assertEquals(minY, probed.stream().min(Integer::compareTo).orElseThrow(),
                "must not probe below the dimension's own min build height");
    }
}
