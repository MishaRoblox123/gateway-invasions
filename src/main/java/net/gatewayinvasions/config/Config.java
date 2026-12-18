package net.gatewayinvasions.config;

import java.util.ArrayList;
import java.util.List;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * TOML configuration for Gateway Invasions.
 *
 * <p>The SERVER config drives the whole invasion cycle: portal cadence, placement,
 * player merging, tiered wave composition (mob id, count, equipment level, weight,
 * HP multiplier), rewards, the difficulty tiers and the day at which invasions stop.
 * The CLIENT config holds client-only comfort options. TOML does not support lists of
 * tables inside {@link ModConfigSpec}, so wave and reward entries are exposed as fixed
 * "slots" that are enabled by weight/chance.
 */
public final class Config {

    public static final ModConfigSpec CLIENT;
    public static final ModConfigSpec SERVER;

    // ------------------------------------------------------------------
    // Server: cadence and placement
    // ------------------------------------------------------------------
    public static final ModConfigSpec.IntValue DAYS_BETWEEN_PORTALS;
    public static final ModConfigSpec.IntValue PORTAL_DISTANCE_MIN;
    public static final ModConfigSpec.IntValue PORTAL_DISTANCE_MAX;
    public static final ModConfigSpec.IntValue MERGE_PORTAL_RADIUS;

    // ------------------------------------------------------------------
    // Server: difficulty tiers and the end of invasions
    // ------------------------------------------------------------------
    public static final ModConfigSpec.IntValue TIER1_END_DAY;
    public static final ModConfigSpec.IntValue TIER2_END_DAY;
    public static final ModConfigSpec.IntValue END_DAY;
    public static final ModConfigSpec.IntValue END_WARNING_DAYS;

    // ------------------------------------------------------------------
    // Server: UX
    // ------------------------------------------------------------------
    public static final ModConfigSpec.IntValue WARNING_MINUTES;
    public static final ModConfigSpec.IntValue MARKER_INTERVAL_SECONDS;
    public static final ModConfigSpec.IntValue MARKER_REMINDER_MINUTES;
    public static final ModConfigSpec.BooleanValue ENABLE_BOSS_BAR;
    public static final ModConfigSpec.BooleanValue ENABLE_PARTICLES;
    public static final ModConfigSpec.BooleanValue ENABLE_SOUND;
    public static final ModConfigSpec.BooleanValue ENABLE_CHAT;

    // ------------------------------------------------------------------
    // Server: dynamic gateways (waves + rewards generated from this config)
    // ------------------------------------------------------------------
    public static final ModConfigSpec.IntValue WAVE_COUNT;
    public static final ModConfigSpec.IntValue MAX_WAVE_TIME;
    public static final ModConfigSpec.IntValue SETUP_TIME;
    public static final ModConfigSpec.IntValue GATEWAY_SIZE;
    public static final ModConfigSpec.IntValue REWARD_COUNT;
    public static final List<List<WaveSpec>> TIER_WAVES;
    public static final List<RewardSpec> REWARDS;

    // ------------------------------------------------------------------
    // Client
    // ------------------------------------------------------------------
    public static final ModConfigSpec.BooleanValue PROXIMITY_ALERT;
    public static final ModConfigSpec.IntValue PROXIMITY_ALERT_RANGE;

    private static final int WAVE_SLOTS_PER_TIER = 4;
    private static final int REWARD_SLOTS = 8;
    private static final int TIER_COUNT = 3;

    private Config() {}

    /**
     * Resolves the difficulty tier (1..3) for a player's total survived days.
     * Tier 1 covers days 1..tier1EndDay, tier 2 up to tier2EndDay, tier 3 afterwards.
     */
    public static int tierForDays(long totalDays) {
        long t1 = TIER1_END_DAY.get();
        long t2 = TIER2_END_DAY.get();
        if (totalDays <= t1) {
            return 1;
        }
        return totalDays <= Math.max(t1 + 1, t2) ? 2 : 3;
    }

