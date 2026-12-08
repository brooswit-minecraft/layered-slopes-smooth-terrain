package io.github.brooswitminecraft.smoothslopes;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.Set;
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
 * <p>MINECRAFT-619 live findings against the real queue/tick/chunk lifecycle, not just a single
 * boot:
 * <ul>
 * <li>Draining the entire queue in one tick re-creates exactly the unbounded-tick/watchdog risk
 * the ticket's own "prevent expensive repeat scanning" requirement warns against.
 * <li>A chunk bounded-queued for a later tick can unload again before its turn (pregeneration or
 * fast exploration faster than the per-tick cap). Calling {@link ChunkSmoothing#smooth} on it
 * anyway forces a reload from the main thread -- the exact blocking/watchdog path this listener
 * exists to avoid -- while simply dropping it would mean a genuinely new chunk is never smoothed
 * at all.
 * <li>Re-checking an unloaded position's readiness every tick (even bounded to a small number per
 * tick) is itself the "repeated per-tick spin" the ticket's requirement excludes: for a
 * pregenerator or fast explorer that outruns the per-tick cap and then moves on without
 * revisiting, positions accumulate without bound and get rechecked forever.
 * </ul>
 * This is solved by making the deferral event-driven rather than polled: an unloaded position
 * leaves the active {@link #drain}-ed queue entirely and sits in {@link #DEFERRED} -- costing
 * nothing on any tick -- until an ordinary (not necessarily {@code isNewChunk()}) {@code
 * ChunkEvent.Load} actually names that exact position again, at which point {@link #onChunkLoad}
 * moves it back onto the active queue for the next tick's bounded drain. {@link #onLevelUnload}
 * drops both a level's active queue and its deferred set when that level unloads (including
 * server shutdown), so nothing lingers referencing a level that no longer exists.
 */
public final class SmoothSlopesListener {
    /** How many queued chunks {@link #onLevelTick} actually smooths per level per tick. */
    static final int MAX_CHUNKS_PER_TICK = 16;

    private static final Map<ServerLevel, Deque<ChunkPos>> PENDING = new ConcurrentHashMap<>();
    private static final Map<ServerLevel, Set<ChunkPos>> DEFERRED = new ConcurrentHashMap<>();

    private SmoothSlopesListener() {}

    public static void onChunkLoad(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel serverLevel)) {
            return;
        }
        ChunkPos pos = event.getChunk().getPos();
        if (event.isNewChunk()) {
            PENDING.computeIfAbsent(serverLevel, l -> new ArrayDeque<>()).add(pos);
            return;
        }
        // An ordinary reload: only relevant if this exact position was parked waiting for one --
        // reactivate it onto the active queue instead of ever having polled for it.
        Set<ChunkPos> deferred = DEFERRED.get(serverLevel);
        if (deferred != null && deferred.remove(pos)) {
            PENDING.computeIfAbsent(serverLevel, l -> new ArrayDeque<>()).add(pos);
        }
    }

    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel serverLevel)) {
            return;
        }
        Deque<ChunkPos> queue = PENDING.get(serverLevel);
        if (queue == null) {
            return;
        }
        Set<ChunkPos> deferred = DEFERRED.computeIfAbsent(serverLevel, l -> ConcurrentHashMap.newKeySet());
        drain(queue, MAX_CHUNKS_PER_TICK,
                pos -> serverLevel.hasChunk(pos.x, pos.z),
                pos -> ChunkSmoothing.smooth(serverLevel, pos),
                deferred::add);
    }

    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel serverLevel) {
            PENDING.remove(serverLevel);
            DEFERRED.remove(serverLevel);
        }
    }

    /**
     * Pure queue-draining logic, free of Minecraft types so it is unit-testable without booting.
     * Removes up to {@code max} items from the front of {@code queue}, in order: a ready one is
     * processed; a not-ready one is handed to {@code defer} and otherwise forgotten by this
     * method -- it is the caller's job (here, {@link #onChunkLoad}) to ever bring it back, so an
     * item that stays not-ready is never re-inspected by a later {@code drain} call at all, unlike
     * simply leaving it on the queue.
     *
     * @return how many items were actually processed
     */
    static <T> int drain(Deque<T> queue, int max, Predicate<T> isReady, Consumer<T> action, Consumer<T> defer) {
        int processed = 0;
        while (processed < max) {
            T item = queue.poll();
            if (item == null) {
                break;
            }
            if (isReady.test(item)) {
                action.accept(item);
                processed++;
            } else {
                defer.accept(item);
            }
        }
        return processed;
    }
}
