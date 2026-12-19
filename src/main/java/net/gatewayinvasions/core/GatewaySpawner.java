package net.gatewayinvasions.core;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import dev.shadowsoffire.gateways.entity.GatewayEntity;
import dev.shadowsoffire.gateways.gate.Gateway;
import dev.shadowsoffire.gateways.gate.GatewayRegistry;
import dev.shadowsoffire.gateways.gate.normal.NormalGateway;
import dev.shadowsoffire.placebo.reload.DynamicHolder;
import net.gatewayinvasions.GatewayInvasions;
import net.gatewayinvasions.config.Config;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction.Axis;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.util.FakePlayerFactory;

/**
 * Opens Gateways to Eternity portals through the mod's public API, mirroring the exact
 * flow used by {@code GatePearlItem}:
 *
 * <ol>
 *   <li>resolve a weighted-random {@link DynamicHolder} of {@link Gateway} from {@link GatewayRegistry},</li>
 *   <li>{@code gateway.createEntity(level, summoner)},</li>
 *   <li>position on the surface, enforce inter-portal spacing and vertical clearance,</li>
 *   <li>{@code level.addFreshEntity(entity)} + {@code entity.onGateCreated()}.</li>
 * </ol>
 *
 * <p>The selected gateway can be any datapack definition: the dynamically generated
 * {@code gatewayinvasions:dynamic} (built from the TOML waves/rewards), the gateways
 * shipped by this mod, or any third-party id listed in {@code pool.gateways}.
 */
public final class GatewaySpawner {

    /** Scoreboard tag prefix stamped on gateway entities so wave mobs can read their tier. */
    public static final String TIER_TAG_PREFIX = "gatewayinvasions_tier_";

    private GatewaySpawner() {}

    /** Touches the registry early so misconfiguration is visible in logs at startup. */
    public static void warmup() {
        GatewayInvasions.LOGGER.info("GatewayRegistry exposes {} gateway definitions.", GatewayRegistry.INSTANCE.getKeys().size());
    }

    /**
     * Opens a Gateway portal at the given surface position.
     *
     * @param level   the level to open the portal in
     * @param pos     safe surface position (see {@link PortalPlacer})
     * @param targets players the portal was scheduled for; used for messages and as the summoner
     * @return true if the portal was spawned
     */
    public static boolean spawnGateway(ServerLevel level, BlockPos pos, List<ServerPlayer> targets) {
        return spawnGateway(level, pos, targets, false, 0);
    }

    /**
     * Opens a Gateway portal at the given position.
     *
     * @param needsPlatform when true (air fallback), a temporary dirt platform is built
     *                      under the portal and evaporates when the portal ends
     * @param forcedTier    0 = automatic tier from the players' play time; 1-3 = the
     *                      basic/normal/hard difficulty chosen by the spawn command
     */
    public static boolean spawnGateway(ServerLevel level, BlockPos pos, List<ServerPlayer> targets, boolean needsPlatform, int forcedTier) {
        int tier = forcedTier > 0 ? forcedTier : tierForGroup(level, targets);

        // Rift Stabilizer check: before anything is created, a stabilizer able to seal
        // this tier cancels the generation entirely. Every spawn path of the mod
        // (daily scheduler and the spawn command) funnels through this single method.
        int stabilizerLevel = StabilizerTracker.getMaxLevel(level);
        if (stabilizerLevel >= tier) {
            GatewayInvasions.LOGGER.info("A tier {} rift was sealed by a level {} Rift Stabilizer.", tier, stabilizerLevel);
            announceBlocked(level, pos, tier, targets);
            return false;
        }

        DynamicHolder<Gateway> holder = pickGateway(level, tier);
        if (!holder.isBound()) {
            GatewayInvasions.LOGGER.error("No bound Gateway definition could be resolved; skipping portal spawn.");
            return false;
        }

        Gateway gateway = holder.get();
        Player summoner = nearestTarget(level, pos, targets);
        if (summoner == null) {
            summoner = FakePlayerFactory.getMinecraft(level);
        }

        GatewayEntity entity = gateway.createEntity(level, summoner);
        BlockState surface = level.getBlockState(pos.below());
        entity.setPos(pos.getX() + 0.5, pos.getY() + (surface.isAir() ? 0 : surface.getCollisionShape(level, pos.below()).max(Axis.Y)), pos.getZ() + 0.5);

        // Enforce the same spacing rules as GatePearlItem so two portals cannot overlap.
        double spacing = Math.max(8.0, gateway.rules().spacing());
        if (!level.getEntitiesOfClass(GatewayEntity.class, entity.getBoundingBox().inflate(spacing)).isEmpty()) {
            return false;
        }

        // Air-fallback portals get their temporary platform before the collision check,
        // so the portal never collides with the very ground it is supposed to float over.
        long[] platform = needsPlatform ? buildPlatform(level, pos) : new long[0];

        int lifts = 0;
        while (!level.noCollision(entity) && lifts++ < 4) {
            entity.setPos(entity.getX(), entity.getY() + 1, entity.getZ());
        }
        if (!level.noCollision(entity)) {
            GatewayInvasions.LOGGER.warn("No vertical space for a Gateway at {} in {}; carving space so it can open anyway.",
                pos, level.dimension().location());
            carveSpace(level, entity.getBoundingBox());
        }

        level.addFreshEntity(entity);
        entity.onGateCreated();
        entity.addTag(TIER_TAG_PREFIX + tier);

        registerMarker(level, pos, platform);
        playOpeningFx(level, pos);
        announceOpening(level, pos, targets, holder.getId());
        return true;
    }

