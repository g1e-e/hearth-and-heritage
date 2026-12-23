package dev.g1ee.hearthandheritage.client.ability;

import com.mojang.blaze3d.platform.InputConstants;
import dev.g1ee.hearthandheritage.HearthAndHeritage;
import dev.g1ee.hearthandheritage.ability.Abilities;
import dev.g1ee.hearthandheritage.ability.Ability;
import dev.g1ee.hearthandheritage.ability.AwakeningAbility;
import dev.g1ee.hearthandheritage.ability.AwakeningSkill;
import dev.g1ee.hearthandheritage.ability.input.ClientKey;
import dev.g1ee.hearthandheritage.ability.input.InputBinding;
import dev.g1ee.hearthandheritage.ability.input.InputButton;
import dev.g1ee.hearthandheritage.ability.input.InputContext;
import dev.g1ee.hearthandheritage.ability.input.InputMatcher;
import dev.g1ee.hearthandheritage.ability.input.InputTrigger;
import dev.g1ee.hearthandheritage.client.ClientNet;
import dev.g1ee.hearthandheritage.client.gui.HeritagePanelHost;
import dev.g1ee.hearthandheritage.network.AbilityButtonPayload;
import dev.g1ee.hearthandheritage.network.AbilityStatePayload;
import dev.g1ee.hearthandheritage.network.AwakeningInputPayload;
import dev.g1ee.hearthandheritage.network.AwakeningScrollPayload;
import dev.g1ee.hearthandheritage.network.AwakeningSelectPayload;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.event.client.player.ClientHotbarScrollEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import org.jspecify.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Client side of abilities: the ability key, the local mirror of the server's ability state, the
 * awakening hotbar selection, and taking over clicks that an awakening skill is bound to.
 * The server stays authoritative; this only decides what to send and what to draw.
 */
public final class ClientAbilities {
	public static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(HearthAndHeritage.id("hearth_and_heritage"));

	private static @Nullable KeyMapping abilityKey;
	private static @Nullable Ability ability;
	private static int cooldown;
	private static int stacks;
	private static @Nullable AwakeningAbility awakening;
	private static int selected;
	/** The last selected slot that is not the separate one, counted without it. */
	private static int barSlot;
	private static int[] skillCooldowns = new int[0];
	/** What each running cooldown started at, for drawing how much of it is left. */
	private static int[] skillCooldownTotals = new int[0];

	/** Clicks taken over from vanilla until released, with the binding they matched and when they were pressed. */
	private static final Map<InputButton, Held> CAPTURED = new EnumMap<>(InputButton.class);
	private static boolean useWasDown;
	private static long clientTicks;

	private record Held(int slot, InputBinding binding, long pressedAt) {
	}

	private ClientAbilities() {
	}

