package dev.g1ee.hearthandheritage.heritage;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import dev.g1ee.hearthandheritage.config.HearthConfig;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/** {@code /hearth_and_heritage reload}: re-reads the config and re-applies it to everyone online. */
final class HeritageCommands {
	private HeritageCommands() {
	}

	static void init() {
		CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> dispatcher.register(
				Commands.literal(HearthAndHeritage.MOD_ID)
						.requires(Commands.hasPermission(Commands.LEVEL_ADMINS))
						.then(Commands.literal("reload").executes(context -> {
							HearthConfig.load();
							for (ServerPlayer player : context.getSource().getServer().getPlayerList().getPlayers()) {
								HeritageServer.refresh(player, false);
							}
							context.getSource().sendSuccess(() -> Component.translatable("commands.hearth_and_heritage.reload"), true);
							return 1;
						}))));
	}
}
