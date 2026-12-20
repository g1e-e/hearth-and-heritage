package dev.g1ee.hearthandheritage.client.artifice;

import com.mojang.blaze3d.platform.InputConstants;
import dev.g1ee.hearthandheritage.HearthAndHeritage;
import dev.g1ee.hearthandheritage.client.gui.HeritagePanelHost;
import dev.g1ee.hearthandheritage.client.heritage.ClientHeritageHud;
import dev.g1ee.hearthandheritage.client.heritage.HeritageHudData;
import dev.g1ee.hearthandheritage.heritage.Heritage;
import dev.g1ee.hearthandheritage.heritage.HeritageTier;
import dev.g1ee.hearthandheritage.heritage.Heritages;
import dev.g1ee.hearthandheritage.heritage.artifice.Artifice;
import dev.g1ee.hearthandheritage.heritage.artifice.ArtificeClientBridge;
import dev.g1ee.hearthandheritage.heritage.artifice.ArtificeSlot;
import dev.g1ee.hearthandheritage.network.ArtificeSelectPayload;
import dev.g1ee.hearthandheritage.network.ArtificeTogglePayload;
import dev.g1ee.hearthandheritage.network.HeritageChoosePayload;
import dev.g1ee.hearthandheritage.network.HeritageSyncPayload;
import dev.g1ee.hearthandheritage.client.heritage.HeritageHudButton;
import dev.g1ee.hearthandheritage.client.platform.ClientNet;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.event.client.player.ClientHotbarScrollEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Client mirror of the local player's heritage and Artifice state (what the server synced), the
 * Activate Ability key, Artifice slot selection, and the Artifice HUD registration. The server is
 * authoritative: this only predicts and displays.
 */
public final class ClientArtifice implements ArtificeClientBridge {
	private static final ClientArtifice INSTANCE = new ClientArtifice();
	public static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(HearthAndHeritage.id("hearth_and_heritage"));

	private static @Nullable KeyMapping activateAbility;
	private static @Nullable Identifier heritageId;
	private static @Nullable Integer tier;
	/** Operator's heritage-menu choice (null when not an operator or nothing chosen). */
	private static @Nullable Identifier chosenId;
	private static boolean artifice;
	private static boolean active;
	private static int selected;
	private static final ItemStack[] ITEMS = new ItemStack[ArtificeSlot.COUNT];

	static {
		Arrays.fill(ITEMS, ItemStack.EMPTY);
	}

	private ClientArtifice() {
	}

