package net.gatewayinvasions.client;

import dev.shadowsoffire.gateways.entity.GatewayEntity;
import net.gatewayinvasions.GatewayInvasions;
import net.gatewayinvasions.config.Config;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * Client-side proximity alert: plays a soft bell while an active Gateway is within
 * the configured range, even if it is behind the player or out of sight.
 */
@EventBusSubscriber(modid = GatewayInvasions.MODID, value = Dist.CLIENT)
public final class PortalProximityAlert {

    private static final int CHECK_INTERVAL_TICKS = 40;

    private PortalProximityAlert() {}

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || mc.isPaused()) {
            return;
        }
        if (player.tickCount % CHECK_INTERVAL_TICKS != 0) {
            return;
        }
        if (!Config.PROXIMITY_ALERT.get()) {
            return;
        }

        double range = Config.PROXIMITY_ALERT_RANGE.get();
        AABB box = player.getBoundingBox().inflate(range);
        boolean gatewayNear = !mc.level.getEntitiesOfClass(GatewayEntity.class, box, e -> e.isAlive()).isEmpty();
        if (gatewayNear) {
            player.playNotifySound(SoundEvents.PLAYER_LEVELUP, SoundSource.NEUTRAL, 0.3F, 0.55F);
        }
    }
}
