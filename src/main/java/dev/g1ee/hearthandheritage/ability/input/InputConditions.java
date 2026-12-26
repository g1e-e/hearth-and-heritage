package dev.g1ee.hearthandheritage.ability.input;

import net.minecraft.core.component.DataComponents;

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

	/** So that a skill on the use key leaves eating alone. */
	public static final InputCondition NO_FOOD_IN_HAND = c -> !c.player().getMainHandItem().has(DataComponents.FOOD);

	private InputConditions() {
	}
}
