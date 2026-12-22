package dev.g1ee.hearthandheritage.ability.input;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Predicate;

/**
 * The shared input conditions. Each is written once here and reused by every skill that needs it.
 * Movement conditions are evaluated from the player itself, so the server checks them on its own
 * copy; only {@link ClientKey} states come from the client.
 */
public final class InputConditions {
	private static final Map<Identifier, InputCondition> BY_ID = new LinkedHashMap<>();

	public static final InputCondition SNEAKING = register("sneaking", c -> c.player().isShiftKeyDown());
	public static final InputCondition SPRINTING = register("sprinting", c -> c.player().isSprinting());
	public static final InputCondition ON_GROUND = register("on_ground", c -> c.player().onGround());
	public static final InputCondition MIDAIR = register("midair", c -> !c.player().onGround() && !c.player().isInWater() && !c.player().onClimbable());
	public static final InputCondition RISING = register("rising", c -> !c.player().onGround() && c.player().getDeltaMovement().y > 0.0);
	public static final InputCondition FALLING = register("falling", c -> !c.player().onGround() && c.player().getDeltaMovement().y < 0.0);
	public static final InputCondition JUMP_HELD = register("jump_held", c -> c.isDown(ClientKey.JUMP));

	private InputConditions() {
	}

	public static InputCondition register(String path, Predicate<InputContext> test) {
		return register(HearthAndHeritage.id(path), test);
	}

	public static InputCondition register(Identifier id, Predicate<InputContext> test) {
		InputCondition condition = new InputCondition(id, test);
		if (BY_ID.putIfAbsent(id, condition) != null) {
			throw new IllegalStateException("Duplicate input condition " + id);
		}
		return condition;
	}

	public static @Nullable InputCondition get(Identifier id) {
		return BY_ID.get(id);
	}
}
