package net.gatewayinvasions.event;

import java.util.List;

import dev.shadowsoffire.gateways.event.GateEvent;
import net.gatewayinvasions.config.Config;
import net.gatewayinvasions.core.GatewaySpawner;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;

/**
 * Reacts to Gateways to Eternity's public {@link GateEvent} lifecycle events to provide
 * the addon's UX layer: chat announcements and (optional) sound/particle stings on
 * opening, completion and failure. Also unregisters portal markers when a portal ends.
 */
public class GateEventHandler {

    private static final double ANNOUNCE_RANGE_SQ = 128 * 128;

    @SubscribeEvent
    public void onOpened(GateEvent.Opened event) {
        if (event.getEntity().level().isClientSide) {
            return;
        }
        ServerLevel level = (ServerLevel) event.getEntity().level();
        BlockPos pos = event.getEntity().blockPosition();

        if (Config.ENABLE_SOUND.get()) {
            level.playSound(null, pos.getX(), pos.getY(), pos.getZ(), SoundEvents.PORTAL_TRIGGER, SoundSource.HOSTILE, 0.7F, 0.7F);
        }
        announce(level, pos, "msg.gatewayinvasions.wave_event_started", ChatFormatting.RED);
    }

    @SubscribeEvent
    public void onCompleted(GateEvent.Completed event) {
        if (event.getEntity().level().isClientSide) {
            return;
        }
        ServerLevel level = (ServerLevel) event.getEntity().level();
        BlockPos pos = event.getEntity().blockPosition();

        GatewaySpawner.clearMarker(level, pos);
        announce(level, pos, "msg.gatewayinvasions.completed", ChatFormatting.GREEN);
    }

    @SubscribeEvent
    public void onFailed(GateEvent.Failed event) {
        if (event.getEntity().level().isClientSide) {
            return;
        }
        ServerLevel level = (ServerLevel) event.getEntity().level();
        BlockPos pos = event.getEntity().blockPosition();

        GatewaySpawner.clearMarker(level, pos);
        announce(level, pos, "msg.gatewayinvasions.failed", ChatFormatting.DARK_RED);
    }

    private void announce(ServerLevel level, BlockPos pos, String key, ChatFormatting color) {
        if (!Config.ENABLE_CHAT.get()) {
            return;
        }
        Component msg = Component.translatable(key, pos.getX(), pos.getY(), pos.getZ()).withStyle(color);
        List<net.minecraft.server.level.ServerPlayer> nearby = level.getEntitiesOfClass(
            net.minecraft.server.level.ServerPlayer.class, new AABB(pos).inflate(128), p -> p.distanceToSqr(pos.getX(), pos.getY(), pos.getZ()) <= ANNOUNCE_RANGE_SQ);
        nearby.forEach(p -> p.sendSystemMessage(msg));
    }
}
