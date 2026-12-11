package io.github.brooswitminecraft.smoothslopes;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.Test;

/**
 * MINECRAFT-630 review: {@code ChunkSmoothing.loadedChunkOrNull} must never propagate a chunk
 * load's own future exception into an unrelated caller's tick -- {@link
 * CompletableFuture#getNow} only substitutes its default for an INCOMPLETE future; for one that
 * completed EXCEPTIONALLY (or was cancelled) it rethrows, exactly like {@code join()} would.
 * These pin down that {@link NonBlockingRead#getNowOrDefault} treats every non-success outcome
 * -- incomplete, exceptional (a stand-in for a failed/unloaded chunk), cancelled -- identically,
 * alongside the ordinary success case.
 */
class NonBlockingReadTest {
    @Test
    void anIncompleteFutureReturnsTheDefault() {
        CompletableFuture<String> future = new CompletableFuture<>();
        assertEquals("absent", NonBlockingRead.getNowOrDefault(future, "absent"));
    }

    @Test
    void aSuccessfullyCompletedFutureReturnsItsRealValue() {
        CompletableFuture<String> future = CompletableFuture.completedFuture("ready");
        assertEquals("ready", NonBlockingRead.getNowOrDefault(future, "absent"));
    }

    @Test
    void anExceptionallyCompletedFutureReturnsTheDefaultInsteadOfThrowing() {
        CompletableFuture<String> future = new CompletableFuture<>();
        future.completeExceptionally(new RuntimeException("load failed"));
        assertEquals("absent", NonBlockingRead.getNowOrDefault(future, "absent"));
    }

    @Test
    void aCancelledFutureReturnsTheDefaultInsteadOfThrowing() {
        CompletableFuture<String> future = new CompletableFuture<>();
        future.cancel(false);
        assertEquals("absent", NonBlockingRead.getNowOrDefault(future, "absent"));
    }

    @Test
    void anAlreadyThrownCancellationExceptionIsNotConfusedWithACancelledFuture() {
        // Sanity on the exact exception type getNow raises for a cancelled future, so the catch
        // clause in getNowOrDefault is pinned to the real type, not merely RuntimeException.
        CompletableFuture<String> future = new CompletableFuture<>();
        future.cancel(false);
        try {
            future.getNow("absent");
            throw new AssertionError("expected CancellationException");
        } catch (CancellationException expected) {
            // exactly what NonBlockingRead must itself catch
        }
    }
}