    /**
     * Resolves the difficulty tier for a portal group: the highest tier among the
     * participating players, based on their total survived days.
     */
    private static int tierForGroup(ServerLevel level, List<ServerPlayer> targets) {
        InvasionWorldData data = InvasionWorldData.get(level.getServer());
        int tier = 1;
        for (ServerPlayer target : targets) {
            tier = Math.max(tier, Config.tierForDays(data.getTotalDays(target.getUUID())));
        }
        return tier;
    }

    /**
     * Weighted pick among this addon's own Gateway definitions for the given difficulty
     * tier. All of them are {@code gateways:normal}, so an Endless Gateway can never be
     * selected. Falls back to any available definition from this mod's namespace.
     */
    private static DynamicHolder<Gateway> pickGateway(ServerLevel level, int tier) {
        net.minecraft.util.RandomSource random = level.getRandom();
        List<WeightedEntry> pool = new ArrayList<>();
        for (WeightedId candidate : candidatesForTier(tier)) {
            DynamicHolder<Gateway> holder = GatewayRegistry.INSTANCE.holder(candidate.id());
            if (holder.isBound()) {
                pool.add(new WeightedEntry(holder, candidate.weight()));
            }
        }

        if (!pool.isEmpty()) {
            int total = pool.stream().mapToInt(WeightedEntry::weight).sum();
            int roll = random.nextInt(total);
            for (WeightedEntry entry : pool) {
                roll -= entry.weight();
                if (roll < 0) {
                    return entry.holder();
                }
            }
        }

        // Last resort so a portal always opens: prefer this mod's own definitions, then
        // any loaded classic (non-Endless) Gateway. Endless Gateways are filtered out
        // by type and can never be selected.
        List<DynamicHolder<Gateway>> anyNormal = GatewayRegistry.INSTANCE.getValues().stream()
            .filter(NormalGateway.class::isInstance)
            .map(g -> GatewayRegistry.INSTANCE.holder(g))
            .filter(DynamicHolder::isBound)
            .toList();
        DynamicHolder<Gateway> fallback = anyNormal.stream()
            .filter(h -> h.getId().getNamespace().equals(GatewayInvasions.MODID))
            .findFirst()
            .orElseGet(() -> anyNormal.stream().findFirst().orElse(null));
        if (fallback == null) {
            GatewayInvasions.LOGGER.error("No usable Gateway definition is loaded; aborting portal spawn.");
            return GatewayRegistry.INSTANCE.emptyHolder();
        }
        if (!fallback.getId().getNamespace().equals(GatewayInvasions.MODID)) {
            GatewayInvasions.LOGGER.warn("Falling back to a foreign Gateway definition {} because none of this mod's is loaded.", fallback.getId());
        }
        return fallback;
    }

    /** The addon-owned gateway candidates per difficulty tier, with selection weights. */
    private static List<WeightedId> candidatesForTier(int tier) {
        return switch (Math.max(1, Math.min(3, tier))) {
            case 3 -> List.of(
                new WeightedId(DynamicGatewayDatapack.tierId(3), 10),
                new WeightedId(ResourceLocation.fromNamespaceAndPath(GatewayInvasions.MODID, "invasion_elite"), 4));
            case 2 -> List.of(
                new WeightedId(DynamicGatewayDatapack.tierId(2), 10),
                // Static fallback: dynamic_tier2 only loads once the world datapack is picked up (/reload).
                new WeightedId(ResourceLocation.fromNamespaceAndPath(GatewayInvasions.MODID, "invasion_normal"), 6));
            default -> List.of(
                new WeightedId(DynamicGatewayDatapack.tierId(1), 10),
                new WeightedId(ResourceLocation.fromNamespaceAndPath(GatewayInvasions.MODID, "invasion_basic"), 6));
        };
    }

    private static Player nearestTarget(ServerLevel level, BlockPos pos, List<ServerPlayer> targets) {
        return targets.stream()
            .filter(p -> p.serverLevel() == level)
            .min(Comparator.comparingDouble(p -> p.distanceToSqr(pos.getX(), pos.getY(), pos.getZ())))
            .orElse(null);
    }

    private static void registerMarker(ServerLevel level, BlockPos pos, long[] platform) {
        InvasionWorldData data = InvasionWorldData.get(level.getServer());
        data.addActive(new ActivePortal(level.dimension(), pos, level.getServer().overworld().getGameTime(), platform));
    }

