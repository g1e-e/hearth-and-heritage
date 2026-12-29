package dev.g1ee.hearthandheritage.client.heritage;

import dev.g1ee.hearthandheritage.ability.Abilities;
import dev.g1ee.hearthandheritage.ability.Ability;
import dev.g1ee.hearthandheritage.client.ember.ClientEmber;
import dev.g1ee.hearthandheritage.client.gui.HeritagePanelHost;
import dev.g1ee.hearthandheritage.client.kindling.ClientKindling;
import dev.g1ee.hearthandheritage.ember.Ember;
import dev.g1ee.hearthandheritage.heritage.Heritage;
import dev.g1ee.hearthandheritage.heritage.Heritages;
import dev.g1ee.hearthandheritage.kindling.Kindling;
import dev.g1ee.hearthandheritage.network.HeritageSyncPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

import java.util.List;

/** The local player's heritage as the server last synced it, and what the heritage panel shows for it. */
public final class ClientHeritage {
	private static @Nullable HeritageSyncPayload last;

	private ClientHeritage() {
	}

	public static void init() {
		Heritages.setClientView(player -> player == Minecraft.getInstance().player ? active() : null);
		ClientPlayNetworking.registerGlobalReceiver(HeritageSyncPayload.TYPE, (payload, context) -> apply(payload));
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
			last = null;
			ClientHeritageHud.clear();
		});
	}

	/** The heritage whose abilities the local player uses, or null. */
	public static @Nullable Heritage active() {
		return last == null ? null : Heritages.get(last.heritage().orElse(null));
	}

	/** Makes the panel's contents again from the last sync, for when something else they show changed. */
	public static void rebuild() {
		if (last != null) {
			ClientHeritageHud.set(hudData(active()));
		}
	}

	private static void apply(HeritageSyncPayload payload) {
		last = payload;
		rebuild();
		if (Minecraft.getInstance().screen instanceof HeritagePanelHost host) {
			host.hearthAndHeritage$relayout();
		}
	}

	private static @Nullable HeritageHudData hudData(@Nullable Heritage heritage) {
		if (heritage == null) {
			return null;
		}
		if (heritage == Kindling.HERITAGE) {
			return new HeritageHudData(Kindling.displayName(ClientKindling.isHearth()), null, null, ClientKindling.buttons(), true);
		}
		Component name = heritage == Ember.HERITAGE ? Ember.displayName(ClientEmber.isSoul()) : heritage.displayName();
		return new HeritageHudData(name, null, abilityLine(heritage), List.of(), false);
	}

	/** The heritage's ability name, shown under its tier, or null when it has none. */
	private static @Nullable Component abilityLine(Heritage heritage) {
		Ability ability = heritage.ability().map(Abilities::get).orElse(null);
		return ability == null ? null : ability.displayName();
	}
}
