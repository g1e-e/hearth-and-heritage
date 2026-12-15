package dev.g1ee.hearthandheritage.heritage.artifice;

import dev.g1ee.hearthandheritage.mixin.LivingEntityAccessor;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;

/** Filters packets about an Artifice user before they go to other players. Only ever removes information. */
public final class ArtificeBroadcast {
	/** LivingEntity flag bits: 1 = using an item, 2 = the used hand is the off hand. */
	private static final int USE_BITS = 1 | 2;

	private ArtificeBroadcast() {
	}

	/** The packet other players should get instead of {@code packet} (the same instance if unchanged). */
	@SuppressWarnings("unchecked")
	public static <P extends Packet<?>> P forOthers(ServerPlayer owner, P packet) {
		if (!(packet instanceof ClientboundSetEntityDataPacket data) || !Artifice.isArtificeUse(owner)) {
			return packet;
		}
		EntityDataAccessor<Byte> flags = LivingEntityAccessor.hh$livingFlags();
		boolean changed = false;
		List<SynchedEntityData.DataValue<?>> out = new ArrayList<>(data.packedItems().size());
		for (SynchedEntityData.DataValue<?> value : data.packedItems()) {
			if (value.id() == flags.id() && value.value() instanceof Byte b && (b & USE_BITS) != 0) {
				out.add(SynchedEntityData.DataValue.create(flags, (byte) (b & ~USE_BITS)));
				changed = true;
			} else {
				out.add(value);
			}
		}
		return changed ? (P) new ClientboundSetEntityDataPacket(data.id(), out) : packet;
	}
}
