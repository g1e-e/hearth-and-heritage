package dev.g1ee.hearthandheritage.ability;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import dev.g1ee.hearthandheritage.ability.input.InputBinding;
import dev.g1ee.hearthandheritage.ability.input.InputButton;
import dev.g1ee.hearthandheritage.ability.input.InputContext;
import dev.g1ee.hearthandheritage.ability.input.InputMatcher;
import dev.g1ee.hearthandheritage.ability.input.InputTrigger;
import dev.g1ee.hearthandheritage.ability.input.SkillUse;
import dev.g1ee.hearthandheritage.heritage.Heritage;
import dev.g1ee.hearthandheritage.heritage.HeritageServer;
import dev.g1ee.hearthandheritage.network.AbilityButtonPayload;
import dev.g1ee.hearthandheritage.network.AbilityStatePayload;
import dev.g1ee.hearthandheritage.network.AwakeningInputPayload;
import dev.g1ee.hearthandheritage.network.AwakeningSelectPayload;
import dev.g1ee.hearthandheritage.network.ModNetworking;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Runs abilities on the server. The client only reports "button pressed/released", "slot selected" and
 * "click pressed/released"; everything else (which ability, cooldowns, stacks, conditions, which
 * binding fires) is decided here.
 */
public final class AbilityServer {
	private static final AttachmentType<AbilityState> STATE = AttachmentRegistry.create(HearthAndHeritage.id("ability_state"),
			builder -> builder.persistent(AbilityState.CODEC).initializer(AbilityState::new).copyOnDeath());

	/** How often a held channel counts as another use. */
	private static final int CHANNEL_USE_TICKS = 20;

	private AbilityServer() {
	}

