package dev.g1ee.hearthandheritage.heritage.artifice.beacon;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import org.joml.Vector3f;

import java.util.Random;

import static dev.g1ee.hearthandheritage.heritage.artifice.beacon.BeaconOrbitConfig.*;

/**
 * Deterministic orbit math shared by the server (authoritative positions for combat) and the client
 * (rendering). The rings are concentric circles in ONE vertical plane perpendicular to the owner's body
 * yaw, centred behind the head (the torso transform applied to {@link #torsoLocalCenter()}). A ring's only random parts are its spin speed and
 * direction (slow two-wave modulation); everything is a pure function of a loop's seed, its integrated
 * spin angle and the game tick, using {@link StrictMath} so both sides compute identical values.
 *
 * <p>Offsets returned by {@link #offset}/{@link #offsetAt} are in the ring's local frame: x along the
 * owner's left, y up, z along the owner's facing (always 0 for a ring point). {@link #toWorld} turns one
 * into a world offset for a body yaw.
 */
public final class BeaconOrbitMath {
	private static final double TAU = Math.PI * 2.0;

	private BeaconOrbitMath() {
	}

	/** One modulation: two sine waves (period, phase) that are averaged. */
	public record Wave(int period1, double phase1, int period2, double phase2) {
		static Wave random(Random random, int min, int max) {
			return new Wave(Waves.period(random, min, max), random.nextDouble() * TAU, Waves.period(random, min, max), random.nextDouble() * TAU);
		}

		double at(double tick, double extraPhase) {
			double first = wave(tick, this.period1, this.phase1 + extraPhase);
			if (!TWO_WAVE_MODULATION) {
				return first;
			}
			return (first + wave(tick, this.period2, this.phase2 + extraPhase)) / 2.0;
		}
	}

	/** A loop's random wave parameters (spin speed and direction), derived from its seed (stable across saves, server and client). */
	public record Waves(Wave speed, Wave direction, double baseDirection, long seed) {

		public static Waves of(long seed) {
			Random random = new Random(seed);
			return new Waves(
					Wave.random(random, WAVE_PERIOD_MIN_TICKS, WAVE_PERIOD_MAX_TICKS),
					Wave.random(random, DIRECTION_PERIOD_MIN_TICKS, DIRECTION_PERIOD_MAX_TICKS),
					RANDOM_BASE_DIRECTION && random.nextBoolean() ? -1.0 : 1.0,
					seed);
		}

		static int period(Random random, int min, int max) {
			int lo = Math.max(1, Math.min(min, max));
			int hi = Math.max(lo, Math.max(min, max));
			return lo + random.nextInt(hi - lo + 1);
		}
	}

	/** A sine wave in -1..1 with an integer period (exact for any tick, however large). */
	private static double wave(double tick, int period, double phase) {
		// Whole ticks reduced modulo the period (exact for any tick), plus the fractional part: continuous in time.
		double whole = Math.floor(tick);
		double frac = tick - whole;
		return StrictMath.sin(TAU * (Math.floorMod((long) whole, period) + frac) / period + phase);
	}

	private static int clampLoop(int loop) {
		return Math.max(0, Math.min(loop, LOOP_COUNT - 1));
	}

	/** The smoothed spin direction (-1..1) at a tick. */
	public static double direction(Waves waves, double tick) {
		double w = waves.direction().at(tick, 0.0);
		double half = Math.max(1.0E-6, DIRECTION_SMOOTHING / 2.0);
		double s = Math.max(-1.0, Math.min(1.0, (w - DIRECTION_REVERSE_THRESHOLD) / half));
		return waves.baseDirection() * (s * (3.0 - s * s) / 2.0);
	}

	/** Angle change of a loop over one tick (signed). */
	public static double angularStep(Waves waves, int loop, double tick) {
		double speed = BASE_ANGULAR_SPEED[clampLoop(loop)] * (1.0 + SPEED_MOD_AMPLITUDE * waves.speed().at(tick, 0.0));
		return speed * direction(waves, tick);
	}

	/** Radius of a loop, in blocks (fixed). */
	public static double radius(int loop) {
		return BASE_RADIUS[clampLoop(loop)];
	}

	/**
	 * Local offset of orbiter {@code index} of {@code count} in a loop from the ring centre, at the loop's
	 * spin {@code angle}. Orbiters are spaced evenly around the loop.
	 * Ring-local offsets: x along the owner's left, y up, z along the owner's facing.
	 */
	public static Vec3 offset(Waves waves, int loop, double angle, double tick, int index, int count) {
		return offsetAt(waves, loop, angle, tick, index, count > 0 ? (double) index / count : 0.0);
	}

