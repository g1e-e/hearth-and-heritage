package dev.g1ee.hearthandheritage.heritage;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.DynamicCommandExceptionType;
import dev.g1ee.hearthandheritage.HearthAndHeritage;
import dev.g1ee.hearthandheritage.config.HearthConfig;
import dev.g1ee.hearthandheritage.kindling.Kindling;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

import java.util.Collection;
import java.util.List;
import java.util.function.Predicate;

/**
 * The commands, for admins. Kindling's owner can switch their own heritage without being one, and nobody else can
 * switch it: no admin, console or command block.
 *
 * <ul>
 *   <li>{@code /hearth_and_heritage reload}: re-reads the config.</li>
 *   <li>{@code /hearth_and_heritage heritage <heritage> [players]}: switches players (yourself by default) to a heritage.</li>
 * </ul>
 */
final class HeritageCommands {
	private static final DynamicCommandExceptionType PROTECTED = new DynamicCommandExceptionType(
			player -> Component.translatable("commands.hearth_and_heritage.heritage.protected", player));
	private static final Predicate<CommandSourceStack> ADMIN = Commands.hasPermission(Commands.LEVEL_ADMINS);

	private HeritageCommands() {
	}

	static void init() {
		CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> dispatcher.register(
				Commands.literal(HearthAndHeritage.MOD_ID)
						.requires(ADMIN.or(HeritageCommands::isFromOwner))
						.then(Commands.literal("reload").requires(ADMIN).executes(context -> {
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
							.requires(ADMIN)
							.executes(context -> switchTo(context.getSource(), heritage, EntityArgument.getPlayers(context, "players")))));
		}
		return command;
	}

	/** Just "ember" for this mod's own heritages, the whole id for another mod's. */
	private static String commandName(Identifier id) {
		return id.getNamespace().equals(HearthAndHeritage.MOD_ID) ? id.getPath() : id.toString();
	}

	private static boolean isFromOwner(CommandSourceStack source) {
		return source.getEntity() instanceof ServerPlayer player && Kindling.isOwner(player.getUUID()) && isFrom(source, player);
	}

	/**
	 * Whether the player sent the command themselves. The source's entity does not tell: {@code /execute as} changes it. It
	 * keeps whoever gets the command's output, and {@code withSource} returns the same object when that is already the player.
	 */
	private static boolean isFrom(CommandSourceStack source, ServerPlayer player) {
		return source.withSource(player.commandSource()) == source;
	}

	private static boolean maySwitch(CommandSourceStack source, ServerPlayer player) {
		return !Kindling.isOwner(player.getUUID()) || isFrom(source, player);
	}

	/** Switches the players the source may switch; fails when there are none. */
	private static int switchTo(CommandSourceStack source, Heritage heritage, Collection<ServerPlayer> players) throws CommandSyntaxException {
		List<ServerPlayer> able = players.stream().filter(player -> maySwitch(source, player)).toList();
		if (able.isEmpty()) {
			throw PROTECTED.create(players.iterator().next().getDisplayName());
		}
		able.forEach(player -> HeritageServer.switchTo(player, heritage));
		source.sendSuccess(() -> able.size() == 1
				? Component.translatable("commands.hearth_and_heritage.heritage.single", able.getFirst().getDisplayName(), heritage.displayName())
				: Component.translatable("commands.hearth_and_heritage.heritage.multiple", able.size(), heritage.displayName()), true);
		return able.size();
	}
}