	public static void init() {
		ModNetworking.receive(AbilityButtonPayload.TYPE, (player, payload) -> {
			if (payload.pressed()) {
				onButton(player);
			} else {
				onButtonReleased(player);
			}
		});
		ModNetworking.receive(AwakeningSelectPayload.TYPE, (player, payload) -> onSelect(player, payload.slot()));
		ModNetworking.receive(AwakeningInputPayload.TYPE, (player, payload) ->
				onInput(player, payload.slot(), payload.button(), payload.pressed(), payload.clientKeys()));
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			for (ServerPlayer player : server.getPlayerList().getPlayers()) {
				tick(player);
			}
		});
		ServerPlayerEvents.JOIN.register(AbilityServer::sync);
		ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
			if (entity instanceof ServerPlayer player) {
				endRunning(player);
			}
		});
		ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) -> sync(newPlayer));
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> endRunning(handler.player));
	}

	// --- reads ------------------------------------------------------------------------------------

	/** The ability on the player's button right now (from their active heritage), or null. */
	public static @Nullable Ability currentAbility(ServerPlayer player) {
		Heritage heritage = HeritageServer.activeHeritage(player);
		return heritage == null ? null : heritage.ability().map(Abilities::get).orElse(null);
	}

	public static int stacks(ServerPlayer player, StackingAbility ability) {
		AbilityState state = player.getAttached(STATE);
		return state == null ? 0 : state.stacksOf(ability.id());
	}

	public static @Nullable AwakeningAbility awakening(ServerPlayer player) {
		AbilityState state = player.getAttached(STATE);
		return state == null ? null : state.awakening;
	}

	public static int selectedSlot(ServerPlayer player) {
		AbilityState state = player.getAttached(STATE);
		return state == null ? 0 : state.selected;
	}

	/** The skill in the selected slot while awakened, or null. */
	public static @Nullable AwakeningSkill selectedSkill(ServerPlayer player) {
		AbilityState state = player.getAttached(STATE);
		return state == null ? null : skillIn(player, state, state.selected);
	}

	/** Ticks until the ability or skill with this id can be used again. */
	public static long cooldownLeft(ServerPlayer player, Identifier id) {
		AbilityState state = player.getAttached(STATE);
		return state == null ? 0 : state.cooldownLeft(id, now(player));
	}

	private static long now(ServerPlayer player) {
		return player.level().getServer().overworld().getGameTime();
	}

	private static boolean canAct(ServerPlayer player) {
		return player.isAlive() && !player.isSpectator();
	}

	// --- the ability button -----------------------------------------------------------------------

	static void onButton(ServerPlayer player) {
		Ability ability = currentAbility(player);
		if (ability == null || !canAct(player)) {
			return;
		}
		AbilityState state = player.getAttachedOrCreate(STATE);
		if (state.holding != null) {
			state.holdReleased &= state.holding != ability; // pressed again before it was over
			return;
		}
		long now = now(player);
		if (ability instanceof AwakeningAbility awakening && state.awakening == awakening) {
			endAwakening(player);
			return;
		}
		long left = state.cooldownLeft(ability.id(), now);
		if (left > 0) {
			player.sendOverlayMessage(Component.translatable("ability.hearth_and_heritage.cooldown", ability.displayName(), seconds(left)));
			return;
		}
		switch (ability) {
			case InstantAbility instant -> {
				if (instant.activate(player)) {
					state.startCooldown(ability.id(), ability.cooldownTicks(), now);
				}
			}
			case HeldAbility held -> {
				if (!held.start(player)) {
					return;
				}
				state.holding = held;
				state.holdingTicks = 0;
				state.holdReleased = false;
			}
			case StackingAbility stacking -> {
				int old = state.stacksOf(stacking.id());
				int stacks = Math.min(stacking.maxStacks(), old + 1);
				state.stacks.put(stacking.id(), new AbilityState.Stacks(stacks, now + stacking.stackDurationTicks()));
				state.startCooldown(ability.id(), ability.cooldownTicks(), now);
				if (stacks != old) {
					stacking.onStacksChanged(player, old, stacks);
				}
				player.sendOverlayMessage(Component.translatable("ability.hearth_and_heritage.stacks", ability.displayName(), stacks, stacking.maxStacks()));
			}
			case AwakeningAbility awakening -> {
				endAwakening(player); // a different awakening (heritage just changed)
				Component whyNot = awakening.whyNot(player);
				if (whyNot != null) {
					player.sendOverlayMessage(whyNot);
					return;
				}
				state.awakening = awakening;
				state.awakenedAt = now;
				state.selected = awakening.firstSlot(player);
				state.held = null;
				awakening.onEnter(player);
			}
		}
		sync(player);
	}

	private static void onButtonReleased(ServerPlayer player) {
		AbilityState state = player.getAttached(STATE);
		if (state != null && state.holding != null) {
			state.holdReleased = true;
		}
	}

	private static void endHolding(ServerPlayer player, AbilityState state) {
		HeldAbility holding = state.holding;
		if (holding != null) {
			state.holding = null;
			state.startCooldown(holding.id(), holding.cooldownTicks(), now(player));
			holding.stop(player);
		}
	}

	/** Ends a held ability or an awakening, whichever is on. */
	private static void endRunning(ServerPlayer player) {
		AbilityState state = player.getAttached(STATE);
		if (state != null) {
			endHolding(player, state);
			endAwakening(player);
		}
	}

	private static String seconds(long ticks) {
		return String.format(java.util.Locale.ROOT, "%.1f", ticks / 20.0);
	}

	/** Ends the awakening if one is on: runs its exit hook and starts its cooldown. */
	public static void endAwakening(ServerPlayer player) {
		AbilityState state = player.getAttached(STATE);
		if (state == null || state.awakening == null) {
			return;
		}
		AwakeningAbility awakening = state.awakening;
		finishHeld(player, state, false);
		state.awakening = null;
		state.selected = 0;
		state.startCooldown(awakening.id(), awakening.cooldownTicks(), now(player));
		awakening.onExit(player);
		sync(player);
	}

	/** The active heritage changed: end what is running and drop every stack. */
	public static void onHeritageChanged(ServerPlayer player) {
		AbilityState state = player.getAttached(STATE);
		if (state == null) {
			return;
		}
		endRunning(player);
		clearStacks(player, state);
		sync(player);
	}

	private static void clearStacks(ServerPlayer player, AbilityState state) {
		for (Map.Entry<Identifier, AbilityState.Stacks> entry : List.copyOf(state.stacks.entrySet())) {
			state.stacks.remove(entry.getKey());
			if (Abilities.get(entry.getKey()) instanceof StackingAbility stacking) {
				stacking.onStacksChanged(player, entry.getValue().count(), 0);
			}
		}
	}

	// --- awakening inputs -------------------------------------------------------------------------

	static void onSelect(ServerPlayer player, int slot) {
		AbilityState state = player.getAttached(STATE);
		if (state == null || state.awakening == null || slot < 0 || slot >= state.awakening.slots(player).size() || slot == state.selected) {
			return;
		}
		finishHeld(player, state, false);
		state.selected = slot;
		sync(player);
	}

	private static @Nullable AwakeningSkill skillIn(ServerPlayer player, AbilityState state, int slot) {
		if (state.awakening == null) {
			return null;
		}
		List<Optional<AwakeningSkill>> slots = state.awakening.slots(player);
		return slot >= 0 && slot < slots.size() ? slots.get(slot).orElse(null) : null;
	}

	private static void fire(AbilityState state, AwakeningSkill skill, InputBinding binding, SkillUse use) {
		binding.action().accept(use);
		if (state.awakening != null) {
			state.awakening.onFired(use.player(), skill);
		}
	}

	static void onInput(ServerPlayer player, int slot, InputButton button, boolean pressed, int clientKeys) {
		AbilityState state = player.getAttached(STATE);
		if (state == null || state.awakening == null || slot != state.selected) {
			return;
		}
		long now = now(player);
		if (!pressed) {
			if (state.held != null && state.held.slot == slot && state.held.binding.button() == button) {
				finishHeld(player, state, true);
				sync(player);
			}
			return;
		}
		if (!canAct(player) || state.held != null) {
			return;
		}
		AwakeningSkill skill = skillIn(player, state, slot);
		if (skill == null) {
			return;
		}
		Optional<InputBinding> match = InputMatcher.match(skill.bindings(), button, new InputContext(player, clientKeys));
		if (match.isEmpty() || state.cooldownLeft(skill.cooldownId(match.get()), now) > 0) {
			return;
		}
		InputBinding binding = match.get();
		switch (binding.trigger()) {
			case InputTrigger.Tap tap -> {
				fire(state, skill, binding, new SkillUse(player, 0, 0));
				state.startCooldown(skill.cooldownId(binding), skill.cooldownTicks(binding), now);
			}
			case InputTrigger.Hold hold -> {
				AbilityState.HeldInput held = new AbilityState.HeldInput(slot, skill, binding, now);
				held.fired = 1;
				state.held = held;
				fire(state, skill, binding, new SkillUse(player, 0, 0));
			}
			case InputTrigger.Channel channel -> {
				if (!channel.action().start(player)) {
					return;
				}
				AbilityState.HeldInput held = new AbilityState.HeldInput(slot, skill, binding, now);
				held.fired = 1;
				state.held = held;
				fire(state, skill, binding, new SkillUse(player, 0, 0));
			}
			case InputTrigger.Charge charge -> state.held = new AbilityState.HeldInput(slot, skill, binding, now);
		}
		sync(player);
	}

	/**
	 * Ends a held hold, channel or charge. A charge fires here when {@code release} is true (the button was let
	 * go) and it charged long enough; when the hold is cut short for any other reason it just stops.
	 */
	private static void finishHeld(ServerPlayer player, AbilityState state, boolean release) {
		AbilityState.HeldInput held = state.held;
		if (held == null) {
			return;
		}
		state.held = null;
		long now = now(player);
		int heldTicks = (int) Math.min(Integer.MAX_VALUE, now - held.pressedAt);
		boolean fired = held.fired > 0;
		if (held.binding.trigger() instanceof InputTrigger.Channel channel) {
			channel.action().end(player, release);
		}
		if (release && held.binding.trigger() instanceof InputTrigger.Charge charge && heldTicks >= charge.minTicks() && canAct(player)
				&& skillIn(player, state, held.slot) == held.skill) {
			fire(state, held.skill, held.binding, new SkillUse(player, Math.min(heldTicks, charge.maxTicks()), charge.maxTicks()));
			fired = true;
		}
		if (fired) {
			state.startCooldown(held.skill.cooldownId(held.binding), held.skill.cooldownTicks(held.binding), now);
		}
	}

	// --- ticking ----------------------------------------------------------------------------------

	private static void tick(ServerPlayer player) {
		AbilityState state = player.getAttached(STATE);
		if (state == null) {
			return;
		}
		long now = now(player);
		boolean changed = tickStacks(player, state, now);
		if (state.holding != null && (state.holdReleased && state.holdingTicks >= state.holding.minTicks()
				|| !canAct(player) || !state.holding.tick(player, state.holdingTicks++))) {
			endHolding(player, state);
		}
		AwakeningAbility awakening = state.awakening;
		if (awakening != null) {
			int awakenedTicks = (int) (now - state.awakenedAt);
			if (awakening.maxDurationTicks() > 0 && awakenedTicks >= awakening.maxDurationTicks()) {
				endAwakening(player);
				return;
			}
			awakening.tick(player, awakenedTicks);
			if (state.awakening == null) {
				return; // it ended itself
			}
			if (state.selected >= awakening.slots(player).size()) {
				state.selected = awakening.firstSlot(player);
				changed = true;
			}
			changed |= tickHeld(player, state, now);
		}
		if (now % 200 == 0) {
			state.pruneCooldowns(now);
		}
		if (changed) {
			sync(player);
		}
	}

	private static boolean tickStacks(ServerPlayer player, AbilityState state, long now) {
		boolean changed = false;
		for (Map.Entry<Identifier, AbilityState.Stacks> entry : List.copyOf(state.stacks.entrySet())) {
			Ability ability = Abilities.get(entry.getKey());
			AbilityState.Stacks stacks = entry.getValue();
			if (!(ability instanceof StackingAbility stacking)) {
				state.stacks.remove(entry.getKey()); // an ability that no longer exists
				continue;
			}
			if (now >= stacks.expiresAt()) {
				int left = stacking.decay() == StackingAbility.Decay.ONE_AT_A_TIME ? stacks.count() - 1 : 0;
				if (left > 0) {
					state.stacks.put(entry.getKey(), new AbilityState.Stacks(left, now + stacking.stackDurationTicks()));
				} else {
					state.stacks.remove(entry.getKey());
				}
				stacking.onStacksChanged(player, stacks.count(), Math.max(0, left));
				changed = true;
				if (left <= 0) {
					continue;
				}
			}
			stacking.tick(player, state.stacksOf(entry.getKey()));
		}
		return changed;
	}

	private static boolean tickHeld(ServerPlayer player, AbilityState state, long now) {
		AbilityState.HeldInput held = state.held;
		if (held == null) {
			return false;
		}
		if (!canAct(player) || skillIn(player, state, held.slot) != held.skill) {
			finishHeld(player, state, false); // cannot act, or the skill left its slot
			return true;
		}
		if (held.binding.trigger() instanceof InputTrigger.Channel channel) {
			int ticks = (int) (now - held.pressedAt);
			if (!channel.action().tick(player, ticks)) {
				finishHeld(player, state, false);
				return true;
			}
			if (ticks >= held.fired * CHANNEL_USE_TICKS) {
				held.fired++; // keeps counting as use for as long as it is held
				fire(state, held.skill, held.binding, new SkillUse(player, ticks, 0));
			}
			return false;
		}
		if (!(held.binding.trigger() instanceof InputTrigger.Hold hold)) {
			return false;
		}
		int heldTicks = (int) (now - held.pressedAt);
		if (hold.maxTicks() > 0 && heldTicks >= hold.maxTicks()) {
			finishHeld(player, state, false);
			return true;
		}
		if (heldTicks >= held.fired * hold.intervalTicks()) {
			held.fired++;
			fire(state, held.skill, held.binding, new SkillUse(player, heldTicks, 0));
		}
		return false;
	}

	// --- sync -------------------------------------------------------------------------------------

	public static void sync(ServerPlayer player) {
		AbilityState state = player.getAttached(STATE);
		Ability ability = currentAbility(player);
		long now = now(player);
		List<Integer> skillCooldowns = new ArrayList<>();
		if (ability != null && state != null && state.awakening != null) {
			for (Optional<AwakeningSkill> slot : state.awakening.slots(player)) {
				skillCooldowns.add(slot.map(skill -> (int) skill.longestCooldown(id -> state.cooldownLeft(id, now))).orElse(0));
			}
		}
		boolean awakened = state != null && state.awakening != null;
		ModNetworking.send(player, new AbilityStatePayload(Optional.ofNullable(ability).map(Ability::id), awakened, awakened ? state.selected : 0, skillCooldowns));
	}

	// --- development-only test hooks --------------------------------------------------------------

	public static void pressButtonForTest(ServerPlayer player) {
		HearthAndHeritage.requireDevelopment();
		onButton(player);
	}

	public static void releaseButtonForTest(ServerPlayer player) {
		HearthAndHeritage.requireDevelopment();
		onButtonReleased(player);
	}

	public static void selectForTest(ServerPlayer player, int slot) {
		HearthAndHeritage.requireDevelopment();
		onSelect(player, slot);
	}

	public static void inputForTest(ServerPlayer player, int slot, InputButton button, boolean pressed, int clientKeys) {
		HearthAndHeritage.requireDevelopment();
		onInput(player, slot, button, pressed, clientKeys);
	}
}
