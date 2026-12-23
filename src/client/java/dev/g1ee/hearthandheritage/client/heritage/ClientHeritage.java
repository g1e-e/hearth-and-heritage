package dev.g1ee.hearthandheritage.client.heritage;

import dev.g1ee.hearthandheritage.ability.Abilities;
import dev.g1ee.hearthandheritage.ability.Ability;
import dev.g1ee.hearthandheritage.client.ClientNet;
import dev.g1ee.hearthandheritage.client.gui.HeritagePanelHost;
import dev.g1ee.hearthandheritage.client.kindling.ClientKindling;
import dev.g1ee.hearthandheritage.heritage.Heritage;
import dev.g1ee.hearthandheritage.heritage.HeritageTier;
import dev.g1ee.hearthandheritage.heritage.Heritages;
import dev.g1ee.hearthandheritage.kindling.Kindling;
import dev.g1ee.hearthandheritage.network.HeritageChoosePayload;
import dev.g1ee.hearthandheritage.network.HeritageSyncPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** The local player's heritage as the server last synced it, and what the heritage panel shows for it. */
public final class ClientHeritage {
	private static @Nullable HeritageSyncPayload last;

	private ClientHeritage() {
	}

	public static void init() {
		ClientPlayNetworking.registerGlobalReceiver(HeritageSyncPayload.TYPE, (payload, context) -> apply(payload));
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
			last = null;
			ClientHeritageHud.clear();
		});
	}

	/** The heritage whose abilities the local player uses: the operator's pick, or their own. */
	public static @Nullable Heritage active() {
		if (last == null) {
			return null;
		}
		Identifier own = last.heritage().orElse(null);
		return Heritages.get(Heritages.OPERATOR.id().equals(own) ? last.chosen().orElse(null) : own);
	}

	/** Makes the panel's contents again from the last sync, for when something else they show changed. */
	public static void rebuild() {
		if (last == null) {
			return;
		}
		Identifier heritage = last.heritage().orElse(null);
		Identifier chosen = Heritages.OPERATOR.id().equals(heritage) ? last.chosen().orElse(null) : null;
		ClientHeritageHud.set(hudData(heritage, last.tier().orElse(null), chosen));
	}

	private static void apply(HeritageSyncPayload payload) {
		last = payload;
		rebuild();
		if (Minecraft.getInstance().screen instanceof HeritagePanelHost host) {
			host.hearthAndHeritage$relayout();
		}
	}

	private static @Nullable HeritageHudData hudData(@Nullable Identifier heritageId, @Nullable Integer tierNumber, @Nullable Identifier chosen) {
		Heritage heritage = Heritages.get(heritageId);
		if (heritage == null) {
			return null;
		}
		if (heritage == Kindling.HERITAGE) {
			return new HeritageHudData(Kindling.displayName(ClientKindling.isHearth()), tierFromNumber(tierNumber), null, ClientKindling.buttons(), true);
		}
		if (heritage != Heritages.OPERATOR) {
			return new HeritageHudData(heritage.displayName(), tierFromNumber(tierNumber), abilityLine(heritage), List.of());
		}
		Heritage picked = Heritages.get(chosen);
		if (picked == null) {
			// The Operator heritage menu: every heritage an operator can pick, one button each (paged).
			List<HeritageHudButton> choices = new ArrayList<>();
			Minecraft minecraft = Minecraft.getInstance();
			for (Heritage option : minecraft.player == null ? List.<Heritage>of() : Heritages.choosableBy(minecraft.player.getUUID())) {
				choices.add(HeritageHudButton.action(option.displayName(),
						Component.translatable("gui.hearth_and_heritage.choose_heritage.tooltip", option.displayName()),
						() -> ClientNet.send(new HeritageChoosePayload(Optional.of(option.id())))));
			}
			return new HeritageHudData(heritage.displayName(), Heritages.OPERATOR_TIER, choices);
		}
		// Using a picked heritage: its own name and tier line, an "Operator [Ascended]" line, and a way back.
		Component subtitle = Component.translatable("gui.hearth_and_heritage.operator_subtitle", Heritages.OPERATOR_TIER.displayName());
		HeritageHudButton change = HeritageHudButton.action(Component.translatable("gui.hearth_and_heritage.change_heritage"),
				Component.translatable("gui.hearth_and_heritage.change_heritage.tooltip"),
				() -> ClientNet.send(new HeritageChoosePayload(Optional.empty())));
		if (picked == Kindling.HERITAGE) {
			List<HeritageHudButton> buttons = new ArrayList<>(ClientKindling.buttons());
			if (!ClientKindling.isConfirmingRevert()) {
				buttons.add(change);
			}
			return new HeritageHudData(Kindling.displayName(ClientKindling.isHearth()), null, subtitle, buttons, true);
		}
		return new HeritageHudData(picked.displayName(), null, subtitle, List.of(change));
	}

	/** The heritage's ability name, shown under its tier, or null when it has none. */
	private static @Nullable Component abilityLine(Heritage heritage) {
		Ability ability = heritage.ability().map(Abilities::get).orElse(null);
		return ability == null ? null : ability.displayName();
	}

	private static @Nullable HeritageTier tierFromNumber(@Nullable Integer number) {
		if (number != null) {
			for (HeritageTier tier : HeritageTier.values()) {
				if (tier.number() == number) {
					return tier;
				}
			}
		}
		return null;
	}
}
