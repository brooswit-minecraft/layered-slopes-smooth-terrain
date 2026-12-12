package io.github.brooswitminecraft.smoothslopes;

import io.github.brooswitminecraft.layeredslopes.LayeredBlock;
import io.github.brooswitminecraft.layeredslopes.LayeredSlopesMod;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.BuiltinStructures;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * MINECRAFT-500 acceptance evidence: coinstalled runtime proof, not just compile-time, that Smooth
 * Slopes and Layered Slopes actually boot and interoperate together, and that
 * {@link SmoothMaterials} -- the actual boundary code {@link ChunkSmoothing} uses to consume
 * the extracted block API -- resolves to real, running {@link LayeredBlock} instances. Mirrors
 * Dynamic Terrain's own {@code CoinstalledGameTests} for the MINECRAFT-499 split.
 */
@GameTestHolder(SmoothSlopesMod.MODID)
@PrefixGameTestTemplate(false)
public final class CoinstalledGameTests {
    private CoinstalledGameTests() {}

    /** SmoothMaterials' vanilla-block lookups must resolve to Layered Slopes' real registered blocks. */
    @GameTest(template = "flat_platform")
    public static void smoothMaterialsResolvesToTheRealLayeredSlopesBlocks(GameTestHelper helper) {
        helper.assertTrue(SmoothMaterials.layeredFor(Blocks.DIRT) == LayeredSlopesMod.LAYERED_DIRT.get(),
                "SmoothMaterials.layeredFor(DIRT) must resolve to Layered Slopes' own LAYERED_DIRT");
        helper.assertTrue(SmoothMaterials.layeredFor(Blocks.GRASS_BLOCK) == LayeredSlopesMod.LAYERED_GRASS.get(),
                "SmoothMaterials.layeredFor(GRASS_BLOCK) must resolve to Layered Slopes' own LAYERED_GRASS");
        helper.assertTrue(SmoothMaterials.layeredFor(Blocks.STONE) == LayeredSlopesMod.LAYERED_STONE.get(),
                "SmoothMaterials.layeredFor(STONE) must resolve to Layered Slopes' own LAYERED_STONE");
        helper.succeed();
    }

    /**
     * MINECRAFT-619: pins down actual vanilla registry behaviour for {@code adjustBoundingBox},
     * which {@link ChunkSmoothing}'s own structure-footprint guard relies on, against the REAL
     * registered vanilla structures (not a fake/synthetic one) as a general regression check.
     */
    @GameTest(template = "flat_platform")
    public static void structureAdjustBoundingBoxVanillaBehaviorStaysAsExpected(GameTestHelper helper) {
        Registry<Structure> structures = helper.getLevel().registryAccess().registryOrThrow(Registries.STRUCTURE);
        Structure outpost = structures.getOrThrow(BuiltinStructures.PILLAGER_OUTPOST);
        Structure mineshaft = structures.getOrThrow(BuiltinStructures.MINESHAFT);

        BoundingBox piece = new BoundingBox(0, 0, 0, 3, 3, 3);
        BoundingBox outpostAdjusted = outpost.adjustBoundingBox(piece);
        BoundingBox mineshaftAdjusted = mineshaft.adjustBoundingBox(piece);

        helper.assertTrue(!outpostAdjusted.equals(piece),
                "a pillager outpost's real terrain adaptation must inflate a piece's own box, not leave it unchanged");
        helper.assertTrue(outpostAdjusted.minX() == piece.minX() - 12 && outpostAdjusted.maxX() == piece.maxX() + 12,
                "the real inflation must be exactly 12 blocks on each side, per Structure.adjustBoundingBox");
        helper.assertTrue(mineshaftAdjusted.equals(piece),
                "a mineshaft declares no terrain adaptation, so adjustBoundingBox must be a true no-op");
        helper.succeed();
    }

