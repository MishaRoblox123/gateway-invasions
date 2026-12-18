package net.gatewayinvasions.core;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/**
 * Finds a position for a portal around a center point.
 *
 * <p>A surface position is valid when:
 * <ul>
 *   <li>it lies within the world border</li>
 *   <li>the portal rests on a block that provides collision - slabs, stairs, carpets and
 *       snow layers count as valid ground; plants (grass, flowers) and fluids are skipped</li>
 *   <li>the ground is not water or lava</li>
 *   <li>three blocks of air are available above the surface (room for the portal)</li>
 * </ul>
 *
 * <p>If no safe surface exists within the search range, the portal is opened in the air
 * (3 blocks above the terrain at the group centroid) and flagged with
 * {@code needsPlatform = true}: the spawner then builds a temporary dirt platform under
 * the portal, which evaporates together with the portal when it ends.
 */
public final class PortalPlacer {

    private static final int MAX_ATTEMPTS = 25;

    /** How many collision-free blocks (plants, fluids) the surface search may descend past. */
    private static final int MAX_DESCENT = 8;

    /** How many random columns are fully scanned (bedrock to build limit) as a last resort. */
    private static final int COLUMN_SCANS = 5;

    /** Height of the air fallback above the highest motion-blocking block of the column. */
    private static final int AIR_FALLBACK_HEIGHT = 3;

    private PortalPlacer() {}

    /**
     * A resolved spawn position plus whether the portal will hang in the air and needs
     * a temporary platform underneath.
     */
    public record SpawnTarget(BlockPos pos, boolean needsPlatform) {}

    /**
     * Finds a spot for the portal: up to {@value MAX_ATTEMPTS} random surface positions at a
     * distance in [min, max] from {@code center}, and - if none is safe - an air position
     * 3 blocks above the terrain at the center.
     *
     * @return the spawn target, or null only if even the air fallback is impossible
     *         (center outside the world border)
     */
    public static SpawnTarget findSpawnPos(ServerLevel level, Vec3 center, int min, int max, RandomSource random) {
        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            double angle = random.nextDouble() * Math.PI * 2.0;
            double dist = min + random.nextDouble() * Math.max(0, max - min);

            int x = (int) Math.round(center.x + Math.cos(angle) * dist);
            int z = (int) Math.round(center.z + Math.sin(angle) * dist);

            if (!level.getWorldBorder().isWithinBounds(x, z)) {
                continue;
            }

            BlockPos pos = surfaceAt(level, x, z);
            if (pos != null) {
                return new SpawnTarget(pos, false);
            }
        }

        // No surface found in range: scan whole columns (ignoring the 40 block horizontal
        // limit for vertical placement) for any position with support and clearance.
        for (int column = 0; column < COLUMN_SCANS; column++) {
            double angle = random.nextDouble() * Math.PI * 2.0;
            double dist = min + random.nextDouble() * Math.max(0, max - min);

            int x = (int) Math.round(center.x + Math.cos(angle) * dist);
            int z = (int) Math.round(center.z + Math.sin(angle) * dist);

            if (!level.getWorldBorder().isWithinBounds(x, z)) {
                continue;
            }

            BlockPos pos = columnScan(level, x, z);
            if (pos != null) {
                return new SpawnTarget(pos, false);
            }
        }

        BlockPos air = airFallback(level, center);
        return air == null ? null : new SpawnTarget(air, true);
    }

    /**
     * Resolves the actual ground surface for a column: starts at the heightmap top and
     * descends past plants and fluids until a block with collision (full cube, slab,
     * stair, carpet, ...) is found, then validates fluids and vertical clearance.
     *
     * @return the portal's bottom position resting on the supporting block, or null
     */
    private static BlockPos surfaceAt(ServerLevel level, int x, int z) {
        int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        BlockPos ground = new BlockPos(x, top - 1, z);

        for (int descent = 0; descent <= MAX_DESCENT && ground.getY() > level.getMinBuildHeight(); descent++) {
            BlockState state = level.getBlockState(ground);
            if (!state.getCollisionShape(level, ground).isEmpty()) {
                BlockPos pos = ground.above();

                if (!level.getFluidState(ground).isEmpty() || !level.getFluidState(pos).isEmpty()) {
                    return null;
                }
                for (int j = 0; j < 3; j++) {
                    BlockPos check = pos.above(j);
                    if (!level.getBlockState(check).getCollisionShape(level, check).isEmpty()) {
                        return null;
                    }
                }
                return pos;
            }
            ground = ground.below();
        }
        return null;
    }

    /**
     * Scans the full column (min build height to build limit) for any position with a
     * supporting block below, no fluids and 3 blocks of clearance. Among all valid spots
     * the one closest to the natural surface is returned, so the portal does not end up
     * in a random cave when a surface spot is possible.
     */
    private static BlockPos columnScan(ServerLevel level, int x, int z) {
        int surface = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        BlockPos best = null;
        int bestDistance = Integer.MAX_VALUE;

        for (int y = level.getMinBuildHeight() + 2; y <= level.getMaxBuildHeight() - 4; y++) {
            if (hasSupportAndClearance(level, x, y, z)) {
                int distance = Math.abs(y - surface);
                if (distance < bestDistance) {
                    bestDistance = distance;
                    best = new BlockPos(x, y, z);
                }
            }
        }
        return best;
    }

    /** Support below, no fluids, and three empty-collision blocks above the position. */
    private static boolean hasSupportAndClearance(ServerLevel level, int x, int y, int z) {
        BlockPos ground = new BlockPos(x, y - 1, z);
        BlockPos pos = new BlockPos(x, y, z);

        if (level.getBlockState(ground).getCollisionShape(level, ground).isEmpty()) {
            return false;
        }
        if (!level.getFluidState(ground).isEmpty() || !level.getFluidState(pos).isEmpty()) {
            return false;
        }
        for (int j = 0; j < 3; j++) {
            BlockPos check = pos.above(j);
            if (!level.getBlockState(check).getCollisionShape(level, check).isEmpty()) {
                return false;
            }
        }
        return true;
    }

    /**
     * Air fallback: floats the portal a few blocks above the terrain at the center point,
     * so a missing safe surface never blocks the invasion. The spawner builds a temporary
     * dirt platform under a floating portal.
     */
    private static BlockPos airFallback(ServerLevel level, Vec3 center) {
        int x = (int) Math.round(center.x);
        int z = (int) Math.round(center.z);
        if (!level.getWorldBorder().isWithinBounds(x, z)) {
            return null;
        }

        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) + AIR_FALLBACK_HEIGHT;
        y = Math.max(level.getMinBuildHeight() + 2, Math.min(level.getMaxBuildHeight() - 4, y));
        return new BlockPos(x, y, z);
    }
}
