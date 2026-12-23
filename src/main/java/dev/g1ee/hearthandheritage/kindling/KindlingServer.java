package dev.g1ee.hearthandheritage.kindling;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import dev.g1ee.hearthandheritage.ability.AbilityServer;
import dev.g1ee.hearthandheritage.config.HearthConfig;
import dev.g1ee.hearthandheritage.network.KindlingRevertPayload;
import dev.g1ee.hearthandheritage.network.KindlingSyncPayload;
import dev.g1ee.hearthandheritage.network.ModNetworking;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentEffectComponents;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Server side of Kindling: artifact slots, passives, attunement, evolving and reverting. */
public final class KindlingServer {
	private static final AttachmentType<Attunement> ATTUNEMENT = AttachmentRegistry.create(HearthAndHeritage.id("attunement"),
			builder -> builder.persistent(Attunement.CODEC).copyOnDeath());
	private static final AttachmentType<Runtime> RUNTIME = AttachmentRegistry.create(HearthAndHeritage.id("kindling_runtime"),
			builder -> builder.initializer(Runtime::new));

	/** Using an artifact counts as real use for this long, so standing around awakened earns nothing. */
	static final int USE_WINDOW_TICKS = 200;
	/** How often attunement is counted. */
	private static final int COUNT_INTERVAL = 20;

	/** Not saved. */
	private static final class Runtime {
		/** Artifacts whose passives are running. */
		final Set<Artifact> passives = new LinkedHashSet<>();
		@Nullable Identifier lastUsed;
		int useTicksLeft;
	}

	private KindlingServer() {
	}

