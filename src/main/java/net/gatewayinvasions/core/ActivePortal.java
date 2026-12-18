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
 */
public record ActivePortal(ResourceKey<Level> dim, BlockPos pos, long lastReminderAt) {
}
