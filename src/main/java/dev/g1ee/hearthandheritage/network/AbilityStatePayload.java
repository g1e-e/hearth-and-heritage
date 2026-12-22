package dev.g1ee.hearthandheritage.network;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import dev.g1ee.hearthandheritage.ability.AwakeningAbility;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.List;
import java.util.Optional;

/**
 * Server to client: the receiving player's ability state, for the HUD. Cooldowns are sent as ticks
 * remaining and counted down on the client; the server sends a new state whenever something changes.
 *
 * @param ability        the active heritage's ability, if any
 * @param cooldown       ticks until the ability button works again
 * @param stacks         current stacks (stacking abilities)
 * @param awakened       whether the awakening is on
 * @param selected       selected awakening slot
 * @param skillCooldowns ticks until each awakening skill can fire again, one per slot
 */
public record AbilityStatePayload(Optional<Identifier> ability, int cooldown, int stacks, boolean awakened, int selected,
		List<Integer> skillCooldowns) implements CustomPacketPayload {
	public static final Type<AbilityStatePayload> TYPE = new Type<>(HearthAndHeritage.id("ability_state"));
	public static final StreamCodec<RegistryFriendlyByteBuf, AbilityStatePayload> CODEC = StreamCodec.composite(
			Identifier.STREAM_CODEC.apply(ByteBufCodecs::optional), AbilityStatePayload::ability,
			ByteBufCodecs.VAR_INT, AbilityStatePayload::cooldown,
			ByteBufCodecs.VAR_INT, AbilityStatePayload::stacks,
			ByteBufCodecs.BOOL, AbilityStatePayload::awakened,
			ByteBufCodecs.VAR_INT, AbilityStatePayload::selected,
			ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list(AwakeningAbility.MAX_SKILLS)), AbilityStatePayload::skillCooldowns,
			AbilityStatePayload::new
	);

	public AbilityStatePayload {
		skillCooldowns = List.copyOf(skillCooldowns);
	}

	@Override
	public Type<AbilityStatePayload> type() {
		return TYPE;
	}
}
