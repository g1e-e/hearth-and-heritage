package dev.g1ee.hearthandheritage.heritage.artifice.beacon;

/**
 * Every tunable of the beacon Artifice item in one place. Edit the values here and rebuild.
 *
 * <p>Orbits: the orbiters form {@link #LOOP_COUNT} concentric rings in ONE vertical plane behind the
 * owner's head, perpendicular to their body yaw (a halo / back-mandala). Arrays below have one entry per
 * ring (index 0 = innermost, 1 = middle, 2 = outermost). The only random factor is each ring's spin speed
 * and direction (slow sine waves with random periods and phases, picked once per player and saved).
 * Angles are in radians unless the name says DEG; times are in game ticks (20 per second); distances are
 * in blocks.
 */
public final class BeaconOrbitConfig {
	private BeaconOrbitConfig() {
	}

	// ------------------------------------------------------------------------------------------
	// Rings and capacity
	// ------------------------------------------------------------------------------------------

	/** Number of rings. The per-ring arrays below must have exactly this many entries. */
	public static final int LOOP_COUNT = 3;

	/** Maximum orbiters in each ring (innermost first). New orbiters fill the smallest ring with space first. */
	public static final int[] LOOP_CAPACITY = {8, 10, 12};

	/** The largest capacity of any ring (network list bound). */
	public static final int MAX_PER_LOOP = Math.max(LOOP_CAPACITY[0], Math.max(LOOP_CAPACITY[1], LOOP_CAPACITY[2]));

	// ------------------------------------------------------------------------------------------
	// Ring shape and placement
	// ------------------------------------------------------------------------------------------

	/** Radius of each ring, in blocks. Item/block render sizes below are chosen so neighbours and rings do not overlap. */
	public static final double[] BASE_RADIUS = {0.45, 0.65, 0.85};

	/**
	 * Forward offset of each ring (toward the body yaw's facing) from the ring plane, in blocks.
	 * The middle ring sits a little in front of the other two.
	 */
	public static final double[] RING_FORWARD_OFFSET = {0.0, 0.06, 0.0};

	/** The ring centre sits this far behind the body centre (opposite to the body's facing), in blocks. */
	public static final double RING_BACK_OFFSET = 0.45;

	/** The ring centre sits this far below the eyes (so it is level with the back of the head), in blocks. */
	public static final double RING_HEIGHT_BELOW_EYE = 0.15;

	/**
	 * Very slight visual drag of the ring behind the torso (client only): exponential smoothing time
	 * constants in ticks for the ring centre and the plane's yaw (0 = rigid). About 1-2 ticks of lag; the
	 * ring snaps instantly on a teleport or jump of more than 4 blocks / 120 degrees and on first spawn.
	 */
	/** Share of the torso's forward pitch (swimming, crawling, fall flying) that the ring plane inherits. */
	public static final double RING_TORSO_PITCH_INHERIT = 0.8;

	public static final double RING_FOLLOW_POSITION_SMOOTHING = 0.75;
	public static final double RING_FOLLOW_YAW_SMOOTHING = 0.75;

	/** Base angular speed of each ring, in radians per tick (0.10 rad/tick is about one turn per 3 s). */
	public static final double[] BASE_ANGULAR_SPEED = {0.10, 0.075, 0.055};

	/**
	 * Chest height as a fraction of the player's current bounding-box height (0.65 x 1.8 = 1.17 blocks
	 * standing; follows crouching, swimming and scale changes).
	 */
	public static final double CHEST_HEIGHT_FRACTION = 0.65;

	// ------------------------------------------------------------------------------------------
	// Modulation (sine waves; the only random factor: spin speed and direction)
	// ------------------------------------------------------------------------------------------

	/** Speed modulation amplitude as a fraction of the base speed (0.25 = +/-25%). */
	public static final double SPEED_MOD_AMPLITUDE = 0.19;

	/** Shortest random wave period, in ticks (speed wave). */
	public static final int WAVE_PERIOD_MIN_TICKS = 210;

	/** Longest random wave period, in ticks (speed wave). */
	public static final int WAVE_PERIOD_MAX_TICKS = 840;

	// ------------------------------------------------------------------------------------------
	// Spin direction (a slow wave that occasionally reverses the spin)
	// ------------------------------------------------------------------------------------------

	/** Shortest random period of the direction wave, in ticks. */
	public static final int DIRECTION_PERIOD_MIN_TICKS = 210;

	/** Longest random period of the direction wave, in ticks. */
	public static final int DIRECTION_PERIOD_MAX_TICKS = 840;

	/**
	 * The spin reverses while the direction wave (a sine in -1..1) is below this value. -0.6 means the
	 * loop spins backwards for roughly 30% of each direction period; -1.0 or lower never reverses.
	 */
	public static final double DIRECTION_REVERSE_THRESHOLD = -0.6;