    /**
     * MINECRAFT-630 review: a production-path regression for the no-load-path fix. {@code
     * ChunkSmoothing.loadedChunkOrNull} is the exact method {@code stepHaloColumn} and {@code
     * startChunk}'s border reads now resolve a neighbour chunk through -- the earlier bug was a
     * {@code hasChunk} check followed by a SEPARATE, force-capable {@code level.getBlockState}/
     * {@code getChunk} call, which a pure unit test (no real level) cannot exercise at all. This
     * calls the real method, against a real {@link ServerLevel}, on a chunk coordinate this
     * GameTest world never touches, and proves it both returns {@code null} for a genuinely
     * unloaded chunk AND never forces that chunk to load as a side effect of merely checking --
     * the exact regression a forcing read (like the old {@code hasChunk}-then-{@code
     * getBlockState} pair) would fail.
     */
    @GameTest(template = "flat_platform")
    public static void loadedChunkOrNullNeverForcesAChunkToLoad(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        // Far enough from this GameTest's own tiny structure area that nothing in this boot --
        // worldgen, the structure's own placement, or anything else -- ever touches it.
        int farChunkX = 100_000;
        int farChunkZ = 100_000;
        helper.assertFalse(level.hasChunk(farChunkX, farChunkZ), "sanity: the far chunk must start unloaded");

        ChunkAccess result = ChunkSmoothing.loadedChunkOrNull(level, farChunkX, farChunkZ);

        helper.assertTrue(result == null, "loadedChunkOrNull must return null for a chunk that isn't loaded");
        helper.assertFalse(level.hasChunk(farChunkX, farChunkZ),
                "the far chunk must STILL be unloaded after the call -- checking it must never force it to load");
        helper.succeed();
    }

    /** The companion positive case: a chunk that IS loaded (this test's own structure chunk) must resolve to a real, readable reference. */
    @GameTest(template = "flat_platform")
    public static void loadedChunkOrNullResolvesAnAlreadyLoadedChunkToTheRealOne(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(BlockPos.ZERO);
        int chunkX = origin.getX() >> 4;
        int chunkZ = origin.getZ() >> 4;
        helper.assertTrue(level.hasChunk(chunkX, chunkZ), "sanity: this test's own structure chunk must already be loaded");

        ChunkAccess result = ChunkSmoothing.loadedChunkOrNull(level, chunkX, chunkZ);

        helper.assertTrue(result != null, "loadedChunkOrNull must resolve an already-loaded chunk, not return null");
        helper.assertTrue(result.getBlockState(origin).equals(level.getBlockState(origin)),
                "the resolved chunk must read the same real block state the level itself reports");
        helper.succeed();
    }

    /**
     * MINECRAFT-630 review (comment 58414/58415): the exact-head gap was treating generation-FULL
     * (what {@link ChunkSmoothing#loadedChunkOrNull} proves) as if it were proof that Sable's own
     * ticket-level-driven fast path ({@code LevelAccelerator.grabChunkFast}) would also hit --
     * which, under ticket churn, it is not. This calls the real combined predicate, {@link
     * ChunkSmoothing#sableNeighbourReady}, against a chunk that is genuinely both generation-FULL
     * AND ticket-FULL (this test's own structure chunk, kept loaded by the GameTest harness's own
     * ticket, not merely generated) and against a genuinely unloaded far chunk -- the same
     * production method {@link ChunkSmoothing#borderNeighboursReady} now gates every border
     * surface AND underground/overhang write on.
     */
    @GameTest(template = "flat_platform")
    public static void sableNeighbourReadyRequiresBothGenerationFullAndTicketFull(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(BlockPos.ZERO);
        int chunkX = origin.getX() >> 4;
        int chunkZ = origin.getZ() >> 4;
        helper.assertTrue(level.hasChunk(chunkX, chunkZ), "sanity: this test's own structure chunk must already be loaded");

        helper.assertTrue(ChunkSmoothing.sableNeighbourReady(level, chunkX, chunkZ),
                "a genuinely loaded, ticketed chunk is ready for Sable's own fast path -- it would never reach the forcing fallback");

        int farChunkX = 100_000;
        int farChunkZ = 100_000;
        helper.assertFalse(level.hasChunk(farChunkX, farChunkZ), "sanity: the far chunk must start unloaded");
        helper.assertFalse(ChunkSmoothing.sableNeighbourReady(level, farChunkX, farChunkZ),
                "a genuinely unloaded chunk is not ready for Sable's fast path either");
        helper.succeed();
    }
}
