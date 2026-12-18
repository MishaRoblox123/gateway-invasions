package net.gatewayinvasions.core;

import java.util.List;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/**
 * A portal that has been scheduled but has not opened yet.
 *
 * @param dim          dimension the portal will open in
 * @param pos          exact block position of the portal
 * @param openAtTick   overworld game time at which the portal opens
 * @param playerIds    players the portal was scheduled for (the merged group)
 * @param sentReminder whether the last-minute reminder was already sent
 */
public record PendingPortal(ResourceKey<Level> dim, BlockPos pos, long openAtTick, List<UUID> playerIds, boolean sentReminder) {

    public PendingPortal withReminderSent() {
        return new PendingPortal(this.dim, this.pos, this.openAtTick, this.playerIds, true);
    }
}