    /**
     * Builds the temporary dirt platform under a floating portal (8x8 at y-1). Only
     * replaceable blocks (air, plants, fluids) are overwritten.
     *
     * @return the packed positions of the blocks actually placed
     */
    /**
     * Breaks every block with collision inside the given box so the portal can always open,
     * even when the terrain leaves no room (the portal must never fail to spawn).
     */
    private static void carveSpace(ServerLevel level, net.minecraft.world.phys.AABB box) {
        BlockPos min = BlockPos.containing(box.minX, box.minY, box.minZ);
        BlockPos max = BlockPos.containing(box.maxX, box.maxY, box.maxZ);
        for (BlockPos p : BlockPos.betweenClosed(min, max)) {
            BlockPos immutable = p.immutable();
            if (!level.getBlockState(immutable).isAir() && !level.getBlockState(immutable).canBeReplaced()) {
                level.destroyBlock(immutable, false);
            }
        }
    }

    private static long[] buildPlatform(ServerLevel level, BlockPos pos) {
        List<Long> placed = new ArrayList<>();
        int y = pos.getY() - 1;
        for (int dx = -4; dx <= 3; dx++) {
            for (int dz = -4; dz <= 3; dz++) {
                BlockPos p = new BlockPos(pos.getX() + dx, y, pos.getZ() + dz);
                if (!level.getWorldBorder().isWithinBounds(p.getX(), p.getZ())) {
                    continue;
                }
                if (level.getBlockState(p).canBeReplaced()) {
                    level.setBlock(p, net.minecraft.world.level.block.Blocks.DIRT.defaultBlockState(), 3);
                    placed.add(p.asLong());
                }
            }
        }
        if (!placed.isEmpty()) {
            GatewayInvasions.LOGGER.info("Built a temporary {} block dirt platform under a floating portal at {}.", placed.size(), pos);
        }
        return placed.stream().mapToLong(Long::longValue).toArray();
    }

    /**
     * Removes tracked markers for a portal that just ended near the given position and
     * evaporates any temporary platform blocks (only if they are still dirt).
     */
    public static void clearMarker(ServerLevel level, BlockPos pos) {
        InvasionWorldData data = InvasionWorldData.get(level.getServer());
        List<ActivePortal> removed = data.removeActiveNear(level.dimension(), pos, 48 * 48);
        for (ActivePortal portal : removed) {
            for (long packed : portal.platform()) {
                BlockPos p = BlockPos.of(packed);
                if (level.getBlockState(p).is(net.minecraft.world.level.block.Blocks.DIRT)) {
                    level.removeBlock(p, false);
                }
            }
            if (portal.platform().length > 0) {
                GatewayInvasions.LOGGER.info("Evaporated a temporary platform at {}.", portal.pos());
            }
        }
        WaveMobEnhancer.clearTags(level, pos);
    }

    private static void playOpeningFx(ServerLevel level, BlockPos pos) {
        if (Config.ENABLE_SOUND.get()) {
            level.playSound(null, pos, SoundEvents.WITHER_SPAWN, SoundSource.HOSTILE, 0.8F, 1.6F);
        }
        if (Config.ENABLE_PARTICLES.get()) {
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.PORTAL,
                pos.getX() + 0.5, pos.getY() + 1.5, pos.getZ() + 0.5, 150, 1.5, 2.0, 1.5, 0.6);
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.FLAME,
                pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 40, 1.0, 1.0, 1.0, 0.02);
        }
    }

    /**
     * Tells the portal's targets and everyone nearby that a stabilizer sealed the rift,
     * so a cancelled generation is visible instead of silent.
     */
    private static void announceBlocked(ServerLevel level, BlockPos pos, int tier, List<ServerPlayer> targets) {
        Component msg = Component.translatable("msg.gatewayinvasions.rift_blocked", tier)
            .withStyle(ChatFormatting.DARK_RED);

        for (ServerPlayer player : level.players()) {
            if (player.distanceToSqr(pos.getX(), pos.getY(), pos.getZ()) < 64 * 64 || targets.contains(player)) {
                player.sendSystemMessage(msg);
            }
        }
    }

    private static void announceOpening(ServerLevel level, BlockPos pos, List<ServerPlayer> targets, ResourceLocation gatewayId) {
        if (!Config.ENABLE_CHAT.get()) {
            return;
        }
        Component msg = Component.translatable("msg.gatewayinvasions.opened",
            pos.getX(), pos.getY(), pos.getZ(), level.dimension().location().toString(), gatewayId.toString())
            .withStyle(ChatFormatting.RED);

        for (ServerPlayer player : level.players()) {
            if (player.distanceToSqr(pos.getX(), pos.getY(), pos.getZ()) < 128 * 128 || targets.contains(player)) {
                player.sendSystemMessage(msg);
            }
        }
    }

    private record WeightedEntry(DynamicHolder<Gateway> holder, int weight) {}

    private record WeightedId(ResourceLocation id, int weight) {}
}