	static void init() {
		ModNetworking.receive(KindlingRevertPayload.TYPE, (player, payload) -> revert(player));
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			for (ServerPlayer player : server.getPlayerList().getPlayers()) {
				tick(player);
			}
		});
		ServerPlayerEvents.JOIN.register(KindlingServer::sync);
		ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
			if (entity instanceof ServerPlayer player) {
				stopPassives(player);
			}
		});
		ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) -> {
			stopPassives(oldPlayer);
			newPlayer.removeAttached(RUNTIME); // passives start again on the new player
			sync(newPlayer);
		});
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> stopPassives(handler.player));
	}

	// --- reads ------------------------------------------------------------------------------------

	public static Attunement attunement(ServerPlayer player) {
		return player.getAttachedOrElse(ATTUNEMENT, Attunement.NONE);
	}

	/** Ticks of real use it takes to attune to this artifact. */
	public static int requiredTicks(Artifact artifact) {
		return (int) Math.clamp(HearthConfig.attunementHours() * 72_000.0 * artifact.attunementFactor(), 1.0, Integer.MAX_VALUE);
	}

	// --- ticking ----------------------------------------------------------------------------------

	private static void tick(ServerPlayer player) {
		if (player.isAlive()) {
			returnLocked(player);
		}
		boolean active = Kindling.isActive(player);
		if (active) {
			// Only for a client with the mod: a vanilla client cannot handle extra slots.
			if (ServerPlayNetworking.canSend(player, KindlingSyncPayload.TYPE)) {
				ArtifactSlot.addTo(player.inventoryMenu, player);
			}
			countUse(player);
		}
		tickPassives(player);
	}

	/** Gives back anything in a slot the player no longer has (heritage lost, or reverted). */
	private static void returnLocked(ServerPlayer player) {
		EquippedArtifacts equipped = player.getAttached(Kindling.EQUIPPED);
		if (equipped == null || equipped.isEmpty()) {
			return;
		}
		for (int i = Kindling.unlockedSlots(player); i < EquippedArtifacts.SIZE; i++) {
			giveBack(player, equipped, i);
		}
	}

	private static void giveBack(ServerPlayer player, EquippedArtifacts equipped, int slot) {
		ItemStack stack = equipped.removeItemNoUpdate(slot);
		if (!stack.isEmpty()) {
			player.getInventory().placeItemBackInInventory(stack);
		}
	}

	/** Called from the player's death drops, only when the inventory drops too (not with keepInventory). */
	public static void dropEquipped(ServerPlayer player) {
		EquippedArtifacts equipped = player.getAttached(Kindling.EQUIPPED);
		if (equipped == null) {
			return;
		}
		for (int i = 0; i < EquippedArtifacts.SIZE; i++) {
			ItemStack stack = equipped.removeItemNoUpdate(i);
			if (!stack.isEmpty() && !EnchantmentHelper.has(stack, EnchantmentEffectComponents.PREVENT_EQUIPMENT_DROP)) {
				player.drop(stack, true, false);
			}
		}
	}

	// --- passives ---------------------------------------------------------------------------------

	private static Set<Artifact> wantedPassives(ServerPlayer player) {
		Set<Artifact> wanted = new LinkedHashSet<>();
		if (!player.isAlive() || player.isSpectator() || !Kindling.isActive(player)) {
			return wanted;
		}
		Kindling.attuned(player).map(Artifacts::get).ifPresent(wanted::add);
		if (AbilityServer.awakening(player) == Kindling.AWAKENING) {
			List<Optional<Artifact>> hotbar = Kindling.hotbar(player);
			int selected = AbilityServer.selectedSlot(player);
			if (selected < hotbar.size()) {
				hotbar.get(selected).ifPresent(wanted::add);
			}
		}
		return wanted;
	}

	private static void tickPassives(ServerPlayer player) {
		Set<Artifact> wanted = wantedPassives(player);
		Runtime runtime = player.getAttached(RUNTIME);
		if (runtime == null) {
			if (wanted.isEmpty()) {
				return;
			}
			runtime = player.getAttachedOrCreate(RUNTIME);
		}
		for (Artifact artifact : List.copyOf(runtime.passives)) {
			if (!wanted.contains(artifact)) {
				runtime.passives.remove(artifact);
				artifact.passives().forEach(passive -> passive.stop(player));
			}
		}
		for (Artifact artifact : wanted) {
			if (runtime.passives.add(artifact)) {
				artifact.passives().forEach(passive -> passive.start(player));
			}
			artifact.passives().forEach(passive -> passive.tick(player));
		}
	}

	private static void stopPassives(ServerPlayer player) {
		Runtime runtime = player.getAttached(RUNTIME);
		if (runtime == null) {
			return;
		}
		List<Artifact> running = List.copyOf(runtime.passives);
		runtime.passives.clear();
		running.forEach(artifact -> artifact.passives().forEach(passive -> passive.stop(player)));
	}

	// --- attunement -------------------------------------------------------------------------------

	/** One of the artifact's abilities fired. */
	static void onArtifactUsed(ServerPlayer player, Identifier artifact) {
		Runtime runtime = player.getAttachedOrCreate(RUNTIME);
		runtime.lastUsed = artifact;
		runtime.useTicksLeft = USE_WINDOW_TICKS;
	}

	/** Attunement only develops as a Kindling: The Hearth has to revert before attuning to something else. */
	private static void countUse(ServerPlayer player) {
		Runtime runtime = player.getAttached(RUNTIME);
		if (runtime == null || runtime.useTicksLeft <= 0) {
			return;
		}
		runtime.useTicksLeft--;
		if (runtime.useTicksLeft % COUNT_INTERVAL != 0 || Kindling.isHearth(player)
				|| AbilityServer.awakening(player) != Kindling.AWAKENING) {
			return;
		}
		Artifact artifact = Artifacts.of(Kindling.equipped(player).getItem(0));
		if (artifact != null && artifact.id().equals(runtime.lastUsed)) {
			addProgress(player, artifact, COUNT_INTERVAL);
		}
	}

	private static void addProgress(ServerPlayer player, Artifact artifact, int ticks) {
		Attunement attunement = attunement(player);
		int required = requiredTicks(artifact);
		int progress = (int) Math.min(required, (long) attunement.progressOf(artifact.id()) + ticks);
		player.setAttached(ATTUNEMENT, attunement.withProgress(artifact.id(), progress));
		if (progress >= required) {
			evolve(player, artifact);
		} else {
			sync(player);
		}
	}

	/** Attunes the player to the artifact, making them The Hearth. The item itself goes back to their inventory. */
	private static void evolve(ServerPlayer player, Artifact artifact) {
		player.setAttached(ATTUNEMENT, attunement(player).attunedTo(artifact.id()));
		giveBack(player, Kindling.equipped(player), 0);
		sync(player);
		AbilityServer.sync(player);
		player.sendSystemMessage(Component.translatable("heritage.hearth_and_heritage.kindling.evolve",
				artifact.item().getDefaultInstance().getHoverName(), Kindling.displayName(true)));
		player.level().playSound(null, player.blockPosition(), SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 1.0F, 1.0F);
		player.level().sendParticles(ParticleTypes.FLAME, player.getX(), player.getY() + 1.0, player.getZ(), 60, 0.4, 0.8, 0.4, 0.05);
	}

	/** Gives up the attunement and becomes a Kindling again. */
	private static void revert(ServerPlayer player) {
		if (!player.isAlive() || !Kindling.isActive(player) || !Kindling.isHearth(player)) {
			return;
		}
		AbilityServer.endAwakening(player); // while the slots it is using still exist
		player.setAttached(ATTUNEMENT, attunement(player).reverted());
		returnLocked(player);
		sync(player);
		AbilityServer.sync(player);
		player.sendSystemMessage(Component.translatable("heritage.hearth_and_heritage.kindling.reverted", Kindling.displayName(false)));
	}

	// --- sync -------------------------------------------------------------------------------------

	static void sync(ServerPlayer player) {
		Attunement attunement = attunement(player);
		Map<Identifier, Float> fractions = new HashMap<>();
		attunement.progress().forEach((id, ticks) -> {
			Artifact artifact = Artifacts.get(id);
			if (artifact != null) {
				fractions.put(id, Math.min(1.0F, (float) ticks / requiredTicks(artifact)));
			}
		});
		ModNetworking.send(player, new KindlingSyncPayload(attunement.attuned(), fractions));
	}

	// --- development-only test hooks --------------------------------------------------------------

	private static void requireDevelopment() {
		if (!FabricLoader.getInstance().isDevelopmentEnvironment()) {
			throw new IllegalStateException("Kindling test hooks are only available in a development environment");
		}
	}

	/** Counts this many ticks of use of an artifact at once. */
	public static void addProgressForTest(ServerPlayer player, Artifact artifact, int ticks) {
		requireDevelopment();
		addProgress(player, artifact, ticks);
	}

	/** Same path as the client's revert packet. */
	public static void revertForTest(ServerPlayer player) {
		requireDevelopment();
		revert(player);
	}
}