	/**
	 * Like {@link #offset}, but the orbiter's place around the loop is the fraction {@code slot} of a full
	 * turn (clients animate this fraction when orbiters join or leave).
	 */
	public static Vec3 offsetAt(Waves waves, int loop, double angle, double tick, int index, double slot) {
		double a = angle + TAU * slot;
		double r = radius(loop);
		// The per-ring forward offset is part of the ring centre (torso-local), not of the slot.
		return new Vec3(r * StrictMath.cos(a), r * StrictMath.sin(a), 0.0);
	}

	/** The owner's facing for a body yaw in degrees (horizontal unit vector). */
	public static Vec3 facing(double bodyYawDegrees) {
		double yaw = Math.toRadians(bodyYawDegrees);
		return new Vec3(-Math.sin(yaw), 0.0, Math.cos(yaw));
	}

	/**
	 * The torso's forward pitch in degrees, as the vanilla player renderer turns the body for swimming,
	 * crawling (swim pose on land) and fall flying; 0 when standing. Positive = leaning forward.
	 * <ul>
	 *   <li>Fall flying: fallFlyingScale x (90 + look pitch), 0 during a spin attack.</li>
	 *   <li>Otherwise, swim amount &gt; 0: lerp(swimAmount, 0, in water ? 90 + look pitch : 90).</li>
	 * </ul>
	 */
	public static double torsoPitch(LivingEntity entity, float partial) {
		double xRot = Mth.lerp(partial, entity.xRotO, entity.getXRot());
		if (entity.isFallFlying()) {
			if (entity.isAutoSpinAttack()) {
				return 0.0;
			}
			double ticks = entity.getFallFlyingTicks() + partial;
			double scale = Math.max(0.0, Math.min(1.0, ticks * ticks / 100.0));
			return scale * (90.0 + xRot);
		}
		double swim = entity.getSwimAmount(partial);
		if (swim > 0.0) {
			double target = entity.isInWater() ? 90.0 + xRot : 90.0;
			return swim * target;
		}
		return 0.0;
	}

	/**
	 * Vanilla-computed model body bend (degrees, forward positive): crouching bends the body part by
	 * 0.5 rad. Used for the plane tilt and the server fallback.
	 */
	public static double torsoBend(LivingEntity entity) {
		return entity.isCrouching() && !entity.isFallFlying() && entity.getSwimAmount(1.0F) <= 0.0F ? CROUCH_TORSO_PITCH_DEGREES : 0.0;
	}

	// --- torso transform -------------------------------------------------------------------------

	/** Player model scale applied by the renderer. */
	public static final float MODEL_SCALE = 0.9375F;
	/** The renderer's model translation (before the flip), in blocks. */
	public static final float MODEL_TRANSLATE_Y = -1.501F;
	/** Standing centre height above the feet (standing eye height 1.62 - RING_HEIGHT_BELOW_EYE). */
	private static final double STANDING_CENTER_HEIGHT = 1.62 - RING_HEIGHT_BELOW_EYE;

	/**
	 * The fixed ring-centre offset in torso-local space (model axes, blocks): model +Z is the torso's back,
	 * model +Y points down. Chosen so that standing it is RING_BACK_OFFSET behind the body and
	 * RING_HEIGHT_BELOW_EYE below the eyes.
	 */
	public static Vec3 torsoLocalCenter() {
		double my = -MODEL_TRANSLATE_Y - STANDING_CENTER_HEIGHT / MODEL_SCALE;
		double mz = RING_BACK_OFFSET / MODEL_SCALE;
		return new Vec3(0.0, my, mz);
	}

	/** The torso-local offset for ring {@code loop}: the centre plus the ring's forward offset (model -Z is forward). */
	public static Vec3 torsoLocalCenter(int loop) {
		double[] forward = RING_FORWARD_OFFSET;
		double f = loop < 0 || forward.length == 0 ? 0.0 : forward[Math.min(loop, forward.length - 1)];
		return torsoLocalCenter().add(0.0, 0.0, -f / MODEL_SCALE);
	}

	/** Appends the renderer's model-space transform: flip, player scale, model translation, pixels to blocks. */
	public static void appendModelSpace(Matrix4f m) {
		m.scale(-1.0F, -1.0F, 1.0F);
		m.scale(MODEL_SCALE, MODEL_SCALE, MODEL_SCALE);
		m.translate(0.0F, MODEL_TRANSLATE_Y, 0.0F);
	}

