package net.gatewayinvasions.core;

import java.util.List;

import dev.shadowsoffire.gateways.event.GateEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.LivingFallEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Enhances all wave mobs of invasion portals:
 * <ul>
 *   <li><b>Fall damage immunity</b> - fall damage is cancelled for every tagged wave mob,
 *       so portals on cliffs, in the air or over a platform work as intended,</li>
 *   <li><b>eternal aggro</b> - every two seconds each tagged wave mob re-targets the nearest
 *       player around its portal, so the horde never loses track of its prey.</li>
 * </ul>
 *
 * <p>Mobs are marked with a persistent scoreboard tag, so enhancement survives server
 * restarts. The tag is removed when the portal ends, restoring normal behaviour.
 */
public class WaveMobEnhancer {

    public static final String TAG = "gatewayinvasions_wave";

    private static final double AGGRO_RANGE = 64.0;
    private static final double AGGRO_RANGE_SQ = AGGRO_RANGE * AGGRO_RANGE;
    private static final int RETARGET_INTERVAL_TICKS = 40;

    @SubscribeEvent
    public void onWaveEntitySpawned(GateEvent.WaveEntitySpawned event) {
        LivingEntity mob = event.getWaveEntity();
        if (mob.level().isClientSide) {
            return;
        }
        mob.addTag(TAG);
        if (mob instanceof Mob m && m.level() instanceof ServerLevel level) {
            retarget(m, level);
        }
    }

    @SubscribeEvent
    public void onLivingFall(LivingFallEvent event) {
        if (!event.getEntity().level().isClientSide && event.getEntity().getTags().contains(TAG)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onServerTick(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount() % RETARGET_INTERVAL_TICKS != 0) {
            return;
        }

        InvasionWorldData data = InvasionWorldData.get(event.getServer());
        for (ActivePortal portal : data.getActive()) {
            ServerLevel level = event.getServer().getLevel(portal.dim());
            if (level == null) {
                continue;
            }

            AABB box = new AABB(portal.pos()).inflate(AGGRO_RANGE);
            List<Mob> mobs = level.getEntitiesOfClass(Mob.class, box, mob -> mob.getTags().contains(TAG));
            for (Mob mob : mobs) {
                retarget(mob, level);
            }
        }
    }

    /** Points the mob at the closest player so it never loses track of its prey. */
    private void retarget(Mob mob, ServerLevel level) {
        ServerPlayer target = null;
        double bestDistanceSq = AGGRO_RANGE_SQ;
        for (ServerPlayer player : level.players()) {
            if (!player.isAlive() || player.isSpectator()) {
                continue;
            }
            double distanceSq = player.distanceToSqr(mob);
            if (distanceSq < bestDistanceSq) {
                bestDistanceSq = distanceSq;
                target = player;
            }
        }
        if (target != null) {
            mob.setTarget(target);
        }
    }

    /** Removes the enhancement tag from wave mobs around a portal that just ended. */
    public static void clearTags(ServerLevel level, net.minecraft.core.BlockPos pos) {
        AABB box = new AABB(pos).inflate(AGGRO_RANGE);
        for (Entity entity : level.getEntitiesOfClass(Entity.class, box, e -> e.getTags().contains(TAG))) {
            entity.removeTag(TAG);
        }
    }
}
