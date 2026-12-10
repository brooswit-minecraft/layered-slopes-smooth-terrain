package io.github.brooswitminecraft.smoothslopes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * MINECRAFT-630 review: {@link BudgetedWork} is what keeps a single tall/custom-dimension chunk's
 * underground scan from running unboundedly in one tick -- these tests pin down the two properties
 * that actually matter: it yields (never does more than the budget per call) and it eventually
 * completes (repeated resumed calls process every item exactly once, in order, none dropped).
 */
class BudgetedWorkTest {
    @Test
    void oneCallNeverProcessesMoreThanTheBudget() {
        List<Integer> processed = new ArrayList<>();
        int newCursor = BudgetedWork.advance(0, 1000, 7, processed::add);
        assertEquals(7, newCursor);
        assertEquals(List.of(0, 1, 2, 3, 4, 5, 6), processed);
        assertFalse(BudgetedWork.isDone(newCursor, 1000));
    }

    @Test
    void repeatedResumedCallsEventuallyCompleteEveryItemExactlyOnceInOrder() {
        int totalItems = 580; // MINECRAFT-630: 324 halo columns + 256 interior columns
        int budget = 13; // deliberately does not divide totalItems evenly
        List<Integer> processed = new ArrayList<>();
        int cursor = 0;
        int callCount = 0;
        while (!BudgetedWork.isDone(cursor, totalItems)) {
            cursor = BudgetedWork.advance(cursor, totalItems, budget, processed::add);
            callCount++;
            assertTrue(callCount <= 1000, "must actually terminate, not loop forever");
        }
        List<Integer> expected = new ArrayList<>();
        for (int i = 0; i < totalItems; i++) {
            expected.add(i);
        }
        assertEquals(expected, processed, "every item exactly once, in order, none skipped or duplicated");
        assertEquals((totalItems + budget - 1) / budget, callCount, "yields every call until the last");
    }

    @Test
    void aBudgetLargerThanTheRemainingWorkFinishesInOneCallWithoutOverrunning() {
        List<Integer> processed = new ArrayList<>();
        int newCursor = BudgetedWork.advance(0, 5, 1000, processed::add);
        assertEquals(5, newCursor);
        assertEquals(List.of(0, 1, 2, 3, 4), processed);
        assertTrue(BudgetedWork.isDone(newCursor, 5));
    }

    @Test
    void anAlreadyCompleteCursorProcessesNothingFurther() {
        List<Integer> processed = new ArrayList<>();
        int newCursor = BudgetedWork.advance(10, 10, 5, processed::add);
        assertEquals(10, newCursor);
        assertEquals(List.of(), processed);
        assertTrue(BudgetedWork.isDone(newCursor, 10));
    }
}
