package net.gatewayinvasions.core;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/**
 * Finds a safe surface position for a portal around a center point.
 *
 * <p>A position is considered safe when:
 * <ul>
 *   <li>it lies within the world border</li>
 *   <li>the block below has a solid top surface</li>
 *   <li>it is not inside water or lava</li>
 *   <li>three blocks of air are available above the surface (room for the portal)</li>
 * </ul>
 */
public final class PortalPlacer {

    private static final int MAX_ATTEMPTS = 25;

    private PortalPlacer() {}

    /**
     * Attempts to find a safe spot at a random distance in [min, max] from {@code center}.
     *
     * @return the surface position (bottom block of the portal), or null if no safe spot was found
     */
    public static BlockPos findSpawnPos(ServerLevel level, Vec3 center, int min, int max, RandomSource random) {
        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            double angle = random.nextDouble() * Math.PI * 2.0;
            double dist = min + random.nextDouble() * Math.max(0, max - min);

            int x = (int) Math.round(center.x + Math.cos(angle) * dist);
            int z = (int) Math.round(center.z + Math.sin(angle) * dist);

            if (!level.getWorldBorder().isWithinBounds(x, z)) {
                continue;
            }

            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            BlockPos pos = new BlockPos(x, y, z);
            if (isSafe(level, pos)) {
                return pos;
            }
        }
        return null;
    }

    /** Checks solidity, fluids and vertical clearance for a candidate surface block. */
    public static boolean isSafe(ServerLevel level, BlockPos pos) {
        if (pos.getY() <= level.getMinBuildHeight() + 1 || pos.getY() >= level.getMaxBuildHeight() - 3) {
            return false;
        }

        BlockPos below = pos.below();
        if (!level.getBlockState(below).isSolidRender(level, below)) {
            return false;
        }
        if (!level.getFluidState(below).isEmpty() || !level.getFluidState(pos).isEmpty()) {
            return false;
        }

        for (int i = 0; i < 3; i++) {
            BlockPos check = pos.above(i);
            if (!level.getBlockState(check).getCollisionShape(level, check).isEmpty()) {
                return false;
            }
        }
        return true;
    }
}
