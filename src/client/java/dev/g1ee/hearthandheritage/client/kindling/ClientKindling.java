package dev.g1ee.hearthandheritage.client.kindling;

import dev.g1ee.hearthandheritage.client.ClientNet;
import dev.g1ee.hearthandheritage.client.ability.ClientAbilities;
import dev.g1ee.hearthandheritage.client.gui.HeritagePanelHost;
import dev.g1ee.hearthandheritage.client.heritage.ClientHeritage;
import dev.g1ee.hearthandheritage.client.heritage.HeritageHudButton;
import dev.g1ee.hearthandheritage.kindling.Artifact;
import dev.g1ee.hearthandheritage.kindling.Artifacts;
import dev.g1ee.hearthandheritage.kindling.Kindling;
import dev.g1ee.hearthandheritage.network.KindlingRevertPayload;
import dev.g1ee.hearthandheritage.network.KindlingSyncPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/** The local player's attunement as the server last synced it, and the revert button. */
public final class ClientKindling {
	private static final KindlingSyncPayload NONE = new KindlingSyncPayload(Optional.empty(), Map.of());

	private static KindlingSyncPayload state = NONE;
	/** The revert button was pressed once and is asking to be sure. */
	private static boolean confirmingRevert;

	private ClientKindling() {
	}

	public static void init() {
		Kindling.setClientView(new Kindling.ClientView() {
			@Override
			public boolean isActive(Player player) {
				return player == Minecraft.getInstance().player && ClientHeritage.active() == Kindling.HERITAGE;
			}

			@Override
			public Optional<Identifier> attuned() {
				return state.attuned();
			}

			@Override
			public int selectedSlot() {
				return ClientAbilities.awakening() == Kindling.AWAKENING ? ClientAbilities.selectedSlot() : -1;
			}
		});
		ClientPlayNetworking.registerGlobalReceiver(KindlingSyncPayload.TYPE, (payload, context) -> apply(payload));
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
			state = NONE;
			confirmingRevert = false;
		});
	}

	private static void apply(KindlingSyncPayload payload) {
		boolean evolvedOrReverted = !state.attuned().equals(payload.attuned());
		state = payload;
		if (evolvedOrReverted) {
			confirmingRevert = false;
			ClientHeritage.rebuild();
			if (Minecraft.getInstance().screen instanceof HeritagePanelHost host) {
				host.hearthAndHeritage$relayout();
			}
		}
	}

	public static boolean isHearth() {
		return state.attuned().isPresent();
	}

	public static Optional<Artifact> attuned() {
		return state.attuned().map(Artifacts::get);
	}

	/** From 0 to 1. */
	public static float progress(Artifact artifact) {
		return state.progress().getOrDefault(artifact.id(), 0.0F);
	}

	public static Component attunedName() {
		return attuned().map(artifact -> artifact.item().getDefaultInstance().getHoverName()).orElse(Component.literal("?"));
	}

	// --- the revert button ------------------------------------------------------------------------

	private static void setConfirming(boolean confirming) {
		confirmingRevert = confirming;
		ClientHeritage.rebuild();
	}

	/** Forgets a half-made choice, so the inventory never opens on the confirm button. */
	public static void cancelRevert() {
		if (confirmingRevert) {
			setConfirming(false);
		}
	}

	public static boolean isConfirmingRevert() {
		return confirmingRevert;
	}

	/** "Reset attunement", which turns into a cancel and a confirm button when pressed. */
	public static List<HeritageHudButton> buttons() {
		if (!isHearth()) {
			return List.of();
		}
		if (!confirmingRevert) {
			return List.of(new HeritageHudButton(
					Component.translatable("gui.hearth_and_heritage.kindling.revert"),
					Component.translatable("gui.hearth_and_heritage.kindling.revert.tooltip", Kindling.displayName(false)), () -> setConfirming(true)));
		}
		return List.of(
				// Cancel takes the revert button's place, so a double-click does not confirm.
				new HeritageHudButton(CommonComponents.GUI_CANCEL, null, () -> setConfirming(false)),
				new HeritageHudButton(Component.translatable("gui.hearth_and_heritage.kindling.revert.confirm"),
						Component.translatable("gui.hearth_and_heritage.kindling.revert.confirm.tooltip", attunedName()), () -> {
							setConfirming(false);
							ClientNet.send(KindlingRevertPayload.INSTANCE);
						}));
	}
}
