package net.gatewayinvasions.core;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;

import dev.shadowsoffire.gateways.gate.normal.NormalGateway;
import net.gatewayinvasions.GatewayInvasions;
import net.gatewayinvasions.config.Config;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

/**
 * Translates the TOML wave/reward configuration into a real Gateways to Eternity
 * definition: {@code gatewayinvasions:dynamic}, written as a world-level datapack at
 * {@code <world>/datapacks/gatewayinvasions_dynamic/}.
 *
 * <p>Gateways to Eternity loads Gateway definitions from the {@code gateways} folder of
 * any datapack (its {@link GatewayRegistry} is a Placebo dynamic registry), so the
 * generated file is picked up by the vanilla datapack pipeline and validated by the
 * same codecs the mod itself uses. After the file is (re)written, it becomes active on
 * the next {@code /reload} or server start.
 */
public class DynamicGatewayDatapack {

    /** Registry id of the generated gateway for a difficulty tier (1..3). */
    public static ResourceLocation tierId(int tier) {
        return ResourceLocation.fromNamespaceAndPath(GatewayInvasions.MODID, "dynamic_tier" + Math.max(1, Math.min(3, tier)));
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    /**
     * Maps the config's abstract equipment levels onto the gear sets actually shipped by
     * Gateways to Eternity 1.21.1 (data/gateways/gear_sets/): chain_with_bow, gold_with_axe,
     * iron, iron_with_diamond.
     */
    private static final String[] GEAR_SETS = {
        "", "gateways:chain_with_bow", "gateways:gold_with_axe", "gateways:iron", "gateways:iron_with_diamond"
    };

    @SubscribeEvent
    public void onServerStarted(ServerStartedEvent event) {
        this.write(event.getServer());
    }

    /**
     * Mod-bus listener (registered via {@code modBus.addListener} in the mod constructor):
     * {@link ModConfigEvent} is an FML mod-bus event and must not be registered on the game bus.
     */
    public static void onConfigReloaded(ModConfigEvent.Reloading event) {
        if (event.getConfig().getSpec() == Config.SERVER) {
            MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
            if (server != null) {
                new DynamicGatewayDatapack().write(server);
            }
        }
    }

    /** Writes (or removes) the generated datapack folder for the current world. */
    private void write(MinecraftServer server) {
        Path packDir = server.getWorldPath(LevelResource.ROOT).resolve("datapacks").resolve("gatewayinvasions_dynamic");
        try {
            if (Config.WAVE_COUNT.get() <= 0) {
                Files.deleteIfExists(packDir);
                return;
            }

            Path dataDir = packDir.resolve("data").resolve(GatewayInvasions.MODID).resolve("gateways");
            Files.createDirectories(dataDir);
            Files.writeString(packDir.resolve("pack.mcmeta"), PACK_META);

            // One gateway per difficulty tier; remove the pre-tiering dynamic.json if present.
            Files.deleteIfExists(dataDir.resolve("dynamic.json"));
            for (int tier = 1; tier <= 3; tier++) {
                JsonObject gate = buildGateway(tier);
                var result = NormalGateway.CODEC.parse(JsonOps.INSTANCE, gate).result();
                if (result.isEmpty()) {
                    GatewayInvasions.LOGGER.error("Generated tier {} gateway JSON failed codec validation; not writing it.", tier);
                    continue;
                }
                Files.writeString(dataDir.resolve("dynamic_tier" + tier + ".json"), GSON.toJson(gate));
            }
            GatewayInvasions.LOGGER.info("Wrote the dynamic Gateway definitions (3 difficulty tiers) to {}. Run /reload to apply changes.", dataDir);
        }
        catch (IOException ex) {
            GatewayInvasions.LOGGER.error("Failed to write the dynamic Gateway datapack.", ex);
        }
    }

    /**
     * Builds the {@code gateways:normal} JSON object for one difficulty tier:
     * {@code waveCount} waves, each spawning one randomly-weighted entry from that
     * tier's pool, with the final wave carrying the rolled completion rewards.
     */
    static JsonObject buildGateway(int tier) {
        net.minecraft.util.RandomSource random = net.minecraft.util.RandomSource.create();
        List<Config.WaveSpec> tierSlots = Config.TIER_WAVES.get(Math.max(1, Math.min(3, tier)) - 1);

        JsonObject gate = new JsonObject();
        gate.addProperty("type", "gateways:normal");
        gate.addProperty("size", switch (Config.GATEWAY_SIZE.get()) {
            case 0 -> "SMALL";
            case 2 -> "LARGE";
            default -> "MEDIUM";
        });
        // Placebo's color codec only accepts string colors in "#RRGGBB" form.
        gate.addProperty("color", switch (tier) {
            case 3 -> "#8A2BE2";
            case 2 -> "#E25822";
            default -> "#3CB043";
        });

        JsonArray waves = new JsonArray();
        int waveCount = Config.WAVE_COUNT.get();
        for (int i = 0; i < waveCount; i++) {
            waves.add(buildWave(random, tierSlots, i == waveCount - 1));
        }
        gate.add("waves", waves);

        JsonArray rewards = buildRewards(random);
        if (!rewards.isEmpty()) {
            gate.add("rewards", rewards);
        }

        JsonObject rules = new JsonObject();
        rules.addProperty("spacing", 16.0);
        gate.add("rules", rules);

        if (Config.ENABLE_BOSS_BAR.get()) {
            JsonObject boss = new JsonObject();
            boss.addProperty("mode", "boss_bar");
            gate.add("boss_event", boss);
        }
        return gate;
    }

    /** One wave: a weighted-random mob entry from the tier pool plus GTE wave modifiers for gear and HP. */
    /**
     * One wave: two randomly-weighted mob entries from the tier pool (so waves mix
     * different mob types, e.g. zombies + skeletons), plus GTE wave modifiers for gear
     * and HP. The final wave carries the rolled completion rewards.
     */
    private static JsonObject buildWave(net.minecraft.util.RandomSource random, List<Config.WaveSpec> tierSlots, boolean finalWave) {
        Config.WaveSpec first = pickWeighted(random, tierSlots, null);
        Config.WaveSpec second = pickWeighted(random, tierSlots, first.mobId());

        JsonArray entities = new JsonArray();
        if (second == null) {
            entities.add(buildEntity(first, Math.max(1, first.count())));
        }
        else {
            // Split the wave's total count randomly between the two rolled mob types.
            int total = Math.max(2, first.count());
            int firstCount = 1 + random.nextInt(total - 1);
            entities.add(buildEntity(first, firstCount));
            entities.add(buildEntity(second, total - firstCount));
        }

        JsonObject wave = new JsonObject();
        wave.add("entities", entities);
        wave.addProperty("max_wave_time", Config.MAX_WAVE_TIME.get() + (finalWave ? 300 : 0));
        wave.addProperty("setup_time", Config.SETUP_TIME.get());
        return wave;
    }

    /** One entity entry: mob id, count and the tier slot's gear/HP modifiers. */
    private static JsonObject buildEntity(Config.WaveSpec spec, int count) {
        JsonObject entity = new JsonObject();
        entity.addProperty("entity", spec.mobId());
        entity.addProperty("count", count);

        JsonArray modifiers = new JsonArray();
        String gearSet = GEAR_SETS[Math.min(spec.equipmentLevel(), GEAR_SETS.length - 1)];
        if (!gearSet.isEmpty()) {
            JsonObject gear = new JsonObject();
            gear.addProperty("type", "gateways:gear_set");
            gear.addProperty("gear_set", gearSet);
            modifiers.add(gear);
        }
        if (Math.abs(spec.hpMultiplier() - 1.0) > 1.0E-3) {
            // RandomAttributeModifier (constant mode): attribute, operation, value (float).
            JsonObject hp = new JsonObject();
            hp.addProperty("type", "gateways:attribute");
            hp.addProperty("attribute", "minecraft:generic.max_health");
            hp.addProperty("operation", "add_multiplied_total");
            double amount = Math.max(-0.9, spec.hpMultiplier() - 1.0);
            hp.addProperty("value", amount);
            modifiers.add(hp);
        }
        if (!modifiers.isEmpty()) {
            entity.add("modifiers", modifiers);
        }
        return entity;
    }

    /**
     * Weighted random selection among enabled (weight > 0, valid mob id) slots of a tier
     * pool. When {@code excludeMobId} is non-null the selection is used for the second
     * wave member and returns null if no different mob type is available.
     */
    private static Config.WaveSpec pickWeighted(net.minecraft.util.RandomSource random, List<Config.WaveSpec> tierSlots, String excludeMobId) {
        List<Config.WaveSpec> enabled = tierSlots.stream()
            .filter(w -> w.weight() > 0)
            .filter(w -> excludeMobId == null || !w.mobId().equals(excludeMobId))
            .filter(w -> {
                try {
                    return BuiltInRegistries.ENTITY_TYPE.containsKey(ResourceLocation.parse(w.mobId()));
                }
                catch (Exception ex) {
                    return false;
                }
            })
            .toList();

        if (enabled.isEmpty()) {
            // Absolute fallback so the gateway never ends up with an empty wave;
            // for the second member (exclusion set) there is simply no second type.
            return excludeMobId == null ? tierSlots.get(0) : null;
        }

        int total = enabled.stream().mapToInt(Config.WaveSpec::weight).sum();
        int roll = random.nextInt(total);
        for (Config.WaveSpec spec : enabled) {
            roll -= spec.weight();
            if (roll < 0) {
                return spec;
            }
        }
        return enabled.get(enabled.size() - 1);
    }

    /** Rolls each reward slot against its chance; hits become stack rewards. */
    private static JsonArray buildRewards(net.minecraft.util.RandomSource random) {
        JsonArray rewards = new JsonArray();
        int count = Math.min(Config.REWARD_COUNT.get(), Config.REWARDS.size());
        for (int i = 0; i < count; i++) {
            Config.RewardSpec spec = Config.REWARDS.get(i);
            if (random.nextDouble() >= spec.chance()) {
                continue;
            }
            JsonObject stack = new JsonObject();
            stack.addProperty("id", spec.itemId());
            int amount = spec.minCount() + random.nextInt(Math.max(1, spec.maxCount() - spec.minCount() + 1));
            stack.addProperty("count", amount);

            JsonObject reward = new JsonObject();
            reward.addProperty("type", "gateways:stack");
            reward.add("stack", stack);
            rewards.add(reward);
        }
        return rewards;
    }

    private static final String PACK_META = """
        {
          "pack": {
            "description": "Gateway Invasions - dynamic gateway generated from the server config.",
            "pack_format": 48
          }
        }
        """;
}