	public static void init() {
		abilityKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.hearth_and_heritage.ability", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_G, CATEGORY));
		ClientPlayNetworking.registerGlobalReceiver(AbilityStatePayload.TYPE, (payload, context) -> apply(payload));
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> reset());
		ClientTickEvents.END_CLIENT_TICK.register(ClientAbilities::tick);
		ClientHotbarScrollEvents.ALLOW.register((inventory, currentSlot, newSlot, x, y) -> {
			AwakeningAbility current = awakening;
			if (current == null) {
				return true;
			}
			int delta = newSlot - currentSlot;
			if (delta > 4) {
				delta -= 9;
			} else if (delta < -4) {
				delta += 9;
			}
			if (delta != 0 && isChannelling()) {
				ClientNet.send(new AwakeningScrollPayload(delta < 0)); // scrolling up goes to a lower slot
			} else if (delta != 0) {
				LocalPlayer player = Minecraft.getInstance().player;
				int slots = player == null ? 0 : barSlots(current, player);
				if (slots > 0) {
					select(current.firstSlot(player) + Math.floorMod(barSlot + Integer.signum(delta), slots));
				}
			}
			return false; // the vanilla hotbar selection stays put while awakened
		});
		HudElementRegistry.attachElementAfter(VanillaHudElements.HOTBAR, HearthAndHeritage.id("awakening_hotbar"), AwakeningHud::extract);
	}

	// --- state ------------------------------------------------------------------------------------

	private static void apply(AbilityStatePayload payload) {
		boolean wasAwakened = awakening != null;
		ability = payload.ability().map(Abilities::get).orElse(null);
		cooldown = payload.cooldown();
		stacks = payload.stacks();
		awakening = payload.awakened() && ability instanceof AwakeningAbility a ? a : null;
		selected = awakening == null ? 0 : Math.max(0, payload.selected());
		if (awakening == null) {
			barSlot = 0;
		} else {
			rememberBarSlot(awakening, Minecraft.getInstance().player);
		}
		List<Integer> cooldowns = payload.skillCooldowns();
		int[] before = skillCooldowns;
		int[] totalsBefore = skillCooldownTotals;
		skillCooldowns = new int[cooldowns.size()];
		skillCooldownTotals = new int[cooldowns.size()];
		for (int i = 0; i < skillCooldowns.length; i++) {
			skillCooldowns[i] = cooldowns.get(i);
			// More than was left (plus a little lag) means a new cooldown started.
			boolean running = before.length == skillCooldowns.length && skillCooldowns[i] <= before[i] + 2;
			skillCooldownTotals[i] = running ? Math.max(totalsBefore[i], skillCooldowns[i]) : skillCooldowns[i];
		}
		if (awakening == null) {
			CAPTURED.clear();
		}
		if (wasAwakened != (awakening != null) && Minecraft.getInstance().screen instanceof HeritagePanelHost host) {
			host.hearthAndHeritage$relayout(); // the hotbar's space on the right appears or goes
		}
	}

	private static void reset() {
		ability = null;
		cooldown = 0;
		stacks = 0;
		awakening = null;
		selected = 0;
		barSlot = 0;
		skillCooldowns = new int[0];
		skillCooldownTotals = new int[0];
		CAPTURED.clear();
	}

	private static void tick(Minecraft minecraft) {
		clientTicks++;
		KeyMapping key = abilityKey;
		while (key != null && key.consumeClick()) {
			if (minecraft.player != null) {
				ClientNet.send(AbilityButtonPayload.INSTANCE);
			}
		}
		if (cooldown > 0) {
			cooldown--;
		}
		for (int i = 0; i < skillCooldowns.length; i++) {
			if (skillCooldowns[i] > 0) {
				skillCooldowns[i]--;
			}
		}
		releaseIfUp(InputButton.ATTACK, minecraft.options.keyAttack.isDown());
		releaseIfUp(InputButton.USE, minecraft.options.keyUse.isDown());
		useWasDown = minecraft.options.keyUse.isDown();
	}

	private static void releaseIfUp(InputButton button, boolean down) {
		Held held = CAPTURED.get(button);
		if (held != null && !down) {
			CAPTURED.remove(button);
			ClientNet.send(new AwakeningInputPayload(held.slot(), button, false, 0));
		}
	}

	/** How many slots there are besides the separate one. */
	private static int barSlots(AwakeningAbility current, LocalPlayer player) {
		return current.slots(player).size() - current.firstSlot(player);
	}

	private static void rememberBarSlot(AwakeningAbility current, @Nullable LocalPlayer player) {
		if (player != null && selected >= current.firstSlot(player)) {
			barSlot = selected - current.firstSlot(player);
		}
	}

	/**
	 * Called before vanilla handles key presses in the world. While awakened, the hotbar number keys
	 * select the awakening's slots (keys past its last slot stay vanilla), and the swap-offhand key
	 * selects the separate slot or, when it is selected, goes back to the slot before it.
	 */
	public static void handleSelectKeys(Minecraft minecraft) {
		AwakeningAbility current = awakening;
		LocalPlayer player = minecraft.player;
		if (current == null || player == null || player.isSpectator()) {
			return;
		}
		int first = current.firstSlot(player);
		if (first > 0) {
			while (minecraft.options.keySwapOffhand.consumeClick()) {
				select(selected < first ? first + Math.clamp(barSlot, 0, Math.max(0, barSlots(current, player) - 1)) : 0);
			}
		}
		if (player.hasInfiniteMaterials() && (minecraft.options.keySaveHotbarActivator.isDown() || minecraft.options.keyLoadHotbarActivator.isDown())) {
			return; // creative's save and load toolbar keys
		}
		int keys = Math.min(barSlots(current, player), minecraft.options.keyHotbarSlots.length);
		for (int i = 0; i < keys; i++) {
			while (minecraft.options.keyHotbarSlots[i].consumeClick()) {
				select(first + i);
			}
		}
	}

	private static boolean isChannelling() {
		return CAPTURED.values().stream().anyMatch(held -> held.binding().trigger() instanceof InputTrigger.Channel);
	}

	private static void select(int slot) {
		if (slot == selected) {
			return;
		}
		for (Map.Entry<InputButton, Held> entry : CAPTURED.entrySet()) {
			ClientNet.send(new AwakeningInputPayload(entry.getValue().slot(), entry.getKey(), false, 0));
		}
		CAPTURED.clear();
		selected = slot;
		if (awakening != null) {
			rememberBarSlot(awakening, Minecraft.getInstance().player);
		}
		ClientNet.send(new AwakeningSelectPayload(slot));
	}

	// --- clicks (called from MinecraftMixin) ------------------------------------------------------

	/** Whether vanilla should skip this button because an awakening skill has it until it is released. */
	public static boolean isCaptured(InputButton button) {
		return CAPTURED.containsKey(button);
	}

	/**
	 * A fresh press of the attack or use key. Returns true when the selected awakening skill has a
	 * binding for it right now: the click is then sent to the server and vanilla does nothing with it.
	 */
	public static boolean onPress(InputButton button) {
		if (CAPTURED.containsKey(button)) {
			return true;
		}
		Minecraft minecraft = Minecraft.getInstance();
		LocalPlayer player = minecraft.player;
		AwakeningAbility current = awakening;
		if (current == null || player == null || player.isSpectator() || minecraft.screen != null) {
			return false;
		}
		// The use key repeats while held; only a new press counts.
		if (button == InputButton.USE && useWasDown) {
			return false;
		}
		int keys = minecraft.options.keyJump.isDown() ? ClientKey.JUMP.bit() : 0;
		List<Optional<AwakeningSkill>> slots = current.slots(player);
		AwakeningSkill skill = selected < slots.size() ? slots.get(selected).orElse(null) : null;
		if (skill == null) {
			return false; // an empty slot: the click stays vanilla
		}
		Optional<InputBinding> match = InputMatcher.match(skill.bindings(), button, new InputContext(player, keys));
		if (match.isEmpty()) {
			return false;
		}
		CAPTURED.put(button, new Held(selected, match.get(), clientTicks));
		// The slot shows its longest cooldown; a binding with its own may be ready anyway, so the server decides.
		if (match.get().cooldown().isPresent() || skillCooldown(selected) == 0) {
			ClientNet.send(new AwakeningInputPayload(selected, button, true, keys));
		}
		return true;
	}

	// --- reads for the HUD ------------------------------------------------------------------------

	public static @Nullable KeyMapping abilityKey() {
		return abilityKey;
	}

	public static @Nullable AwakeningAbility awakening() {
		return awakening;
	}

	public static int selectedSlot() {
		return selected;
	}

	public static @Nullable Ability ability() {
		return ability;
	}

	public static int cooldown() {
		return cooldown;
	}

	public static int stacks() {
		return stacks;
	}

	public static int skillCooldown(int slot) {
		return slot < skillCooldowns.length ? skillCooldowns[slot] : 0;
	}

	/** How much of the slot's running cooldown is left, from 1 down to 0. */
	public static float skillCooldownFraction(int slot) {
		int left = skillCooldown(slot);
		return left <= 0 ? 0.0F : Math.min(1.0F, (float) left / Math.max(1, skillCooldownTotals[slot]));
	}

	/** How full the charge being held on this slot is (0 to 1), or -1 when none is being held. */
	public static float chargeProgress(int slot) {
		for (Held held : CAPTURED.values()) {
			if (held.slot() == slot && held.binding().trigger() instanceof InputTrigger.Charge charge) {
				return Math.min(1.0F, (float) (clientTicks - held.pressedAt()) / charge.maxTicks());
			}
		}
		return -1.0F;
	}
}
