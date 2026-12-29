package dev.g1ee.hearthandheritage.heritage;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.DynamicCommandExceptionType;
import dev.g1ee.hearthandheritage.HearthAndHeritage;
import dev.g1ee.hearthandheritage.config.HearthConfig;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

import java.util.Collection;
import java.util.List;

/**
 * The admin commands.
 *
 * <ul>
 *   <li>{@code /hearth_and_heritage reload}: re-reads the config.</li>
 *   <li>{@code /hearth_and_heritage heritage <heritage> [players]}: switches players (yourself by default) to a heritage.</li>
 * </ul>
 */
final class HeritageCommands {
	private static final DynamicCommandExceptionType CANNOT_HOLD = new DynamicCommandExceptionType(
			heritage -> Component.translatable("commands.hearth_and_heritage.heritage.cannot_hold", heritage));

	private HeritageCommands() {
	}

	static void init() {
		CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> dispatcher.register(
				Commands.literal(HearthAndHeritage.MOD_ID)
						.requires(Commands.hasPermission(Commands.LEVEL_ADMINS))
						.then(Commands.literal("reload").executes(context -> {
							HearthConfig.load();
							context.getSource().sendSuccess(() -> Component.translatable("commands.hearth_and_heritage.reload"), true);
							return 1;
						}))
						.then(heritage())));
	}

	private static LiteralArgumentBuilder<CommandSourceStack> heritage() {
		LiteralArgumentBuilder<CommandSourceStack> command = Commands.literal("heritage");
		for (Heritage heritage : Heritages.all()) {
			command.then(Commands.literal(commandName(heritage.id()))
					.executes(context -> switchTo(context.getSource(), heritage, List.of(context.getSource().getPlayerOrException())))
					.then(Commands.argument("players", EntityArgument.players())
							.executes(context -> switchTo(context.getSource(), heritage, EntityArgument.getPlayers(context, "players")))));
		}
		return command;
	}

	/** Just "ember" for this mod's own heritages, the whole id for another mod's. */
	private static String commandName(Identifier id) {
		return id.getNamespace().equals(HearthAndHeritage.MOD_ID) ? id.getPath() : id.toString();
	}

	/** Switches the players who can hold the heritage; fails when none of them can. */
	private static int switchTo(CommandSourceStack source, Heritage heritage, Collection<ServerPlayer> players) throws CommandSyntaxException {
		List<ServerPlayer> able = players.stream().filter(player -> HeritageServer.canHold(player, heritage)).toList();
		if (able.isEmpty()) {
			throw CANNOT_HOLD.create(heritage.displayName());
		}
		able.forEach(player -> HeritageServer.switchTo(player, heritage));
		source.sendSuccess(() -> able.size() == 1
				? Component.translatable("commands.hearth_and_heritage.heritage.single", able.getFirst().getDisplayName(), heritage.displayName())
				: Component.translatable("commands.hearth_and_heritage.heritage.multiple", able.size(), heritage.displayName()), true);
		return able.size();
	}
}
