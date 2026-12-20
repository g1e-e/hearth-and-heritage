package dev.g1ee.hearthandheritage.heritage.artifice.beacon;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * One orbit ring: its random seed (spin wave phases/periods), its integrated spin angle at {@link #angleTick},
 * and its orbiters (spaced evenly, in insertion order).
 */
public final class OrbitLoop {
	public static final Codec<OrbitLoop> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			Codec.LONG.fieldOf("seed").forGetter(l -> l.seed),
			Codec.DOUBLE.fieldOf("angle").forGetter(l -> l.angle),
			Codec.LONG.fieldOf("tick").forGetter(l -> l.angleTick),
			Orbiter.CODEC.listOf().fieldOf("orbiters").forGetter(l -> l.orbiters)
	).apply(instance, OrbitLoop::new));

	public static final StreamCodec<RegistryFriendlyByteBuf, OrbitLoop> STREAM_CODEC = StreamCodec.composite(
			ByteBufCodecs.LONG, l -> l.seed,
			ByteBufCodecs.DOUBLE, l -> l.angle,
			ByteBufCodecs.LONG, l -> l.angleTick,
			Orbiter.STREAM_CODEC.apply(ByteBufCodecs.list(BeaconOrbitConfig.MAX_PER_LOOP)), l -> l.orbiters,
			OrbitLoop::new);

	final long seed;
	double angle;
	long angleTick;
	final List<Orbiter> orbiters;
	/** Most orbiters this ring holds (set by the store from its index). */
	int capacity = BeaconOrbitConfig.MAX_PER_LOOP;
	private BeaconOrbitMath.Waves waves;

	OrbitLoop(long seed, double angle, long angleTick, List<Orbiter> orbiters) {
		this.seed = seed;
		this.angle = Double.isFinite(angle) ? angle : 0.0;
		this.angleTick = angleTick;
		this.orbiters = new ArrayList<>(orbiters);
	}

	public long seed() {
		return this.seed;
	}

	public double angle() {
		return this.angle;
	}

	/**
	 * The spin angle at the continuous time {@code time} (ticks, with fraction), for rendering. Between
	 * ticks the angle advances linearly by the step of the tick it is in, so it is continuous and smooth.
	 * Does not change the loop.
	 */
	public double angleAt(int loop, double time) {
		double dt = time - this.angleTick;
		if (dt >= 0.0 && dt <= 1.0) {
			return this.angle + BeaconOrbitMath.angularStep(this.waves(), loop, this.angleTick) * dt;
		}
		if (dt < 0.0 && dt >= -1.0) {
			return this.angle + BeaconOrbitMath.angularStep(this.waves(), loop, this.angleTick - 1) * dt;
		}
		return this.angle;
	}

	/** Sets the integrated spin angle (client-side phase corrections). */
	public void setAngle(double angle) {
		this.angle = BeaconOrbitMath.wrap(angle);
	}

	/** Sets the tick the integrated spin angle belongs to (client-side re-basing). */
	public void setAngleTick(long tick) {
		this.angleTick = tick;
	}

	public long angleTick() {
		return this.angleTick;
	}

	/** An independent copy of this loop (own orbiter list, orbiters with copied stacks) for network payloads. */
	OrbitLoop snapshot() {
		List<Orbiter> copy = new ArrayList<>(this.orbiters.size());
		for (Orbiter orbiter : this.orbiters) {
			copy.add(orbiter.snapshot());
		}
		return new OrbitLoop(this.seed, this.angle, this.angleTick, copy);
	}

	public List<Orbiter> orbiters() {
		return java.util.Collections.unmodifiableList(this.orbiters);
	}

	public BeaconOrbitMath.Waves waves() {
		if (this.waves == null) {
			this.waves = BeaconOrbitMath.Waves.of(this.seed);
		}
		return this.waves;
	}

	public boolean hasSpace() {
		return this.orbiters.size() < this.capacity;
	}

	/**
	 * Integrates the spin tick by tick up to {@code now}. A gap longer than
	 * {@link BeaconOrbitConfig#MAX_CATCH_UP_TICKS} (or time going backwards) just resumes at {@code now}.
	 */
	public void advanceTo(int loop, long now) {
		if (now < this.angleTick || now - this.angleTick > BeaconOrbitConfig.MAX_CATCH_UP_TICKS) {
			this.angleTick = now;
			return;
		}
		BeaconOrbitMath.Waves w = this.waves();
		while (this.angleTick < now) {
			this.angle = BeaconOrbitMath.wrap(this.angle + BeaconOrbitMath.angularStep(w, loop, this.angleTick));
			this.angleTick++;
		}
	}

	/** Ring-local offset (see {@link BeaconOrbitMath#toWorld}) of orbiter {@code index} at the current angle and tick. */
	public Vec3 offset(int loop, int index) {
		return BeaconOrbitMath.offset(this.waves(), loop, this.angle, this.angleTick, index, this.orbiters.size());
	}
}