	/**
	 * How gradual a reversal is: the width of the wave band (around the threshold) over which the
	 * spin eases from full forward to full backward. Smaller = snappier flip.
	 */
	public static final double DIRECTION_SMOOTHING = 0.15;

	/** Whether each loop also gets a random base spin direction (clockwise or counter-clockwise). */
	public static final boolean RANDOM_BASE_DIRECTION = true;


	// ------------------------------------------------------------------------------------------
	// Combat
	// ------------------------------------------------------------------------------------------

	/**
	 * Whether orbiters in their slots passively damage living entities they touch (not the owner).
	 * Off by default: orbiters then only damage a target through the counterattack.
	 */
	public static final boolean PASSIVE_CONTACT_DAMAGE = false;

	/** Damage an orbiter deals to a living entity it touches (attributed to the player). */
	public static final float ORBITER_DAMAGE = 4.0F;

	/** Ticks before the same orbiter can damage the same entity again. */
	public static final int DAMAGE_COOLDOWN_TICKS = 10;

	/** Touch radius of an orbiting item, in blocks. */
	public static final double ITEM_HIT_RADIUS = 0.35;

	/** Touch radius of an orbiting block, in blocks. */
	public static final double BLOCK_HIT_RADIUS = 0.5;

	/** Whether orbiters destroy projectiles that are not the player's own. */
	public static final boolean BLOCK_PROJECTILES = true;

	/** Extra radius added to an orbiter's hit radius when checking projectiles, in blocks. */
	public static final double PROJECTILE_MARGIN = 0.25;

	/** How far beyond the outermost possible orbit to look for projectiles (covers fast arrows), in blocks. */
	public static final double PROJECTILE_SEARCH_EXTRA = 8.0;

	/**
	 * Orbiters keep orbiting, damaging and blocking while the beacon is not the selected Artifice item
	 * and while Artifice is switched off. False = they still orbit (and render) but do nothing.
	 */
	public static final boolean ORBIT_ACTIVE_WHEN_NOT_SELECTED = true;

	// ------------------------------------------------------------------------------------------
	// Pickup
	// ------------------------------------------------------------------------------------------

	/** Spill a picked-up block's container contents (hopper, chest, ...) where the block was. */
	public static final boolean SPILL_CONTAINER_CONTENTS = true;

	// ------------------------------------------------------------------------------------------
	// Sync and rendering
	// ------------------------------------------------------------------------------------------

	/** How often the full orbit state is resent to the player and everyone tracking them, in ticks (drift correction). */
	public static final int RESYNC_INTERVAL_TICKS = 200;

	/** Blocks placed by the right-click line return to their owner's orbit this many ticks after landing. */
	public static final int LINE_BLOCK_RETURN_TICKS = 80;

	/** Longest gap (ticks) that is simulated tick by tick after a pause (relog, chunk unload); longer gaps just resume. */
	public static final int MAX_CATCH_UP_TICKS = 200;

	/** Render scale of an orbiting item (item model, ground display). */
	public static final float ITEM_RENDER_SCALE = 0.2F;

	/** Render scale of an orbiting block (block model). */
	public static final float BLOCK_RENDER_SCALE = 0.2F;

	/** Orbiting items and blocks also spin around their own vertical axis at this many radians per tick. */
	public static final double SELF_SPIN_SPEED = 0.08;

	// ------------------------------------------------------------------------------------------
	// Block line (right click)
	// ------------------------------------------------------------------------------------------

	/** Line damage per block of head movement (segment length x this), once per entity per activation, owner immune. */
	public static final float LINE_DAMAGE_PER_BLOCK = 12.0F;

	/** Most blocks one line activation can place (no cap: it runs until the orbiting blocks are used up or right click is released). */
	public static final int LINE_MAX_BLOCKS = Integer.MAX_VALUE;

	/** Ticks an orbiting block takes to fly from its orbit position to its place in the line (placed on arrival). */
	public static final int LINE_FLIGHT_TICKS = 5;

	/** Flight easing: progress = t^power (1 = linear, 2 = ease-in). */
	public static final double LINE_FLIGHT_EASE_POWER = 2.0;

	// ------------------------------------------------------------------------------------------
	// Ammunition (orbiting items pay for Artifice consumables)
	// ------------------------------------------------------------------------------------------

	/** Ticks the consumed orbiting item flies to the player's hand before vanishing (0 = it just disappears). */
	public static final int CONSUME_FLIGHT_TICKS = 3;

	// ------------------------------------------------------------------------------------------
	// Modulation randomness
	// ------------------------------------------------------------------------------------------

	/**
	 * Each modulation (speed, direction) is the sum of two sine waves with their own
	 * random periods and phases, averaged, so the result is less periodic than a single wave.
	 */
	public static final boolean TWO_WAVE_MODULATION = true;


