package io.github.brooswitminecraft.smoothslopes;

import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Supplier;

/**
 * Runs {@code supplier} and returns its result, except for an exceptional or cancelled {@link
 * CompletableFuture} completion encountered inside it -- that one case returns {@code null}
 * instead of propagating. Pure Java (no Minecraft types), so directly unit-testable.
 *
 * <p>The one production use is {@link ChunkSmoothing#loadedChunkOrNull} wrapping {@code
 * ChunkHolder.getChunkIfPresent(ChunkStatus)}, which internally calls {@code
 * CompletableFuture.getNow} and rethrows for those two outcomes exactly like {@code join()}
 * would -- a best-effort, non-forcing read has no business propagating a worldgen failure up
 * through an unrelated caller's tick.
 */
final class NonBlockingRead {
    private NonBlockingRead() {}

    static <T> T orNullOnExceptionalCompletion(Supplier<T> supplier) {
        try {
            return supplier.get();
        } catch (CancellationException | CompletionException e) {
            return null;
        }
    }
}
