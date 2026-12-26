package dev.g1ee.hearthandheritage.ability.input;

/**
 * The shared input conditions. Each is written once here and reused by every skill that needs it.
 * Movement conditions are evaluated from the player itself, so the server checks them on its own
 * copy; only {@link ClientKey} states come from the client.
 */
public final class InputConditions {
	public static final InputCondition SNEAKING = c -> c.player().isShiftKeyDown();
	public static final InputCondition SPRINTING = c -> c.player().isSprinting();
	public static final InputCondition ON_GROUND = c -> c.player().onGround();
	public static final InputCondition MIDAIR = c -> !c.player().onGround() && !c.player().isInWater() && !c.player().onClimbable();
	public static final InputCondition RISING = c -> !c.player().onGround() && c.player().getDeltaMovement().y > 0.0;
	public static final InputCondition FALLING = c -> !c.player().onGround() && c.player().getDeltaMovement().y < 0.0;
	public static final InputCondition JUMP_HELD = c -> c.isDown(ClientKey.JUMP);

	private InputConditions() {
	}
}
