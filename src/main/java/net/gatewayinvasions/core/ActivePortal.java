package net.gatewayinvasions.core;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/**
 * A currently open invasion portal, tracked so the client-facing marker system can
 * render particle columns and send relocation hints while players are away.
 *
 * @param dim            dimension the portal is open in
 * @param pos            exact block position of the portal
 * @param lastReminderAt overworld game time of the last chat reminder
 * @param platform       packed positions of the temporary dirt platform blocks, empty if none
 */
public record ActivePortal(ResourceKey<Level> dim, BlockPos pos, long lastReminderAt, long[] platform) {

    public static ActivePortal of(ResourceKey<Level> dim, BlockPos pos, long lastReminderAt) {
        return new ActivePortal(dim, pos, lastReminderAt, new long[0]);
    }
}
