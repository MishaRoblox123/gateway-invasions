package net.gatewayinvasions.core;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import dev.shadowsoffire.gateways.entity.GatewayEntity;
import dev.shadowsoffire.gateways.gate.Gateway;
import dev.shadowsoffire.gateways.gate.GatewayRegistry;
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
        DynamicHolder<Gateway> holder = pickGateway(level);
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

        int lifts = 0;
        while (!level.noCollision(entity) && lifts++ < 4) {
            entity.setPos(entity.getX(), entity.getY() + 1, entity.getZ());
        }
        if (!level.noCollision(entity)) {
            GatewayInvasions.LOGGER.warn("No vertical space for a Gateway at {} in {}.", pos, level.dimension().location());
            return false;
        }

        level.addFreshEntity(entity);
        entity.onGateCreated();

        registerMarker(level, pos);
        playOpeningFx(level, pos);
        announceOpening(level, pos, targets, holder.getId());
        return true;
    }

    /**
     * Weighted pick from the configured pool ({@code "id;weight"} entries). Entries whose
     * id is not currently bound (missing datapack, not yet reloaded) are skipped. Falls
     * back to any available definition, preferring this mod's namespace.
     */
    private static DynamicHolder<Gateway> pickGateway(ServerLevel level) {
        net.minecraft.util.RandomSource random = level.getRandom();
        List<WeightedEntry> pool = new ArrayList<>();
        for (String raw : Config.GATEWAY_POOL.get()) {
            int sep = raw.lastIndexOf(';');
            if (sep <= 0) {
                continue;
            }
            try {
                ResourceLocation id = ResourceLocation.parse(raw.substring(0, sep).trim());
                int weight = Integer.parseInt(raw.substring(sep + 1).trim());
                DynamicHolder<Gateway> holder = GatewayRegistry.INSTANCE.holder(id);
                if (holder.isBound() && weight > 0) {
                    pool.add(new WeightedEntry(holder, weight));
                }
            }
            catch (Exception ex) {
                GatewayInvasions.LOGGER.warn("Ignoring malformed gateway pool entry '{}'.", raw);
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

        // Fallback: prefer a gateway from this mod's namespace, then anything.
        return GatewayRegistry.INSTANCE.getKeys().stream()
            .filter(id -> id.getNamespace().equals(GatewayInvasions.MODID))
            .findFirst()
            .or(() -> GatewayRegistry.INSTANCE.getKeys().stream().findFirst())
            .map(id -> GatewayRegistry.INSTANCE.holder(id))
            .orElseGet(() -> GatewayRegistry.INSTANCE.emptyHolder());
    }

    private static Player nearestTarget(ServerLevel level, BlockPos pos, List<ServerPlayer> targets) {
        return targets.stream()
            .filter(p -> p.serverLevel() == level)
            .min(Comparator.comparingDouble(p -> p.distanceToSqr(pos.getX(), pos.getY(), pos.getZ())))
            .orElse(null);
    }

    private static void registerMarker(ServerLevel level, BlockPos pos) {
        InvasionWorldData data = InvasionWorldData.get(level.getServer());
        data.addActive(new ActivePortal(level.dimension(), pos, level.getServer().overworld().getGameTime()));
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

    /** Removes any tracked marker for a portal that just ended near the given position. */
    public static void clearMarker(ServerLevel level, BlockPos pos) {
        InvasionWorldData data = InvasionWorldData.get(level.getServer());
        data.removeActiveNear(level.dimension(), pos, 48 * 48);
    }

    private record WeightedEntry(DynamicHolder<Gateway> holder, int weight) {}
}