    static {
        // ==================== CLIENT ====================
        ModConfigSpec.Builder client = new ModConfigSpec.Builder();
        PROXIMITY_ALERT = client
            .comment("Play a soft alert sound while an active Gateway is within PROXIMITY_ALERT_RANGE blocks of you.")
            .define("proximityAlert", true);
        PROXIMITY_ALERT_RANGE = client
            .comment("Range (blocks) at which the proximity alert triggers.")
            .defineInRange("proximityAlertRange", 48, 8, 128);
        CLIENT = client.build();

        // ==================== SERVER ====================
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();

        DAYS_BETWEEN_PORTALS = b
            .comment("In-game days between portal openings per player. A day only counts while the player is online.")
            .defineInRange("daysBetweenPortals", 3, 1, 365);

        b.comment("Portal placement around the player (or the group centroid when players are merged).").push("placement");
        PORTAL_DISTANCE_MIN = b.defineInRange("portalDistanceMin", 20, 4, 256);
        PORTAL_DISTANCE_MAX = b.defineInRange("portalDistanceMax", 40, 8, 512);
        MERGE_PORTAL_RADIUS = b
            .comment("Players closer than this (blocks) to each other share a single portal, opened roughly halfway between them.")
            .defineInRange("mergePortalRadius", 100, 0, 2048);
        b.pop();

        b.comment("Difficulty progression driven by each player's total survived days (never reset).").push("difficulty");
        TIER1_END_DAY = b
            .comment("Days 1..tier1EndDay use tier 1 mobs (zombie, skeleton, spider, zombie villager).")
            .defineInRange("tier1EndDay", 33, 1, 10000);
        TIER2_END_DAY = b
            .comment("Days tier1EndDay+1..tier2EndDay use tier 2 mobs (pillager, witch, creeper, drowned).",
                "After tier2EndDay the tier 3 pool (enderman, ravager, endermite) is used.")
            .defineInRange("tier2EndDay", 66, 2, 10000);
        END_DAY = b
            .comment("Total survived day at which invasions stop completely. Portals no longer open for players past this day.")
            .defineInRange("endDay", 99, 1, 100000);
        END_WARNING_DAYS = b
            .comment("How many days before endDay the 'invasions are ending' chat warning is sent.")
            .defineInRange("endWarningDays", 5, 0, 365);
        b.pop();

        b.comment("User experience options.").push("ux");
        WARNING_MINUTES = b
            .comment("Minutes before the portal opens when the first chat warning is sent.")
            .defineInRange("warningMinutes", 5, 0, 60);
        MARKER_INTERVAL_SECONDS = b
            .comment("Seconds between vertical particle markers above an open portal.")
            .defineInRange("markerIntervalSeconds", 30, 1, 600);
        MARKER_REMINDER_MINUTES = b
            .comment("Minutes between chat reminders with portal coordinates while no player is nearby.")
            .defineInRange("markerReminderMinutes", 5, 1, 120);
        ENABLE_BOSS_BAR = b
            .comment("If true, generated gateways use the standard Gateway boss bar with wave progress.")
            .define("enableBossBar", true);
        ENABLE_PARTICLES = b
            .comment("Play opening particles and periodic marker particles.")
            .define("enableParticles", true);
        ENABLE_SOUND = b
            .comment("Play sound effects when a portal opens.")
            .define("enableSound", true);
        ENABLE_CHAT = b
            .comment("Send chat warnings, opening and completion messages.")
            .define("enableChat", true);
        b.pop();

        b.comment("Waves of the generated gateways (one per difficulty tier).").push("waves");
        WAVE_COUNT = b
            .comment("How many waves each generated gateway has.")
            .defineInRange("count", 4, 1, 16);
        MAX_WAVE_TIME = b.comment("Max ticks to clear a wave.").defineInRange("maxWaveTime", 900, 100, 24000);
        SETUP_TIME = b.comment("Setup ticks before each wave starts.").defineInRange("setupTime", 100, 0, 6000);
        GATEWAY_SIZE = b
            .comment("Size of the generated portal: 0 = SMALL, 1 = MEDIUM, 2 = LARGE.")
            .defineInRange("size", 1, 0, 2);
        TIER_WAVES = buildTierWaveSlots(b);
        b.pop();

        b.comment("Completion rewards of the generated gateways.").push("rewards");
        REWARD_COUNT = b
            .comment("How many of the reward slots below are rolled.")
            .defineInRange("count", 4, 0, REWARD_SLOTS);
        REWARDS = buildRewardSlots(b);
        b.pop();

        SERVER = b.build();
    }

    /**
     * Builds the per-tier wave slot tables. All mobs are vanilla Overworld spawns.
     * Each generated wave picks one enabled entry (weight &gt; 0) at random, weighted.
     */
    private static List<List<WaveSpec>> buildTierWaveSlots(ModConfigSpec.Builder b) {
        // Tiers 1 and 2 use equipmentLevel 0 (no GTE gear set): armor is dressed by the mod
        // code with per-slot chances. Only tier 3 statics keep gear sets.
        b.comment("Tier 1 (early game): zombies, skeletons, spiders, zombie villagers. Armor (leather/chain) is applied by the mod code.").push("tier1");
        List<WaveSpec> tier1 = buildSlots(b, new String[][]{
            { "minecraft:zombie", "4", "0", "10", "1.0" },
            { "minecraft:skeleton", "4", "0", "8", "1.0" },
            { "minecraft:spider", "3", "0", "6", "1.0" },
            { "minecraft:zombie_villager", "3", "0", "4", "1.0" }
        });
        b.pop();

        b.comment("Tier 2 (mid game): witches, creepers, zombies (no pillagers). Armor (chain/iron, rare diamond) is applied by the mod code.").push("tier2");
        List<WaveSpec> tier2 = buildSlots(b, new String[][]{
            { "minecraft:witch", "1", "0", "6", "1.0" },
            { "minecraft:creeper", "2", "0", "6", "1.0" },
            { "minecraft:zombie", "4", "0", "8", "1.0" }
        });
        b.pop();

        b.comment("Tier 3 (late game): endermen, ravagers, endermites (phantom disabled by default).").push("tier3");
        List<WaveSpec> tier3 = buildSlots(b, new String[][]{
            { "minecraft:enderman", "2", "0", "10", "1.5" },
            { "minecraft:ravager", "1", "0", "6", "1.5" },
            { "minecraft:endermite", "4", "0", "4", "2.0" },
            { "minecraft:phantom", "2", "0", "0", "1.0" }
        });
        b.pop();

        return List.of(tier1, tier2, tier3);
    }

