package net.gatewayinvasions.core;

import java.util.List;

import dev.shadowsoffire.gateways.event.GateEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Skeleton;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.LivingFallEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Enhances all wave mobs of invasion portals:
 * <ul>
 *   <li><b>fall damage immunity</b> - fall damage is cancelled for every tagged wave mob,
 *       so portals on cliffs, in the air or over a platform work as intended,</li>
 *   <li><b>eternal aggro</b> - every two seconds each tagged wave mob re-targets the nearest
 *       player around its portal, so the horde never loses track of its prey,</li>
 *   <li><b>glowing</b> - every wave mob glows (outline visible through blocks) while its
 *       invasion is active; the effect is removed when the portal ends,</li>
 *   <li><b>unarmed zombies</b> - zombies lose all held items; each one has a small chance
 *       to instead appear holding an iron shovel.</li>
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

    /** Glowing lasts far longer than any invasion; it is removed explicitly when the portal ends. */
    private static final int GLOW_DURATION_TICKS = 20 * 60 * 60 * 24;

    /** Chance for an otherwise unarmed zombie to hold an iron shovel. */
    private static final double SHOVEL_CHANCE = 0.10;

    @SubscribeEvent
    public void onWaveEntitySpawned(GateEvent.WaveEntitySpawned event) {
        LivingEntity mob = event.getWaveEntity();
        if (mob.level().isClientSide) {
            return;
        }
        mob.addTag(TAG);
        mob.addEffect(new MobEffectInstance(MobEffects.GLOWING, GLOW_DURATION_TICKS, 0, true, false, false));
        if (mob instanceof Zombie zombie) {
            disarmZombie(zombie);
        }
        else if (mob instanceof Skeleton skeleton && skeleton.getItemBySlot(EquipmentSlot.HEAD).isEmpty()) {
            skeleton.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.LEATHER_HELMET));
        }
        if (mob instanceof Mob m && m.level() instanceof ServerLevel level) {
            retarget(m, level);
        }
    }

    /** Removes all held items from a zombie; a small chance leaves it an iron shovel. */
    private void disarmZombie(Zombie zombie) {
        zombie.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        zombie.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
        if (zombie.level() instanceof ServerLevel level && level.getRandom().nextDouble() < SHOVEL_CHANCE) {
            zombie.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SHOVEL));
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

    /** Removes the enhancement tag and glowing effect from wave mobs around a portal that just ended. */
    public static void clearTags(ServerLevel level, net.minecraft.core.BlockPos pos) {
        AABB box = new AABB(pos).inflate(AGGRO_RANGE);
        for (Entity entity : level.getEntitiesOfClass(Entity.class, box, e -> e.getTags().contains(TAG))) {
            if (entity instanceof LivingEntity living) {
                living.removeEffect(MobEffects.GLOWING);
            }
            entity.removeTag(TAG);
        }
    }
}
