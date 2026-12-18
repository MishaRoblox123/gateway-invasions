package net.gatewayinvasions.command;

import com.mojang.brigadier.Command;

import net.gatewayinvasions.config.Config;
import net.gatewayinvasions.core.GatewaySpawner;
import net.gatewayinvasions.core.InvasionScheduler;
import net.gatewayinvasions.core.InvasionWorldData;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/**
 * Debug/admin commands under {@code /gatewayinvasions}:
 * <ul>
 *   <li>{@code status} - shows each online player's day counter and scheduled portals,</li>
 *   <li>{@code spawn} - opens portals for every online player right away (nearby players
 *       merge into one portal), with an optional difficulty: {@code basic} (tier 1),
 *       {@code normal} (tier 2) or {@code hard} (tier 3); without an argument the tier is
 *       rolled from play time.</li>
 * </ul>
 */
public class InvasionCommand {

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("gatewayinvasions")
            .requires(src -> src.hasPermission(2))
            .then(Commands.literal("status").executes(ctx -> status(ctx.getSource())))
            .then(Commands.literal("spawn")
                .executes(ctx -> spawn(ctx.getSource(), 0))
                .then(Commands.literal("basic").executes(ctx -> spawn(ctx.getSource(), 1)))
                .then(Commands.literal("normal").executes(ctx -> spawn(ctx.getSource(), 2)))
                .then(Commands.literal("hard").executes(ctx -> spawn(ctx.getSource(), 3)))));
    }

    private static int status(CommandSourceStack source) {
        InvasionWorldData data = InvasionWorldData.get(source.getServer());
        Component header = Component.translatable("cmd.gatewayinvasions.status.header").withStyle(ChatFormatting.GOLD);
        source.sendSuccess(() -> header, false);
        for (ServerPlayer player : source.getServer().getPlayerList().getPlayers()) {
            source.sendSuccess(() -> Component.translatable("cmd.gatewayinvasions.status.player",
                player.getName().getString(), data.getDays(player.getUUID()), Config.DAYS_BETWEEN_PORTALS.get()), false);
        }
        for (var pending : data.getPending()) {
            long inMinutes = Math.max(0, (pending.openAtTick() - source.getServer().overworld().getGameTime()) / (20L * 60L));
            source.sendSuccess(() -> Component.translatable("cmd.gatewayinvasions.status.pending",
                pending.pos().toShortString(), pending.dim().location().toString(), inMinutes), false);
        }
        return Command.SINGLE_SUCCESS;
    }

    /**
     * Opens portals for every online player (nearby players merge into one portal),
     * or a single tier when specified.
     *
     * @param forcedTier 0 = automatic tier from play time; 1-3 = basic/normal/hard.
     */
    private static int spawn(CommandSourceStack source, int forcedTier) {
        int opened = InvasionScheduler.forceSpawnForAll(source.getServer(), forcedTier);
        if (opened > 0) {
            source.sendSuccess(() -> Component.translatable("cmd.gatewayinvasions.spawned_all", opened), true);
        }
        else {
            source.sendFailure(Component.translatable("cmd.gatewayinvasions.spawn_failed"));
        }
        return opened > 0 ? Command.SINGLE_SUCCESS : 0;
    }
}
