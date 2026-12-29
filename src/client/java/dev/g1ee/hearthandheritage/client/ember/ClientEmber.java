package dev.g1ee.hearthandheritage.client.ember;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import dev.g1ee.hearthandheritage.client.heritage.ClientHeritage;
import dev.g1ee.hearthandheritage.ember.Ember;
import dev.g1ee.hearthandheritage.ember.FuelEating;
import dev.g1ee.hearthandheritage.ember.SoulEmber;
import dev.g1ee.hearthandheritage.network.EmberFuelPayload;
import dev.g1ee.hearthandheritage.timefreeze.TimeFreeze;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;

/** Client side of Ember: how much fuel the local player has left, and the flames of everyone who breathes fire. */
public final class ClientEmber {
	private static final EmberFuelPayload NONE = new EmberFuelPayload(0, 0, 0);

	private static EmberFuelPayload fuel = NONE;
	/** The use key did something to a block and is still held, as when placing one block after another. */
	private static boolean usingOnBlocks;

	private ClientEmber() {
	}

	public static void init() {
		ClientPlayNetworking.registerGlobalReceiver(EmberFuelPayload.TYPE, (payload, context) -> apply(payload));
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
			fuel = NONE;
			usingOnBlocks = false;
		});
		ClientTickEvents.END_CLIENT_TICK.register(ClientEmber::tick);
		HudElementRegistry.attachElementAfter(VanillaHudElements.HOTBAR, HearthAndHeritage.id("flame_gauge"), FlameGauge::extract);
	}

	private static void apply(EmberFuelPayload payload) {
		boolean wasSoul = isSoul();
		fuel = payload;
		if (isSoul() != wasSoul) {
			ClientHeritage.rebuild(); // the panel shows the name
		}
	}

	private static void tick(Minecraft minecraft) {
		if (!minecraft.options.keyUse.isDown()) {
			usingOnBlocks = false;
		}
		LocalPlayer self = minecraft.player;
		if (self == null || minecraft.level == null || minecraft.isPaused()) {
			return;
		}
		if (fuel.ticks() > 0 && self.isAlive() && !self.isSpectator() && !TimeFreeze.isFrozen(self)) {
			// Never quite out until the server says so.
			fuel = new EmberFuelPayload(Math.max(1, fuel.ticks() - (Ember.breath(self).isPresent() ? 2 : 1)), fuel.full(), fuel.soul());
		}
		for (Player player : minecraft.level.players()) {
			Ember.breath(player).ifPresent(ignited -> FlameStream.spawn(minecraft, minecraft.level, player, ignited, Ember.isSoul(player)));
		}
	}

	/** Ticks the fuel still burns, 0 when only the spark is left. */
	public static int fuelTicks() {
		return fuel.ticks();
	}

	/** From 1 down to 0. */
	static float fuelFraction() {
		return fuel.full() <= 0 ? 0.0F : Math.min(1.0F, (float) fuel.ticks() / fuel.full());
	}

	/** Whether the local player's Ember has evolved into a Soul Ember. */
	public static boolean isSoul() {
		return fuel.soul() >= SoulEmber.EVOLVE_TICKS;
	}

	/** How close they are to that, from 0 to 1. */
	static float soulFraction() {
		return Math.min(1.0F, (float) fuel.soul() / SoulEmber.EVOLVE_TICKS);
	}

	public static void onUsedOnBlock(InteractionResult result) {
		if (result.consumesAction()) {
			usingOnBlocks = true;
		}
	}

	/** Placing planks and looking past the edge for a moment should not make an Ember eat them. */
	public static boolean ignoresUse(Player player, InteractionHand hand) {
		return usingOnBlocks && FuelEating.canEat(player, player.getItemInHand(hand));
	}
}