	public static void init() {
		Artifice.registerClientBridge(INSTANCE);
		activateAbility = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.hearth_and_heritage.activate_ability", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_G, CATEGORY));

		ClientNet.receiver(HeritageSyncPayload.TYPE, ClientArtifice::apply);
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> reset());
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			KeyMapping key = activateAbility;
			while (key != null && key.consumeClick()) {
				onActivateAbility();
			}
		});
		ClientHotbarScrollEvents.ALLOW.register((inventory, currentSlot, newSlot, x, y) -> {
			if (!artifice || !active) {
				return true;
			}
			int delta = newSlot - currentSlot;
			if (delta > 4) {
				delta -= 9;
			} else if (delta < -4) {
				delta += 9;
			}
			if (delta != 0) {
				select(Math.floorMod(selected + Integer.signum(delta), ArtificeSlot.COUNT));
			}
			return false; // the vanilla hotbar selection stays put
		});
		HudElementRegistry.attachElementAfter(VanillaHudElements.HOTBAR, HearthAndHeritage.id("artifice_hotbar"), ArtificeHud::extract);
	}

	// --- state ---------------------------------------------------------------------------------

	private static void apply(HeritageSyncPayload payload) {
		Identifier newHeritage = payload.heritage().orElse(null);
		Integer newTier = payload.tier().orElse(null);
		boolean operator = Heritages.OPERATOR.id().equals(newHeritage);
		Identifier newChosen = operator ? payload.chosen().orElse(null) : null;
		boolean heritageChanged = !Objects.equals(newHeritage, heritageId) || !Objects.equals(newTier, tier)
				|| !Objects.equals(newChosen, chosenId) || ClientHeritageHud.get() == null && newHeritage != null;
		heritageId = newHeritage;
		tier = newTier;
		chosenId = newChosen;
		// The heritage whose abilities are in use: the operator's choice, or the player's own heritage.
		Identifier effective = operator ? newChosen : newHeritage;
		artifice = Heritages.ARTIFICE.id().equals(effective);
		active = artifice && payload.artificeActive();
		selected = Math.floorMod(payload.artificeSelected(), ArtificeSlot.COUNT);
		List<ItemStack> items = payload.artificeItems();
		for (int i = 0; i < ITEMS.length; i++) {
			ITEMS[i] = artifice && i < items.size() ? items.get(i) : ItemStack.EMPTY;
		}
		if (heritageChanged) {
			ClientHeritageHud.set(hudData(newHeritage, newTier, newChosen));
		}
		// Owner / Artifice-active changes can add or drop the inventory Artifice panel and the HUD reserve.
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft.screen instanceof HeritagePanelHost host) {
			host.hearthAndHeritage$relayout();
		}
	}

	/** What the heritage panel shows for the synced state. */
	private static @Nullable HeritageHudData hudData(@Nullable Identifier heritageId, @Nullable Integer tierNumber, @Nullable Identifier chosen) {
		Heritage heritage = Heritages.get(heritageId);
		if (heritage == null) {
			return null;
		}
		if (heritage != Heritages.OPERATOR) {
			return new HeritageHudData(heritage.displayName(), tierFromNumber(tierNumber), List.of());
		}
		Heritage picked = Heritages.get(chosen);
		if (picked == null) {
			// The Operator heritage menu: every heritage an operator can choose, one button each (paged).
			List<HeritageHudButton> choices = new ArrayList<>();
			for (Heritage option : Heritages.choosableByOperators()) {
				choices.add(HeritageHudButton.action(option.displayName(),
						Component.translatable("gui.hearth_and_heritage.choose_heritage.tooltip", option.displayName()),
						() -> ClientNet.send(new HeritageChoosePayload(Optional.of(option.id())))));
			}
			return new HeritageHudData(heritage.displayName(), Heritages.OPERATOR_TIER, choices);
		}
		// Using a chosen heritage: that heritage's own panel (its own tier line, which is unknown for
		// every heritage so far), an "Operator [Ascended]" line, and a button back to the chooser.
		Component subtitle = Component.translatable("gui.hearth_and_heritage.operator_subtitle", Heritages.OPERATOR_TIER.displayName());
		HeritageHudButton change = HeritageHudButton.action(Component.translatable("gui.hearth_and_heritage.change_heritage"),
				Component.translatable("gui.hearth_and_heritage.change_heritage.tooltip"),
				() -> ClientNet.send(new HeritageChoosePayload(Optional.empty())));
		return new HeritageHudData(picked.displayName(), null, subtitle, List.of(change));
	}

	private static @Nullable HeritageTier tierFromNumber(@Nullable Integer number) {
		if (number == null) {
			return null;
		}
		for (HeritageTier value : HeritageTier.values()) {
			if (value.number() == number) {
				return value;
			}
		}
		return null;
	}

	private static void reset() {
		heritageId = null;
		tier = null;
		chosenId = null;
		artifice = false;
		active = false;
		selected = 0;
		Arrays.fill(ITEMS, ItemStack.EMPTY);
		ClientHeritageHud.clear();
	}

	@Override
	public ItemStack peekItemOrbiter() {
		Minecraft minecraft = Minecraft.getInstance();
		return minecraft.player == null ? ItemStack.EMPTY : ClientBeaconOrbits.firstItemOrbiter(minecraft.player.getId());
	}

	public static boolean isLocalOwner() {
		return artifice;
	}

	public static boolean isActive() {
		return artifice && active;
	}

	public static int selectedSlot() {
		return selected;
	}

	public static ItemStack displayStack(int slot) {
		return ITEMS[slot];
	}

	// --- input ---------------------------------------------------------------------------------

	private static void onActivateAbility() {
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft.player == null || !artifice) {
			return;
		}
		active = !active;
		if (minecraft.player.isUsingItem()) {
			minecraft.player.stopUsingItem();
		}
		minecraft.player.resetAttackStrengthTicker();
		ClientNet.send(new ArtificeTogglePayload(active));
	}

	/** Hotbar number keys while Artifice is on: 1..COUNT pick an Artifice slot; any leftover keys do nothing. */
	public static boolean handleHotbarKey(int index) {
		if (!artifice || !active) {
			return false;
		}
		if (index >= 0 && index < ArtificeSlot.COUNT) {
			select(index);
		}
		return true;
	}

	private static void select(int slot) {
		if (slot == selected) {
			return;
		}
		selected = slot;
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft.player != null) {
			minecraft.player.resetAttackStrengthTicker();
		}
		ClientNet.send(new ArtificeSelectPayload(slot));
	}

	// --- ArtificeClientBridge ------------------------------------------------------------------

	@Override
	public boolean isLocalArtifice(Player player) {
		return artifice && player == Minecraft.getInstance().player;
	}

	@Override
	public boolean active() {
		return active;
	}

	@Override
	public int selected() {
		return selected;
	}

	@Override
	public ItemStack stack(int slot) {
		return ITEMS[slot];
	}

	@Override
	public void setStack(int slot, ItemStack stack) {
		ITEMS[slot] = stack == null ? ItemStack.EMPTY : stack;
	}

	@Override
	public boolean slotsVisible(Player player) {
		// Shown whenever the owner has the survival inventory open, even if the heritage panel is closed.
		return this.isLocalArtifice(player) && Minecraft.getInstance().screen instanceof HeritagePanelHost;
	}

	static Component keyName() {
		return activateAbility == null ? Component.empty() : activateAbility.getTranslatedKeyMessage();
	}
}