	/**
	 * Server approximation of the rendered torso transform (player space, origin at the feet): the vanilla
	 * setupRotations equivalent (body yaw, swim / crawl / fall-flying pitch and the swim shift), the model
	 * space transform, and the crouch body bend and body offset.
	 */
	public static Matrix4f serverTorso(LivingEntity entity, float bodyYawDegrees, float partial) {
		Matrix4f m = new Matrix4f();
		m.rotateY((float) Math.toRadians(180.0F - bodyYawDegrees));
		double xRot = Mth.lerp(partial, entity.xRotO, entity.getXRot());
		if (entity.isFallFlying()) {
			if (!entity.isAutoSpinAttack()) {
				double ticks = entity.getFallFlyingTicks() + partial;
				double scale = Math.max(0.0, Math.min(1.0, ticks * ticks / 100.0));
				m.rotateX((float) Math.toRadians(scale * (-90.0 - xRot)));
			}
		} else {
			double swim = entity.getSwimAmount(partial);
			if (swim > 0.0) {
				double target = entity.isInWater() ? -90.0 - xRot : -90.0;
				m.rotateX((float) Math.toRadians(swim * target));
				if (entity.isVisuallySwimming()) {
					m.translate(0.0F, -1.0F, 0.3F);
				}
			}
		}
		appendModelSpace(m);
		if (entity.isCrouching()) {
			m.translate(0.0F, 3.2F / 16.0F, 0.0F); // crouch lowers the body by 3.2 pixels (model y is down)
			m.rotateX(0.5F);
		}
		return m;
	}

	/**
	 * The torso's total forward pitch (degrees) from a torso transform: the angle of the torso's up
	 * direction toward the body's facing.
	 */
	public static double torsoPitchOf(Matrix4f torso, double bodyYawDegrees) {
		Vector3f up = torso.transformDirection(new Vector3f(0.0F, -1.0F, 0.0F)).normalize();
		Vec3 facing = facing(bodyYawDegrees);
		double forward = up.x * facing.x + up.z * facing.z;
		return Math.toDegrees(Math.atan2(forward, up.y));
	}

	/** A torso-local point transformed by a torso transform, as an offset from the feet. */
	public static Vec3 torsoPoint(Matrix4f torso, Vec3 local) {
		Vector3f v = torso.transformPosition(new Vector3f((float) local.x, (float) local.y, (float) local.z));
		return new Vec3(v.x, v.y, v.z);
	}

	/** Vanilla crouch torso bend: body xRot 0.5 rad, in degrees. */
	public static final double CROUCH_TORSO_PITCH_DEGREES = Math.toDegrees(0.5);

	/** The ring plane's forward tilt: the inherited share of the torso pitch. */
	public static double ringTilt(double torsoPitchDegrees) {
		return RING_TORSO_PITCH_INHERIT * torsoPitchDegrees;
	}

	/**
	 * Turns a ring-local offset (x = owner's left, y = up, z = facing) into a world offset for a body yaw
	 * and a forward tilt of the ring plane (degrees, about the body's right axis; positive leans the top
	 * forward).
	 */
	public static Vec3 toWorld(Vec3 local, double bodyYawDegrees, double tiltDegrees) {
		double t = Math.toRadians(tiltDegrees);
		double cos = Math.cos(t);
		double sin = Math.sin(t);
		// Forward tilt: up moves toward facing, facing moves toward down.
		double y = local.y * cos - local.z * sin;
		double z = local.y * sin + local.z * cos;
		return toWorld(new Vec3(local.x, y, z), bodyYawDegrees);
	}

	/** Turns a ring-local offset (x = owner's left, y = up, z = facing) into a world offset for a body yaw in degrees. */
	public static Vec3 toWorld(Vec3 local, double bodyYawDegrees) {
		double yaw = Math.toRadians(bodyYawDegrees);
		double sin = Math.sin(yaw);
		double cos = Math.cos(yaw);
		// left = (cos, 0, sin), facing = (-sin, 0, cos)
		return new Vec3(local.x * cos - local.z * sin, local.y, local.x * sin + local.z * cos);
	}

	/** The outermost distance any orbiter can reach from the ring centre (for search boxes). */
	public static double maxReach() {
		double max = 0.0;
		for (int i = 0; i < LOOP_COUNT; i++) {
			max = Math.max(max, BASE_RADIUS[i]);
		}
		return max + Math.max(ITEM_HIT_RADIUS, BLOCK_HIT_RADIUS);
	}

	/** How far from the player's chest the ring can reach (ring offset + outermost radius + hit radius). */
	public static double protectRadius() {
		return maxReach() + RING_BACK_OFFSET + Math.abs(RING_HEIGHT_BELOW_EYE);
	}

	/** Wraps an angle into [0, 2pi). */
	public static double wrap(double angle) {
		double wrapped = angle % TAU;
		return wrapped < 0.0 ? wrapped + TAU : wrapped;
	}
}
