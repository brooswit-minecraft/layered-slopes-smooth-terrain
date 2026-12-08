package io.github.brooswitminecraft.smoothslopes;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.neoforge.event.level.ChunkEvent;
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
 * one level tick: the chunk position is only queued on load, and drained on that level's very next
 * {@link LevelTickEvent.Post}, by which point it is ordinary, fully-loaded level state -- as safe
 * to read and write as any other gameplay block edit, and with every neighbouring chunk this
 * mod's 1-block halo reads already generated too.
 *
 * <p>MINECRAFT-619 live finding: draining the entire queue in one tick re-creates exactly the
 * unbounded-tick/watchdog risk the ticket's own "prevent expensive repeat scanning" requirement
 * warns against -- pregeneration or fast exploration can enqueue arbitrarily many chunks between
 * two ticks. {@link #drain} bounds how many are processed per tick to
 * {@link #MAX_CHUNKS_PER_TICK}; the remainder simply stays queued and is picked up on a later
 * tick (each queued position is smoothed exactly once, just not necessarily on the very next
 * tick after it loads).
 */
public final class SmoothSlopesListener {
    /** How many queued chunks {@link #onLevelTick} processes per level per tick. */
    static final int MAX_CHUNKS_PER_TICK = 16;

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
        drain(queue, MAX_CHUNKS_PER_TICK, pos -> ChunkSmoothing.smooth(serverLevel, pos));
    }

    /**
     * Pure queue-draining logic, free of Minecraft types so it is unit-testable without booting:
     * removes and processes at most {@code max} items from the front of {@code queue}, leaving
     * any remainder in place for a later call.
     *
     * @return how many items were actually processed (at most {@code max}, fewer if the queue ran out)
     */
    static <T> int drain(Deque<T> queue, int max, Consumer<T> action) {
        int processed = 0;
        while (processed < max) {
            T item = queue.poll();
            if (item == null) {
                break;
            }
            action.accept(item);
            processed++;
        }
        return processed;
    }
}
