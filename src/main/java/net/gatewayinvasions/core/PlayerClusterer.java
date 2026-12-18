package net.gatewayinvasions.core;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

/**
 * Groups nearby players so that players within {@code mergePortalRadius} of each other
 * share a single portal instead of receiving one portal per player.
 *
 * <p>Uses single-link clustering (breadth-first growth from each seed player). Only
 * players in the same dimension can be grouped together.
 */
public final class PlayerClusterer {

    private PlayerClusterer() {}

    /**
     * @param players the candidate players
     * @param radius  maximum distance between any linked pair of players
     * @return clusters of players, each cluster guaranteed to be in one dimension
     */
    public static List<List<ServerPlayer>> cluster(List<ServerPlayer> players, double radius) {
        double radiusSq = radius * radius;
        List<ServerPlayer> pool = new ArrayList<>(players);
        List<List<ServerPlayer>> clusters = new ArrayList<>();

        while (!pool.isEmpty()) {
            ServerPlayer seed = pool.remove(0);
            List<ServerPlayer> cluster = new ArrayList<>();
            cluster.add(seed);

            boolean grew = true;
            while (grew) {
                grew = false;
                Iterator<ServerPlayer> it = pool.iterator();
                while (it.hasNext()) {
                    ServerPlayer candidate = it.next();
                    if (nearAny(cluster, candidate, radiusSq)) {
                        cluster.add(candidate);
                        it.remove();
                        grew = true;
                    }
                }
            }
            clusters.add(cluster);
        }
        return clusters;
    }

    private static boolean nearAny(List<ServerPlayer> cluster, Player candidate, double radiusSq) {
        for (ServerPlayer member : cluster) {
            if (member.level() != candidate.level()) {
                continue;
            }
            if (member.distanceToSqr(candidate) <= radiusSq) {
                return true;
            }
        }
        return false;
    }
}
