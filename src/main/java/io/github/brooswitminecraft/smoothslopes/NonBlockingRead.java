package io.github.brooswitminecraft.smoothslopes;

import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/**
 * A completed-or-absent read of a {@link CompletableFuture}: pure Java (no Minecraft types), so it
 * is directly unit-testable without booting. The one production caller is {@link
 * ChunkSmoothing#loadedChunkOrNull}, reading a chunk's {@code ChunkHolder.getFullChunkFuture()}.
 *
 * <p>MINECRAFT-630 review: {@code CompletableFuture.getNow} only substitutes {@code ifAbsent} for
 * an INCOMPLETE future -- for one that completed EXCEPTIONALLY (or was cancelled), it rethrows
 * that exception (wrapped in {@link CompletionException}, or as a bare {@link
 * CancellationException}) exactly like {@code join()} would. This treats all three non-success
 * outcomes -- incomplete, exceptional, cancelled -- identically: the caller gets {@code ifAbsent}
 * back, never an exception escaping into an unrelated caller's tick.
 */
final class NonBlockingRead {
    private NonBlockingRead() {}

    static <T> T getNowOrDefault(CompletableFuture<T> future, T ifAbsent) {
        try {
            return future.getNow(ifAbsent);
        } catch (CancellationException | CompletionException e) {
            return ifAbsent;
        }
    }
}
