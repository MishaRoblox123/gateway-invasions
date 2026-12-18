package net.gatewayinvasions.config;

import java.util.ArrayList;
import java.util.List;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * TOML configuration for Gateway Invasions.
 *
 * <p>The SERVER config drives the whole invasion cycle: portal cadence, placement,
 * player merging, wave composition (mob id, count, equipment level, weight, HP
 * multiplier), rewards and UX toggles. The CLIENT config holds client-only comfort
 * options. TOML does not support lists of tables inside {@link ModConfigSpec}, so wave
 * and reward entries are exposed as fixed "slots" that are enabled by weight/chance.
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
    // Server: dynamic gateway (waves + rewards generated from this config)
    // ------------------------------------------------------------------
    public static final ModConfigSpec.IntValue WAVE_COUNT;
    public static final ModConfigSpec.IntValue MAX_WAVE_TIME;
    public static final ModConfigSpec.IntValue SETUP_TIME;
    public static final ModConfigSpec.IntValue GATEWAY_SIZE;
    public static final ModConfigSpec.IntValue REWARD_COUNT;
    public static final ModConfigSpec.ConfigValue<List<? extends String>> GATEWAY_POOL;
    public static final List<WaveSpec> WAVES;
    public static final List<RewardSpec> REWARDS;

    // ------------------------------------------------------------------
    // Client
    // ------------------------------------------------------------------
    public static final ModConfigSpec.BooleanValue PROXIMITY_ALERT;
    public static final ModConfigSpec.IntValue PROXIMITY_ALERT_RANGE;

    private static final int WAVE_SLOTS = 8;
    private static final int REWARD_SLOTS = 8;

    private Config() {}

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

        b.comment("Waves of the generated gateway (id 'gatewayinvasions:dynamic').").push("waves");
        WAVE_COUNT = b
            .comment("How many of the wave slots below are used, in order.")
            .defineInRange("count", 4, 1, WAVE_SLOTS);
        MAX_WAVE_TIME = b.comment("Max ticks to clear a wave.").defineInRange("maxWaveTime", 900, 100, 24000);
        SETUP_TIME = b.comment("Setup ticks before each wave starts.").defineInRange("setupTime", 100, 0, 6000);
        GATEWAY_SIZE = b
            .comment("Size of the generated portal: 0 = SMALL, 1 = MEDIUM, 2 = LARGE.")
            .defineInRange("size", 1, 0, 2);
        WAVES = buildWaveSlots(b);
        b.pop();

        b.comment("Completion rewards of the generated gateway.").push("rewards");
        REWARD_COUNT = b
            .comment("How many of the reward slots below are rolled.")
            .defineInRange("count", 4, 0, REWARD_SLOTS);
        REWARDS = buildRewardSlots(b);
        b.pop();

        b.comment("Gateway selection pool. Format '<gateway_id>;<weight>'.").push("pool");
        GATEWAY_POOL = b
            .comment("Weighted pool of Gateway definitions (datapack ids) used when opening a portal.",
                "'gatewayinvasions:dynamic' is the gateway generated from the waves/rewards above.",
                "Entries with an unbound id are skipped at spawn time.")
            .defineListAllowEmpty("gateways", List.of(
                "gatewayinvasions:dynamic;10",
                "gatewayinvasions:invasion_basic;6",
                "gatewayinvasions:invasion_elite;3"), o -> o instanceof String s && s.contains(";"));
        b.pop();

        SERVER = b.build();
    }

    /**
     * Builds the fixed wave slots. Each generated wave picks one enabled entry (weight &gt; 0)
     * at random, weighted by the {@code weight} value.
     */
    private static List<WaveSpec> buildWaveSlots(ModConfigSpec.Builder b) {
        List<WaveSpec> specs = new ArrayList<>(WAVE_SLOTS);
        String[][] defaults = {
            { "minecraft:zombie", "4", "1", "10", "1.0" },
            { "minecraft:skeleton", "4", "1", "8", "1.0" },
            { "minecraft:spider", "3", "0", "6", "1.0" },
            { "minecraft:zombie", "6", "2", "4", "1.5" },
            { "minecraft:blaze", "2", "0", "3", "1.25" },
            { "minecraft:witch", "1", "0", "2", "1.0" },
            { "minecraft:vindicator", "2", "3", "2", "1.5" },
            { "minecraft:ravager", "1", "3", "1", "1.5" }
        };
        for (int i = 0; i < WAVE_SLOTS; i++) {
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
                .comment("Gear set applied to the mob: 0 = none, 1 = leather, 2 = iron, 3 = diamond, 4 = netherite.",
                    "Mapped onto Gateways to Eternity gear sets.")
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
