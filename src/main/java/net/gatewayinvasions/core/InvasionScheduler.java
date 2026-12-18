package net.gatewayinvasions.core;

import java.util.ArrayList;
import java.util.List;

import net.gatewayinvasions.GatewayInvasions;
import net.gatewayinvasions.config.Config;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * The heart of the addon: runs on server ticks and
 * <ol>
 *   <li>counts full in-game days each online player has experienced,</li>
 *   <li>groups nearby players ({@link PlayerClusterer}) so close players share a portal,</li>
 *   <li>finds a safe portal position ({@link PortalPlacer}),</li>
 *   <li>schedules the opening with a chat warning, then opens the Gateway via
 *       {@link GatewaySpawner} at the scheduled time.</li>
 * </ol>
 *
 * <p>All counters and scheduled portals are persisted in {@link InvasionWorldData},
 * so the cycle survives server restarts.
 */
public class InvasionScheduler {

    /** Ticks between warning messages sent while the portal is scheduled. */
    private static final long REMINDER_TICKS = 20L * 60L;

    @SubscribeEvent
    public void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server.getTickCount() % 20 != 0) {
            return;
        }

        InvasionWorldData data = InvasionWorldData.get(server);
        long day = server.overworld().getDayTime() / 24000L;

        if (data.getLastProcessedDay() < 0) {
            data.setLastProcessedDay(day);
            return;
        }

        if (day > data.getLastProcessedDay()) {
            data.setLastProcessedDay(day);
            this.checkDailyPortals(server, data);
        }

        this.processPending(server, data);
    }

    /** Runs once per in-game day rollover: bumps counters and schedules portals. */
    private void checkDailyPortals(MinecraftServer server, InvasionWorldData data) {
        int requiredDays = Config.DAYS_BETWEEN_PORTALS.get();
        long endDay = Config.END_DAY.get();
        long endWarningDay = endDay - Config.END_WARNING_DAYS.get();
        List<ServerPlayer> online = new ArrayList<>(server.getPlayerList().getPlayers());

        for (ServerPlayer player : online) {
            data.bumpDays(player.getUUID());
            long totalDays = data.bumpTotalDays(player.getUUID());

            if (Config.ENABLE_CHAT.get()) {
                if (totalDays == endWarningDay) {
                    player.sendSystemMessage(Component.translatable("msg.gatewayinvasions.end_warning",
                        endDay - totalDays).withStyle(ChatFormatting.YELLOW));
                }
                else if (totalDays == endDay) {
                    player.sendSystemMessage(Component.translatable("msg.gatewayinvasions.ended").withStyle(ChatFormatting.DARK_GRAY));
                }
            }

            // Invasions are over for this player once the end day is reached.
            if (totalDays >= endDay) {
                continue;
            }

            int days = data.getDays(player.getUUID());
            if (days < requiredDays) {
                continue;
            }

            if (this.tryScheduleForPlayer(server, data, player, online, requiredDays)) {
                GatewayInvasions.LOGGER.debug("Scheduled a tier {} invasion portal for player {} after {} days.",
                    Config.tierForDays(totalDays), player.getName().getString(), days);
            }
            else {
                // Placement failed; retry on the next in-game day by restoring the counter.
                data.resetDays(player.getUUID());
                for (int i = 1; i < requiredDays; i++) {
                    data.bumpDays(player.getUUID());
                }
            }
        }
    }

    /**
     * Groups the player with everyone within {@code mergePortalRadius}, finds a safe spot near
     * the group centroid and schedules the portal. Resets the day counters of the whole group.
     *
     * @return true if a portal was scheduled
     */
    private boolean tryScheduleForPlayer(MinecraftServer server, InvasionWorldData data, ServerPlayer trigger,
                                         List<ServerPlayer> online, int requiredDays) {
        ServerLevel level = trigger.serverLevel();
        net.minecraft.util.RandomSource random = level.getRandom();

        List<List<ServerPlayer>> clusters = PlayerClusterer.cluster(online, Config.MERGE_PORTAL_RADIUS.get());
        List<ServerPlayer> group = clusters.stream()
            .filter(c -> c.contains(trigger))
            .findFirst()
            .orElse(List.of(trigger));

        // Centroid of the group in the trigger player's dimension (only same-dimension members count).
        double cx = 0;
        double cz = 0;
        List<ServerPlayer> members = new ArrayList<>();
        for (ServerPlayer p : group) {
            if (p.serverLevel() == level) {
                members.add(p);
                cx += p.getX();
                cz += p.getZ();
            }
        }
        if (members.isEmpty()) {
            members.add(trigger);
            cx = trigger.getX();
            cz = trigger.getZ();
        }
        else {
            cx /= members.size();
            cz /= members.size();
        }

        int min = Config.PORTAL_DISTANCE_MIN.get();
        int max = Config.PORTAL_DISTANCE_MAX.get();
        PortalPlacer.SpawnTarget target = PortalPlacer.findSpawnPos(level, new Vec3(cx, 0, cz), min, max, random);
        if (target == null) {
            return false;
        }
        BlockPos pos = target.pos();

        // The portal will open after the warning delay.
        long openAt = server.overworld().getGameTime() + Config.WARNING_MINUTES.get() * 20L * 60L;
        List<java.util.UUID> ids = members.stream().map(ServerPlayer::getUUID).toList();
        data.addPending(new PendingPortal(level.dimension(), pos, openAt, ids, false, target.needsPlatform()));

        // Group shares one portal: reset everyone's counters now.
        for (ServerPlayer member : members) {
            data.resetDays(member.getUUID());
        }
        data.save();

        if (Config.ENABLE_CHAT.get()) {
            Component msg = Component.translatable("msg.gatewayinvasions.warning",
                Config.WARNING_MINUTES.get(), pos.getX(), pos.getY(), pos.getZ(), level.dimension().location().toString())
                .withStyle(ChatFormatting.GOLD);
            members.forEach(p -> p.sendSystemMessage(msg));
        }
        return true;
    }

    /** Sends the last-minute reminder and opens portals whose time has come. */
    private void processPending(MinecraftServer server, InvasionWorldData data) {
        if (data.getPending().isEmpty()) {
            return;
        }

        long now = server.overworld().getGameTime();
        for (PendingPortal portal : new ArrayList<>(data.getPending())) {
            if (!portal.sentReminder() && now >= portal.openAtTick() - REMINDER_TICKS) {
                data.removePending(portal);
                data.addPending(portal.withReminderSent());
                if (Config.ENABLE_CHAT.get()) {
                    ServerLevel level = server.getLevel(portal.dim());
                    if (level != null) {
                        Component msg = Component.translatable("msg.gatewayinvasions.reminder",
                            portal.pos().getX(), portal.pos().getY(), portal.pos().getZ(), level.dimension().location().toString())
                            .withStyle(ChatFormatting.YELLOW);
                        portal.playerIds().forEach(id -> {
                            ServerPlayer p = server.getPlayerList().getPlayer(id);
                            if (p != null) {
                                p.sendSystemMessage(msg);
                            }
                        });
                    }
                }
                continue;
            }

            if (now >= portal.openAtTick()) {
                data.removePending(portal);
                ServerLevel level = server.getLevel(portal.dim());
                if (level == null) {
                    continue;
                }
                List<ServerPlayer> targets = portal.playerIds().stream()
                    .map(id -> server.getPlayerList().getPlayer(id))
                    .filter(p -> p != null && p.serverLevel() == level)
                    .toList();
                if (!GatewaySpawner.spawnGateway(level, portal.pos(), targets, portal.needsPlatform(), 0)) {
                    GatewayInvasions.LOGGER.warn("Failed to open a scheduled portal at {} in {}.", portal.pos(), portal.dim().location());
                }
            }
        }
    }

    /**
     * Opens portals immediately for every online player, used by the test command.
     * Players within {@code mergePortalRadius} of each other share one portal placed
     * near the group centroid, exactly like the scheduled daily invasions.
     *
     * @param forcedTier 0 = automatic tier from play time; 1-3 = basic/normal/hard
     * @return the number of portals opened
     */
    public static int forceSpawnForAll(MinecraftServer server, int forcedTier) {
        List<ServerPlayer> online = new ArrayList<>(server.getPlayerList().getPlayers());
        List<List<ServerPlayer>> clusters = PlayerClusterer.cluster(online, Config.MERGE_PORTAL_RADIUS.get());

        int spawned = 0;
        for (List<ServerPlayer> cluster : clusters) {
            ServerLevel level = cluster.get(0).serverLevel();

            double cx = 0;
            double cz = 0;
            List<ServerPlayer> members = new ArrayList<>();
            for (ServerPlayer p : cluster) {
                if (p.serverLevel() == level) {
                    members.add(p);
                    cx += p.getX();
                    cz += p.getZ();
                }
            }
            if (members.isEmpty()) {
                continue;
            }
            cx /= members.size();
            cz /= members.size();

            PortalPlacer.SpawnTarget target = PortalPlacer.findSpawnPos(level, new Vec3(cx, 0, cz),
                Config.PORTAL_DISTANCE_MIN.get(), Config.PORTAL_DISTANCE_MAX.get(), level.getRandom());
            if (target == null) {
                continue;
            }
            level.playSound(null, target.pos(), SoundEvents.END_PORTAL_FRAME_FILL, SoundSource.HOSTILE, 1.0F, 0.6F);
            if (GatewaySpawner.spawnGateway(level, target.pos(), members, target.needsPlatform(), forcedTier)) {
                spawned++;
            }
        }
        return spawned;
    }
}
