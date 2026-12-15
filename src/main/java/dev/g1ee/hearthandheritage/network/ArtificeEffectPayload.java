package dev.g1ee.hearthandheritage.network;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Client to server: the Artifice owner left or right clicked while the selected Artifice item has an
 * Artifice-only effect (for example the recovery compass). Only an intent: the server checks
 * ownership, that Artifice is on, which item is selected and ranges, and does its own raycast.
 *
 * @param action {@link #ATTACK} (left click) or {@link #USE} (right click)
 * @param yRot   the client's view yaw at the click (the server's copy can lag one tick)
 * @param xRot   the client's view pitch at the click
 * @param hit    what the client's crosshair was on at the click ({@code Minecraft.hitResult}), so the
 *               server uses exactly the target the player sees even when a mod changes the player's
 *               height, eye position or camera. {@link ClientHit#NONE} when there is no client (tests):
 *               the server then raycasts itself.
 */
public record ArtificeEffectPayload(int action, float yRot, float xRot, ClientHit hit) implements CustomPacketPayload {
	public static final int ATTACK = 0;
	public static final int USE = 1;

	/** No client crosshair result (server-side callers such as GameTests). */
	public ArtificeEffectPayload(int action, float yRot, float xRot) {
		this(action, yRot, xRot, ClientHit.NONE);
	}

	public static final Type<ArtificeEffectPayload> TYPE = new Type<>(HearthAndHeritage.id("artifice_effect"));
	public static final StreamCodec<RegistryFriendlyByteBuf, ArtificeEffectPayload> CODEC = StreamCodec.of(
			(buf, payload) -> {
				ByteBufCodecs.VAR_INT.encode(buf, payload.action());
				buf.writeFloat(payload.yRot());
				buf.writeFloat(payload.xRot());
				ClientHit.write(buf, payload.hit());
			},
			buf -> new ArtificeEffectPayload(ByteBufCodecs.VAR_INT.decode(buf), buf.readFloat(), buf.readFloat(), ClientHit.read(buf))
	);

	/**
	 * The client's crosshair result at the click.
	 *
	 * @param kind     {@link #NONE_KIND}, {@link #MISS}, {@link #BLOCK} or {@link #ENTITY}
	 * @param blockPos the hit block (BLOCK), or the cell of the end point (MISS)
	 * @param face     the hit face
	 * @param location the exact hit point
	 * @param entityId the hit entity's network id (ENTITY), else -1
	 */
	public record ClientHit(int kind, BlockPos blockPos, Direction face, Vec3 location, int entityId) {
		public static final int NONE_KIND = 0;
		public static final int MISS = 1;
		public static final int BLOCK = 2;
		public static final int ENTITY = 3;

		public static final ClientHit NONE = new ClientHit(NONE_KIND, BlockPos.ZERO, Direction.UP, Vec3.ZERO, -1);

		public boolean present() {
			return this.kind != NONE_KIND;
		}

		static void write(RegistryFriendlyByteBuf buf, ClientHit hit) {
			ByteBufCodecs.VAR_INT.encode(buf, hit.kind());
			if (hit.kind() == NONE_KIND) {
				return;
			}
			BlockPos.STREAM_CODEC.encode(buf, hit.blockPos());
			Direction.STREAM_CODEC.encode(buf, hit.face());
			buf.writeDouble(hit.location().x);
			buf.writeDouble(hit.location().y);
			buf.writeDouble(hit.location().z);
			buf.writeInt(hit.entityId());
		}

		static ClientHit read(RegistryFriendlyByteBuf buf) {
			int kind = ByteBufCodecs.VAR_INT.decode(buf);
			if (kind == NONE_KIND) {
				return NONE;
			}
			BlockPos pos = BlockPos.STREAM_CODEC.decode(buf);
			Direction face = Direction.STREAM_CODEC.decode(buf);
			Vec3 location = new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble());
			int entityId = buf.readInt();
			return new ClientHit(kind, pos, face, location, entityId);
		}

		/** Builds the client hit from the crosshair result (client side). */
		public static ClientHit of(@Nullable HitResult hit, @Nullable Entity crosshairEntity) {
			if (hit == null) {
				return NONE;
			}
			if (hit instanceof EntityHitResult entityHit) {
				Entity entity = entityHit.getEntity();
				return new ClientHit(ENTITY, entity.blockPosition(), Direction.UP, entityHit.getLocation(), entity.getId());
			}
			if (crosshairEntity != null && hit.getType() == HitResult.Type.ENTITY) {
				return new ClientHit(ENTITY, crosshairEntity.blockPosition(), Direction.UP, hit.getLocation(), crosshairEntity.getId());
			}
			BlockPos pos = hit instanceof BlockHitResult blockHit ? blockHit.getBlockPos() : BlockPos.containing(hit.getLocation());
			Direction face = hit instanceof BlockHitResult blockHit ? blockHit.getDirection() : Direction.UP;
			int kind = hit.getType() == HitResult.Type.BLOCK ? BLOCK : MISS;
			return new ClientHit(kind, pos, face, hit.getLocation(), -1);
		}
	}

	@Override
	public Type<ArtificeEffectPayload> type() {
		return TYPE;
	}
}