	// ------------------------------------------------------------------------------------------
	// Entry animation (a newly picked-up block/item flies to its orbit slot)
	// ------------------------------------------------------------------------------------------

	/** Ticks a newly picked-up block (from its block position) or item (from the player's chest) takes to fly to its orbit slot. */
	public static final int ENTRY_FLIGHT_TICKS = 10;

	/** Entry flight easing: progress = 1 - (1 - t)^power (1 = linear, 3 = strong ease-out toward the slot). */
	public static final double ENTRY_FLIGHT_EASE_POWER = 3.0;

	// ------------------------------------------------------------------------------------------
	// Spacing changes and facing (client visuals)
	// ------------------------------------------------------------------------------------------

	/** Ticks the orbiters of a loop take to ease to their new even spacing when one joins or leaves (0 = snap). */
	public static final int SPACING_EASE_TICKS = ENTRY_FLIGHT_TICKS;

	/** How far ahead (ticks) the motion direction is sampled to face an orbiter along its path. */
	public static final double FACING_LOOKAHEAD_TICKS = 0.5;

	/** Facing smoothing: fraction of the remaining turn done per tick (1 = instant, smaller = smoother). */
	public static final double FACING_SMOOTHING = 0.35;

	// ------------------------------------------------------------------------------------------
	// Combat behaviours (any orbiter, item or block; not consumed). Busy orbiters are out of their slot.
	// ------------------------------------------------------------------------------------------

	/** Projectile interception: the closest free orbiter flies to a projectile heading for the player and destroys it. */
	public static final boolean PROJECTILE_INTERCEPT_ENABLED = true;
	/** How many ticks ahead a projectile's path is predicted (straight line from its current motion). */
	public static final int INTERCEPT_PREDICT_TICKS = 6;
	/** Extra distance (blocks) beyond the orbit reach within which a predicted projectile is intercepted. */
	public static final double INTERCEPT_MARGIN = 1.0;
	/** Orbiter speed (blocks per tick) used to decide whether an orbiter can reach the intercept point in time. */
	public static final double INTERCEPT_FLIGHT_SPEED = 2.0;
	/** The projectile counts as touched when its last step passes this close (blocks) to the intercept point. */
	public static final double INTERCEPT_CONTACT_RADIUS = 1.25;
	/** Most orbiters intercepting at once. */
	public static final int INTERCEPT_MAX_SIMULTANEOUS = 4;
	/** Ticks the interceptor stays at the intercept point before it flies back. */
	public static final int INTERCEPT_HOLD_TICKS = 1;
	/** How far (blocks) around the orbit projectiles are looked for. */
	public static final double INTERCEPT_SEARCH_RANGE = 16.0;

	/** Melee shield: orbiters snap between the attacker and the player and cancel the hit. */
	public static final boolean MELEE_SHIELD_ENABLED = true;
	/** Most orbiters that form the shield (fewer if fewer are free). */
	public static final int MELEE_SHIELD_MAX_ORBITERS = 4;
	/** After a shielded hit, the next hit is only shielded after this many ticks. */
	public static final int MELEE_SHIELD_COOLDOWN_TICKS = 10;
	/** Only attacks from this close (blocks) count as melee for the shield. */
	public static final double MELEE_SHIELD_MAX_ATTACK_DISTANCE = 8.0;
	/** Shield distance from the player towards the attacker, and spacing between shield orbiters (blocks). */
	public static final double MELEE_SHIELD_DISTANCE = 0.9;
	public static final double MELEE_SHIELD_SPACING = 0.45;
	/** Shield flight timing (ticks): snap out, hold, return to the slot. */
	public static final int SHIELD_OUT_TICKS = 2;
	public static final int SHIELD_HOLD_TICKS = 5;
	public static final int SHIELD_BACK_TICKS = 5;

	/** Counterattack: each of the player's melee hits sends one orbiter to fly at the target and hit it. */
	public static final boolean COUNTERATTACK_ENABLED = true;
	/** Most orbiters attacking (in flight) at the same time. */
	public static final int MAX_ATTACKERS = 2;
	/** No counterattack strike when the target is farther than this (blocks) from the player. */
	public static final double COUNTERATTACK_MAX_DISTANCE = 16.0;
	/** Attack flight speed (blocks per tick), and the shortest and longest one-way flight (ticks). */
	public static final double ATTACK_FLIGHT_SPEED = 2.5;
	public static final int ATTACK_MIN_FLIGHT_TICKS = 2;
	public static final int ATTACK_MAX_FLIGHT_TICKS = 6;
	/** Ticks the attacker stays at the target after hitting. */
	public static final int ATTACK_HOLD_TICKS = 1;
	/** Orbiter hits reset the target's damage invulnerability frames so a hit every 4 ticks really lands. */
	public static final boolean ATTACK_IGNORES_INVULNERABILITY_FRAMES = true;
}
