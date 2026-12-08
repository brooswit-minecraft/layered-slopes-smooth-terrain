package io.github.brooswitminecraft.smoothslopes;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Predicate;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/**
 * MINECRAFT-619: the runtime, biome/dimension-agnostic hook for worldgen smoothing. A data-driven
 * biome modifier only ever reaches a biome a datapack explicitly tags (vanilla's own dimension
 * category tags, or whatever a mod's biomes carry) -- a custom/private dimension whose biomes
 * carry none of those tags would never get smoothed. {@link ChunkEvent.Load#isNewChunk()} fires
 * for literally every chunk the very first time it is generated, in every dimension, with no tag
 * involved at all, so this reaches those biomes too; it only ever returns {@code true} on the
 * logical server, so an existing chunk loaded from disk (vanilla or from before this mod was
 * installed) is never touched.
 *
 * <p>NeoForge's own {@code ChunkEvent.Load} javadoc warns that the chunk may not yet be promoted
 * to {@code ChunkStatus.FULL} when this fires, and that interacting with the level directly here
 * can deadlock chunk loading. So the actual smoothing ({@link ChunkSmoothing#smooth}) is deferred
 * one level tick: the chunk position is only queued on load, and drained on that level's
 * {@link LevelTickEvent.Post}.
 *
 * <p>MINECRAFT-619 live findings, both against the real queue/tick lifecycle rather than just a
 * single boot:
 * <ul>
 * <li>Draining the entire queue in one tick re-creates exactly the unbounded-tick/watchdog risk
 * the ticket's own "prevent expensive repeat scanning" requirement warns against -- pregeneration
 * or fast exploration can enqueue arbitrarily many chunks between two ticks.
 * <li>Wroosbit review: a chunk bounded-queued for a later tick can unload again before its turn
 * (same pregeneration/fast-exploration case). Calling {@link ChunkSmoothing#smooth} on it anyway
 * forces it to reload from the main thread -- the exact blocking/watchdog path this listener
 * exists to avoid -- while simply dropping it would mean a genuinely new chunk is never smoothed
 * at all (a later natural reload is not {@code isNewChunk()}, so {@link #onChunkLoad} would never
 * see it again).
 * </ul>
 * {@link #drain} answers both: it bounds how many chunks are actually smoothed per tick to
 * {@link #MAX_CHUNKS_PER_TICK}, and separately bounds how many queued positions are even
 * inspected per tick to {@link #MAX_CHUNKS_INSPECTED_PER_TICK} (inspection is just a cheap
 * {@code hasChunk} check, far cheaper than smoothing, but still bounded so an enormous backlog
 * cannot itself make a tick expensive). A position whose chunk is not currently loaded is neither
 * smoothed nor dropped -- it goes back on the queue and is re-inspected on a later tick, so
 * whenever that chunk is next loaded (new generation or an ordinary reload; {@link #onLevelTick}
 * does not care which) it is finally smoothed exactly once. {@link #onLevelUnload} drops a level's
 * own queue entirely when that level unloads (including server shutdown), so nothing lingers
 * referencing a level that no longer exists.
 */
public final class SmoothSlopesListener {
    /** How many queued chunks {@link #onLevelTick} actually smooths per level per tick. */
    static final int MAX_CHUNKS_PER_TICK = 16;
    /** How many queued positions {@link #onLevelTick} even checks {@code hasChunk} for per level per tick. */
    static final int MAX_CHUNKS_INSPECTED_PER_TICK = 64;

    private static final Map<ServerLevel, Deque<ChunkPos>> PENDING = new ConcurrentHashMap<>();

    private SmoothSlopesListener() {}

    public static void onChunkLoad(ChunkEvent.Load event) {
        if (!event.isNewChunk()) {
            return;
        }
        if (!(event.getLevel() instanceof ServerLevel serverLevel)) {
            return;
        }
        PENDING.computeIfAbsent(serverLevel, l -> new ArrayDeque<>()).add(event.getChunk().getPos());
    }

    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel serverLevel)) {
            return;
        }
        Deque<ChunkPos> queue = PENDING.get(serverLevel);
        if (queue == null) {
            return;
        }
        drain(queue, MAX_CHUNKS_PER_TICK, MAX_CHUNKS_INSPECTED_PER_TICK,
                pos -> serverLevel.hasChunk(pos.x, pos.z),
                pos -> ChunkSmoothing.smooth(serverLevel, pos));
    }

    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel serverLevel) {
            PENDING.remove(serverLevel);
        }
    }

    /**
     * Pure queue-draining logic, free of Minecraft types so it is unit-testable without booting.
     * Removes items from the front of {@code queue}, in order, inspecting at most
     * {@code maxInspected} of them; an item {@code isReady} rejects is put back on the queue
     * (preserving its relative order) rather than being processed or dropped, so it is retried on
     * a later call instead of being lost. At most {@code maxProcessed} ready items are actually
     * processed.
     *
     * @return how many items were actually processed
     */
    static <T> int drain(Deque<T> queue, int maxProcessed, int maxInspected, Predicate<T> isReady, Consumer<T> action) {
        List<T> notReady = new ArrayList<>();
        int processed = 0;
        int inspected = 0;
        while (processed < maxProcessed && inspected < maxInspected) {
            T item = queue.poll();
            if (item == null) {
                break;
            }
            inspected++;
            if (isReady.test(item)) {
                action.accept(item);
                processed++;
            } else {
                notReady.add(item);
            }
        }
        queue.addAll(notReady);
        return processed;
    }
}
