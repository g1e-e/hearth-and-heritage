package dev.g1ee.hearthandheritage.network;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.Optional;

/**
 * Server to client: the receiving player's own heritage. Only ever sent to the player it describes.
 * The Artifice fields are only filled in for the Artifice owner; everyone else gets an empty list.
 *
 * @param heritage         the player's heritage id (Operator for operators), empty when they have none
 * @param tier             tier number (5..1, 0 = ascended), empty when unknown/none
 * @param chosen           for operators: the heritage picked in the heritage menu, empty when none
 * @param artificeActive   whether Artifice is toggled on
 * @param artificeSelected selected Artifice slot (0..COUNT-1)
 * @param artificeItems    copies of the Artifice stacks (empty list for non-owners)
 */
public record HeritageSyncPayload(
		Optional<Identifier> heritage,
		Optional<Integer> tier,
		Optional<Identifier> chosen,
		boolean artificeActive,
		int artificeSelected,
		List<ItemStack> artificeItems
) implements CustomPacketPayload {
	public static final Type<HeritageSyncPayload> TYPE = new Type<>(HearthAndHeritage.id("heritage_sync"));
	public static final StreamCodec<RegistryFriendlyByteBuf, HeritageSyncPayload> CODEC = StreamCodec.composite(
			Identifier.STREAM_CODEC.apply(ByteBufCodecs::optional), HeritageSyncPayload::heritage,
			ByteBufCodecs.VAR_INT.apply(ByteBufCodecs::optional), HeritageSyncPayload::tier,
			Identifier.STREAM_CODEC.apply(ByteBufCodecs::optional), HeritageSyncPayload::chosen,
			ByteBufCodecs.BOOL, HeritageSyncPayload::artificeActive,
			ByteBufCodecs.VAR_INT, HeritageSyncPayload::artificeSelected,
			ItemStack.OPTIONAL_LIST_STREAM_CODEC, HeritageSyncPayload::artificeItems,
			HeritageSyncPayload::new
	);

	public HeritageSyncPayload {
		// Independent list of copied stacks: packets are encoded later on the Netty IO thread.
		List<ItemStack> copies = new java.util.ArrayList<>(artificeItems.size());
		for (ItemStack stack : artificeItems) {
			copies.add(stack.copy());
		}
		artificeItems = List.copyOf(copies);
	}

	@Override
	public Type<HeritageSyncPayload> type() {
		return TYPE;
	}
}