    private static List<WaveSpec> buildSlots(ModConfigSpec.Builder b, String[][] defaults) {
        List<WaveSpec> specs = new ArrayList<>(defaults.length);
        for (int i = 0; i < defaults.length; i++) {
            String[] d = defaults[i];
            b.push("slot" + i);
            specs.add(new WaveSpec(b, d[0], Integer.parseInt(d[1]), Integer.parseInt(d[2]), Integer.parseInt(d[3]), Double.parseDouble(d[4])));
            b.pop();
        }
        return List.copyOf(specs);
    }

    /**
     * Builds the fixed reward slots. At gateway generation each slot is rolled against
     * its {@code chance}; successful rolls become Gateway stack rewards.
     */
    private static List<RewardSpec> buildRewardSlots(ModConfigSpec.Builder b) {
        List<RewardSpec> specs = new ArrayList<>(REWARD_SLOTS);
        Object[][] defaults = {
            { "minecraft:diamond", 0.75, 1, 2 },
            { "minecraft:emerald", 0.75, 1, 3 },
            { "minecraft:iron_ingot", 0.9, 2, 6 },
            { "minecraft:golden_apple", 0.35, 1, 1 },
            { "minecraft:experience_bottle", 0.6, 2, 5 },
            { "minecraft:gold_ingot", 0.8, 2, 5 },
            { "minecraft:ender_pearl", 0.4, 1, 2 },
            { "minecraft:netherite_scrap", 0.1, 1, 1 }
        };
        for (int i = 0; i < REWARD_SLOTS; i++) {
            Object[] d = defaults[i];
            b.push("slot" + i);
            specs.add(new RewardSpec(b, (String) d[0], (Double) d[1], (Integer) d[2], (Integer) d[3]));
            b.pop();
        }
        return List.copyOf(specs);
    }

    /** One configurable wave entry: which mob, how many, how geared, how often, how tanky. */
    public static final class WaveSpec {
        private final ModConfigSpec.ConfigValue<String> mobId;
        private final ModConfigSpec.IntValue count;
        private final ModConfigSpec.IntValue equipmentLevel;
        private final ModConfigSpec.IntValue weight;
        private final ModConfigSpec.DoubleValue hpMultiplier;

        private WaveSpec(ModConfigSpec.Builder b, String defMob, int defCount, int defEquip, int defWeight, double defHp) {
            this.mobId = b.comment("Registry id of the entity spawned by this entry.").define("mobId", defMob);
            this.count = b.comment("Copies spawned when this entry is picked.").defineInRange("count", defCount, 1, 64);
            this.equipmentLevel = b
                .comment("Gear set applied to the mob: 0 = none, 1 = chain+bow, 2 = gold+axe, 3 = iron, 4 = iron+diamond.",
                    "Mapped onto the gear sets shipped by Gateways to Eternity 1.21.1.")
                .defineInRange("equipmentLevel", defEquip, 0, 4);
            this.weight = b
                .comment("Relative chance for this entry to be picked for a wave. 0 disables the entry.")
                .defineInRange("weight", defWeight, 0, 1000);
            this.hpMultiplier = b
                .comment("Multiplier applied to the mob's max health (1.0 = unchanged).")
                .defineInRange("hpMultiplier", defHp, 0.25, 50.0);
        }

        public String mobId() { return this.mobId.get(); }
        public int count() { return this.count.get(); }
        public int equipmentLevel() { return this.equipmentLevel.get(); }
        public int weight() { return this.weight.get(); }
        public double hpMultiplier() { return this.hpMultiplier.get(); }
    }

    /** One configurable reward entry: item, drop chance and rolled stack size. */
    public static final class RewardSpec {
        private final ModConfigSpec.ConfigValue<String> itemId;
        private final ModConfigSpec.DoubleValue chance;
        private final ModConfigSpec.IntValue minCount;
        private final ModConfigSpec.IntValue maxCount;

        private RewardSpec(ModConfigSpec.Builder b, String defItem, double defChance, int defMin, int defMax) {
            this.itemId = b.comment("Registry id of the rewarded item.").define("itemId", defItem);
            this.chance = b.comment("Chance [0..1] that this reward is included in the gateway.").defineInRange("chance", defChance, 0.0, 1.0);
            this.minCount = b.defineInRange("minCount", defMin, 1, 64);
            this.maxCount = b.defineInRange("maxCount", defMax, 1, 64);
        }

        public String itemId() { return this.itemId.get(); }
        public double chance() { return this.chance.get(); }
        public int minCount() { return this.minCount.get(); }
        public int maxCount() { return this.maxCount.get(); }
    }
}
