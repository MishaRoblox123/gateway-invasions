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
 *   <li>{@code spawn} - opens a portal 20-40 blocks from the executor right away.</li>
 * </ul>
 */
public class InvasionCommand {

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("gatewayinvasions")
            .requires(src -> src.hasPermission(2))
            .then(Commands.literal("status").executes(ctx -> status(ctx.getSource())))
            .then(Commands.literal("spawn").executes(ctx -> spawn(ctx.getSource()))));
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

    private static int spawn(CommandSourceStack source) {
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            source.sendFailure(Component.translatable("cmd.gatewayinvasions.players_only"));
            return 0;
        }
        boolean ok = InvasionScheduler.forceSpawn(player.serverLevel(), player);
        if (ok) {
            source.sendSuccess(() -> Component.translatable("cmd.gatewayinvasions.spawned"), true);
        }
        else {
            source.sendFailure(Component.translatable("cmd.gatewayinvasions.spawn_failed"));
        }
        return ok ? Command.SINGLE_SUCCESS : 0;
    }
}
