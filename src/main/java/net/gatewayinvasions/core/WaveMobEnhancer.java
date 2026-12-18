package net.gatewayinvasions.core;

import java.util.List;

import dev.shadowsoffire.gateways.event.GateEvent;
import net.gatewayinvasions.GatewayInvasions;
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
import net.minecraft.world.item.Item;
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
 *       to instead appear holding a shovel (10 %) or a sword (5 %, sword type by tier),</li>
 *   <li><b>tiered equipment</b> - the helmet is the only guaranteed armor piece; other
 *       slots roll per-tier chances: tier 1 leather/chain, tier 2 chain/iron with a rare
 *       diamond piece, tier 3 keeps its gear set plus a chance of a diamond piece.</li>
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

    /** Combined chance for an otherwise unarmed zombie to hold anything at all. */
    private static final double WEAPON_CHANCE = 0.10;

    /** Of the armed zombies, the share that carries a sword instead of a shovel. */
    private static final double SWORD_SHARE = 0.5;

    /** Chance per non-helmet armor slot for tier 1 (leather 60 % / chain 40 % of those). */
    private static final double TIER1_ARMOR_CHANCE = 0.35;

    /** Chance per non-helmet armor slot for tier 2 (chain 45 % / iron 45 % / diamond 10 %). */
    private static final double TIER2_ARMOR_CHANCE = 0.40;

    /** Chance for a tier 3 wave mob to receive one diamond armor piece. */
    private static final double TIER3_DIAMOND_CHANCE = 0.10;

    @SubscribeEvent
    public void onWaveEntitySpawned(GateEvent.WaveEntitySpawned event) {
        LivingEntity mob = event.getWaveEntity();
        if (mob.level().isClientSide) {
            return;
        }
        mob.addTag(TAG);
        mob.addEffect(new MobEffectInstance(MobEffects.GLOWING, GLOW_DURATION_TICKS, 0, true, false, false));
        int tier = tierOfGateway(event.getEntity());
        if (mob instanceof Zombie zombie) {
            disarmZombie(zombie, tier);
        }
        if (mob instanceof Zombie || mob instanceof Skeleton) {
            dressHumanoid(mob, tier);
        }
        else if (tier >= 3) {
            rollDiamondPiece(mob);
        }
        if (mob instanceof Mob m && m.level() instanceof ServerLevel level) {
            retarget(m, level);
        }
    }

    /**
     * Reads the difficulty tier the spawner stamped onto the gateway entity
     * (see {@link GatewaySpawner#TIER_TAG_PREFIX}); defaults to tier 1.
     */
    private static int tierOfGateway(Entity gate) {
        for (String tag : gate.getTags()) {
            if (tag.startsWith(GatewaySpawner.TIER_TAG_PREFIX)) {
                try {
                    return Math.max(1, Math.min(3, Integer.parseInt(tag.substring(GatewaySpawner.TIER_TAG_PREFIX.length()))));
                }
                catch (NumberFormatException ignored) {
                    return 1;
                }
            }
        }
        return 1;
    }

    /**
     * Removes all held items from a zombie; a small chance leaves it armed:
     * within the weapon chance, half carry a shovel and half a sword of the tier's type.
     */
    private void disarmZombie(Zombie zombie, int tier) {
        zombie.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        zombie.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
        if (!(zombie.level() instanceof ServerLevel level)) {
            return;
        }
        double roll = level.getRandom().nextDouble();
        if (roll >= WEAPON_CHANCE) {
            return;
        }
        ItemStack weapon;
        if (roll < WEAPON_CHANCE * SWORD_SHARE) {
            weapon = new ItemStack(tier >= 2 ? Items.IRON_SWORD : Items.WOODEN_SWORD);
        }
        else {
            weapon = new ItemStack(Items.IRON_SHOVEL);
        }
        zombie.setItemSlot(EquipmentSlot.MAINHAND, weapon);
    }

    /**
     * Dresses humanoid wave mobs with tiered armor: the helmet is guaranteed, every other
     * slot rolls its tier chance. Tier 1: leather helmet, leather/chain pieces.
     * Tier 2: chain helmet, chain/iron pieces with a rare diamond piece.
     */
    private void dressHumanoid(LivingEntity mob, int tier) {
        if (mob.getItemBySlot(EquipmentSlot.HEAD).isEmpty()) {
            mob.setItemSlot(EquipmentSlot.HEAD, new ItemStack(tier >= 2 ? Items.CHAINMAIL_HELMET : Items.LEATHER_HELMET));
        }
        if (tier >= 3) {
            rollDiamondPiece(mob);
            return;
        }
        double chance = tier >= 2 ? TIER2_ARMOR_CHANCE : TIER1_ARMOR_CHANCE;
        for (EquipmentSlot slot : new EquipmentSlot[] { EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET }) {
            if (!mob.getItemBySlot(slot).isEmpty()) {
                continue;
            }
            if (!(mob.level() instanceof ServerLevel level) || level.getRandom().nextDouble() >= chance) {
                continue;
            }
            mob.setItemSlot(slot, rollPiece(level, tier, slot));
        }
    }

    /** Rolls one armor piece of the given slot with the tier's material weights. */
    private ItemStack rollPiece(ServerLevel level, int tier, EquipmentSlot slot) {
        double roll = level.getRandom().nextDouble();
        Item material;
        if (tier == 1) {
            material = roll < 0.6 ? Items.LEATHER_HELMET : Items.CHAINMAIL_HELMET;
        }
        else {
            material = roll < 0.10 ? Items.DIAMOND_HELMET : (roll < 0.55 ? Items.IRON_HELMET : Items.CHAINMAIL_HELMET);
        }
        return new ItemStack(switch (slot) {
            case HEAD -> material;
            case CHEST -> chestOf(material);
            case LEGS -> legsOf(material);
            default -> bootsOf(material);
        });
    }

    private Item chestOf(Item helmet) {
        if (helmet == Items.LEATHER_HELMET) {
            return Items.LEATHER_CHESTPLATE;
        }
        if (helmet == Items.CHAINMAIL_HELMET) {
            return Items.CHAINMAIL_CHESTPLATE;
        }
        if (helmet == Items.IRON_HELMET) {
            return Items.IRON_CHESTPLATE;
        }
        return Items.DIAMOND_CHESTPLATE;
    }

    private Item legsOf(Item helmet) {
        if (helmet == Items.LEATHER_HELMET) {
            return Items.LEATHER_LEGGINGS;
        }
        if (helmet == Items.CHAINMAIL_HELMET) {
            return Items.CHAINMAIL_LEGGINGS;
        }
        if (helmet == Items.IRON_HELMET) {
            return Items.IRON_LEGGINGS;
        }
        return Items.DIAMOND_LEGGINGS;
    }

    private Item bootsOf(Item helmet) {
        if (helmet == Items.LEATHER_HELMET) {
            return Items.LEATHER_BOOTS;
        }
        if (helmet == Items.CHAINMAIL_HELMET) {
            return Items.CHAINMAIL_BOOTS;
        }
        if (helmet == Items.IRON_HELMET) {
            return Items.IRON_BOOTS;
        }
        return Items.DIAMOND_BOOTS;
    }

    /** Tier 3 keeps its gear set; a small chance upgrades one random armor slot to diamond. */
    private void rollDiamondPiece(LivingEntity mob) {
        if (!(mob.level() instanceof ServerLevel level) || level.getRandom().nextDouble() >= TIER3_DIAMOND_CHANCE) {
            return;
        }
        EquipmentSlot[] slots = { EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET };
        EquipmentSlot slot = slots[level.getRandom().nextInt(slots.length)];
        ItemStack piece = switch (slot) {
            case HEAD -> new ItemStack(Items.DIAMOND_HELMET);
            case CHEST -> new ItemStack(Items.DIAMOND_CHESTPLATE);
            case LEGS -> new ItemStack(Items.DIAMOND_LEGGINGS);
            default -> new ItemStack(Items.DIAMOND_BOOTS);
        };
        mob.setItemSlot(slot, piece);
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
