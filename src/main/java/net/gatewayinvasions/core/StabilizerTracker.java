package net.gatewayinvasions.core;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tracks every loaded Rift Stabilizer in the world and provides the maximum active
 * stabilizer level for a dimension, which is what portal generation checks against.
 *
 * <p>The registry is kept fresh by the stabilizer's block entity lifecycle:
 * added on chunk load ({@code onLoad}), removed on block destruction
 * ({@code setRemoved}) and on chunk unload ({@code onChunkUnloaded}), and updated
 * in place on upgrades. A destroyed or unloaded stabilizer stops blocking portals
 * immediately, and no stale positions are consulted during portal generation.
 *
 * <p>Per the design, the stabilizer works globally: one placed stabilizer blocks the
 * corresponding portal tiers in its entire dimension, regardless of distance.
 */
public final class StabilizerTracker {

    /** dimension key -&gt; (stabilizer position -&gt; stabilizer level). */
    private static final Map<ResourceKey<Level>, Map<BlockPos, Integer>> ACTIVE = new ConcurrentHashMap<>();

    private StabilizerTracker() {}

    /** Registers a stabilizer (called on chunk load). */
    public static void add(ServerLevel level, BlockPos pos, int stabilizerLevel) {
        ACTIVE.computeIfAbsent(level.dimension(), k -> new ConcurrentHashMap<>()).put(pos.immutable(), stabilizerLevel);
    }

    /** Removes a stabilizer (called on block destruction or chunk unload). */
    public static void remove(ServerLevel level, BlockPos pos) {
        Map<BlockPos, Integer> entries = ACTIVE.get(level.dimension());
        if (entries != null) {
            entries.remove(pos.immutable());
        }
    }

    /** Refreshes the stored level of a stabilizer after an upgrade. */
    public static void update(ServerLevel level, BlockPos pos, int newLevel) {
        add(level, pos, newLevel);
    }

    /**
     * @return the maximum level among all active stabilizers of the dimension
     *         (0 when no stabilizer is loaded).
     */
    public static int getMaxLevel(ServerLevel level) {
        Map<BlockPos, Integer> entries = ACTIVE.get(level.dimension());
        if (entries == null || entries.isEmpty()) {
            return 0;
        }
        int max = 0;
        for (int stabilizerLevel : entries.values()) {
            max = Math.max(max, stabilizerLevel);
        }
        return max;
    }

    /** Drops every tracked stabilizer; called when a server stops so a reload starts clean. */
    public static void clearAll(MinecraftServer server) {
        ACTIVE.clear();
    }
}
