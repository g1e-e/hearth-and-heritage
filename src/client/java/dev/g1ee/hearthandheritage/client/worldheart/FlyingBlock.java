package dev.g1ee.hearthandheritage.client.worldheart;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;

/** One block on its way from the ground to its new place. Positions are those of its lowest corner. */
final class FlyingBlock {
	private static final double SHORTEST = 4.0;
	private static final double LONGEST = 12.0;
	/** How fast a block breaks out of the ground, in blocks per tick. */
	private static final Vec3 LIFT_OFF = new Vec3(0.0, 0.3, 0.0);
	/** How far it tumbles on the way, in radians. */
	private static final float TUMBLE = 0.7F;
	/** How much of the way to where it should be a lifted block goes in one tick. */
	private static final double PULL = 0.2;
	private static final double SPEED_UP = 0.3;
	/** How far above a buried block to look for the light it comes out into. */
	private static final int BURIED = 16;

	private BlockState state;
	private Vec3 start;
	private Vec3 startSpeed;
	private double startTick;
	private double duration;
	private @Nullable BlockPos to;
	private float startAngle;
	private final Vector3f axis;

	private int grab;
	private Vec3 center = Vec3.ZERO;
	private final Vec3 side;
	private double centerSize;
	/** The fastest it may move right now, so it does not start off with a jerk. */
	private double waitingSpeed;
	private Vec3 before;
	private int lastFollowed;

	private int sky;
	private int blockLight;
	private int landedAt = -1;
	private @Nullable BlockState heldBackState;
	private @Nullable ClientboundBlockEntityDataPacket heldBackData;

	FlyingBlock(ClientLevel level, BlockPos from, BlockState state, int tick) {
		this.state = state;
		this.start = Vec3.atLowerCornerOf(from);
		this.before = start;
		this.startSpeed = LIFT_OFF;
		this.startTick = tick;
		this.lastFollowed = tick;
		// Every block tumbles its own way, the same each time it is drawn.
		long seed = Mth.getSeed(from);
		double turn = (seed & 0xFFFF) / 65536.0 * Math.PI * 2.0;
		double height = (seed >> 16 & 0xFFFF) / 32768.0 - 1.0;
		double across = Math.sqrt(1.0 - height * height);
		this.side = new Vec3(Math.cos(turn) * across, height, Math.sin(turn) * across);
		this.axis = side.toVector3f();
		for (Direction direction : Direction.values()) {
			light(level, from.relative(direction));
		}
		// Buried blocks are about to be out in the light.
		for (int up = 2; up <= BURIED && sky == 0; up++) {
			light(level, from.above(up));
		}
	}

	BlockState state() {
		return state;
	}

	/** A moved block can come out changed, like sand as sandstone. */
	void become(BlockState state) {
		this.state = state;
	}

	void flyTo(BlockPos to, double tick) {
		Vec3 speed = speed(tick);
		start = position(tick);
		startAngle = angle(tick);
		startSpeed = speed;
		startTick = tick;
		this.to = to;
		heldBackState = null;
		heldBackData = null;
		double distance = Vec3.atLowerCornerOf(to).distanceTo(start);
		duration = Math.min(LONGEST, SHORTEST + distance * 0.5);
	}

	/** It has no place yet and stays near the center of the grab. */
	void circle(int grab, double tick) {
		if (to != null) {
			// It goes on from where it is now, not from where its last flight began.
			start = position(tick);
			before = start;
			waitingSpeed = 0.0;
			startAngle = angle(tick);
			to = null;
			heldBackState = null;
			heldBackData = null;
		}
		this.grab = grab;
	}

	void follow(Vec3 center, double size, int tick) {
		this.center = center;
		centerSize = size;
		lastFollowed = tick;
	}

	int grab() {
		return grab;
	}

	int lastFollowed() {
		return lastFollowed;
	}

	@Nullable BlockPos to() {
		return to;
	}

	boolean hasArrived(int tick) {
		return tick - startTick >= duration;
	}

	void tick(ClientLevel level, int tick) {
		if (to == null) {
			before = start;
			Vec3 around = side.yRot((float) (tick * 0.12)).scale(centerSize + 1.5);
			Vec3 pulled = center.add(around).subtract(0.5, 0.5, 0.5).subtract(start).scale(PULL);
			waitingSpeed += SPEED_UP;
			start = start.add(pulled.length() > waitingSpeed ? pulled.normalize().scale(waitingSpeed) : pulled);
			startTick = tick;
		}
		// Inside the ground there is no light at all, so it only fades slowly.
		sky = Math.max(0, sky - 1);
		blockLight = Math.max(0, blockLight - 1);
		light(level, BlockPos.containing(position(tick).add(0.5, 0.5, 0.5)));
	}

	private void light(ClientLevel level, BlockPos at) {
		sky = Math.max(sky, level.getBrightness(LightLayer.SKY, at));
		blockLight = Math.max(blockLight, level.getBrightness(LightLayer.BLOCK, at));
	}

	int light(LightLayer layer) {
		return layer == LightLayer.SKY ? sky : blockLight;
	}

	private double progress(double tick) {
		return Mth.clamp((tick - startTick) / duration, 0.0, 1.0);
	}

	/** A smooth curve from where it was, at the speed it had, to rest in its new place. */
	Vec3 position(double tick) {
		if (to == null) {
			return before.lerp(start, Mth.clamp(tick - startTick, 0.0, 1.0));
		}
		double t = progress(tick);
		double t2 = t * t;
		double t3 = t2 * t;
		return start.scale(2.0 * t3 - 3.0 * t2 + 1.0)
				.add(startSpeed.scale((t3 - 2.0 * t2 + t) * duration))
				.add(Vec3.atLowerCornerOf(to).scale(-2.0 * t3 + 3.0 * t2));
	}

	private Vec3 speed(double tick) {
		if (to == null) {
			Vec3 circling = start.subtract(before);
			return circling.lengthSqr() > 0.0 ? circling : startSpeed;
		}
		return position(tick).subtract(position(tick - 1.0));
	}

	Vector3f axis() {
		return axis;
	}

	float angle(double tick) {
		if (to == null) {
			return startAngle;
		}
		double t = progress(tick);
		return (float) (startAngle * (1.0 - t) + TUMBLE * Math.sin(Math.PI * t) * Math.min(1.0, duration / LONGEST));
	}

	void landed(int tick) {
		landedAt = tick;
	}

	/** Or -1 while it is still flying. */
	int landedAt() {
		return landedAt;
	}

	void holdBack(BlockState state) {
		heldBackState = state;
	}

	void holdBack(ClientboundBlockEntityDataPacket data) {
		heldBackData = data;
	}

	/** What the server has put where it is going, once that is known. */
	@Nullable BlockState heldBackState() {
		return heldBackState;
	}

	@Nullable ClientboundBlockEntityDataPacket heldBackData() {
		return heldBackData;
	}
}
