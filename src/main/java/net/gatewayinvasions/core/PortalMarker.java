package net.gatewayinvasions.core;

import java.util.List;

import net.gatewayinvasions.config.Config;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Keeps active invasion portals findable:
 * <ul>
 *   <li>a vertical particle column is spawned above every tracked portal on a fixed
 *       interval, visible from a distance,</li>
 *   <li>while no player is close, periodic chat reminders repeat the exact coordinates,
 *       so a player who walked away can navigate back.</li>
 * </ul>
 */
public class PortalMarker {

    private static final long REMINDER_COOLDOWN_TICKS = 20L * 60L * 5L;

    @SubscribeEvent
    public void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        long tick = server.getTickCount();
        if (tick % 20 != 7) {
            return;
        }

        int intervalTicks = Config.MARKER_INTERVAL_SECONDS.get() * 20;
        InvasionWorldData data = InvasionWorldData.get(server);
        long now = server.overworld().getGameTime();

        for (ActivePortal portal : List.copyOf(data.getActive())) {
            ServerLevel level = server.getLevel(portal.dim());
            if (level == null) {
                data.removeActiveNear(portal.dim(), portal.pos(), 0);
                continue;
            }

            boolean markerTick = intervalTicks <= 20 || (now % intervalTicks) < 20;
            if (markerTick && Config.ENABLE_PARTICLES.get()) {
                this.spawnColumn(level, portal.pos());
            }

            boolean hasNearbyPlayer = !level.players().isEmpty()
                && level.players().stream().anyMatch(p -> p.distanceToSqr(portal.pos().getX(), portal.pos().getY(), portal.pos().getZ()) < 64 * 64);

            if (!hasNearbyPlayer && Config.ENABLE_CHAT.get() && now - portal.lastReminderAt() >= REMINDER_COOLDOWN_TICKS) {
                data.removeActiveNear(portal.dim(), portal.pos(), 0);
                data.addActive(new ActivePortal(portal.dim(), portal.pos(), now, portal.platform()));
                Component msg = Component.translatable("msg.gatewayinvasions.marker",
                    portal.pos().getX(), portal.pos().getY(), portal.pos().getZ(), level.dimension().location().toString())
                    .withStyle(ChatFormatting.AQUA);
                for (ServerPlayer player : level.players()) {
                    player.sendSystemMessage(msg);
                }
            }
        }
    }

    /** A slim column of end-rod particles above the portal, readable from far away. */
    private void spawnColumn(ServerLevel level, BlockPos pos) {
        double x = pos.getX() + 0.5;
        double z = pos.getZ() + 0.5;
        for (int i = 0; i < 8; i++) {
            double y = pos.getY() + 1.5 + i * 1.5;
            level.sendParticles(ParticleTypes.END_ROD, x, y, z, 2, 0.1, 0.1, 0.1, 0.0);
        }
    }
}
