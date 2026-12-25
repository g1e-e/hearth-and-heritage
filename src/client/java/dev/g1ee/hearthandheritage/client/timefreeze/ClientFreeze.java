package dev.g1ee.hearthandheritage.client.timefreeze;

import dev.g1ee.hearthandheritage.client.ClientNet;
import dev.g1ee.hearthandheritage.client.flight.ClientFlight;
import dev.g1ee.hearthandheritage.compat.Compat;
import dev.g1ee.hearthandheritage.network.ContraptionBlocksTakenPayload;
import dev.g1ee.hearthandheritage.network.SwappedPayload;
import dev.g1ee.hearthandheritage.network.FlightPayload;
import dev.g1ee.hearthandheritage.network.FreezeAimPayload;
import dev.g1ee.hearthandheritage.network.FreezeBoxPayload;
import dev.g1ee.hearthandheritage.timefreeze.FreezeBox;
import dev.g1ee.hearthandheritage.timefreeze.FrozenBoxes;
import dev.g1ee.hearthandheritage.timefreeze.TimeFreeze;
import dev.g1ee.hearthandheritage.worldheart.TimeGrab;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.InterpolationHandler;
import net.minecraft.world.entity.player.Player;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * The client's copy of the boxes in which time stands still. While a box still follows its owner, it is
 * worked out here again from where they look, so that it keeps up with the camera.
 */
public final class ClientFreeze {
	/** How big a growing box is and was a tick ago, to grow smoothly in between. */
	private record Size(double before, double now) {
	}

	/** A box as it is drawn this frame, and where it would be swapped to once it is let go. */
	public record Shown(UUID owner, FreezeBox box, @Nullable FreezeBox destination, boolean flying) {
	}

	private static final Map<UUID, Size> SIZES = new HashMap<>();
	/** Who has the World Heart selected and a box that stays put. */
	private static final Set<UUID> AIMING = new HashSet<>();
	private static final Map<UUID, GlidingDestination> DESTINATIONS = new HashMap<>();
	private static int ticks;
	private static List<Shown> shown = List.of();
	/** Small corrections from the server that frozen entities get once they move on. */
	private static final Map<Entity, Runnable> CORRECTIONS = new WeakHashMap<>();
	/** Where the player's own destination was in the last frame, in whole blocks. */
	private static @Nullable BlockPos seenOffset;

	private ClientFreeze() {
	}

	public static void init() {
		ClientPlayNetworking.registerGlobalReceiver(FreezeBoxPayload.TYPE, (payload, context) -> apply(context.client(), payload));
		ClientPlayNetworking.registerGlobalReceiver(FlightPayload.TYPE, (payload, context) -> {
			if (context.client().level != null) {
				ClientFlight.announce(context.client().level, payload);
			}
		});
		ClientPlayNetworking.registerGlobalReceiver(SwappedPayload.TYPE, (payload, context) -> {
			FrozenParticles.swap(context.client(), payload.box(), payload.offset());
			payload.moved().forEach(moved -> jump(context.client(), moved));
			if (context.client().level != null) {
				payload.structures().forEach(structure -> TimeFreeze.SUPPORT.forEach(support -> support.jumped(context.client().level, structure.id(), structure.step())));
				ClientFlight.depart(context.client().level, payload);
			}
		});
		ClientPlayNetworking.registerGlobalReceiver(ContraptionBlocksTakenPayload.TYPE, (payload, context) -> {
			if (context.client().level != null) {
				Compat.taken(context.client().level.getEntity(payload.entity()), payload.blocks());
			}
		});
		ClientTickEvents.START_CLIENT_TICK.register(ClientFreeze::tick);
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> reset());
	}

	private static void reset() {
		SIZES.clear();
		AIMING.clear();
		DESTINATIONS.clear();
		shown = List.of();
		seenOffset = null;
		FrozenVisuals.clear();
		ClientFlight.clear();
	}

	/** Whether time stands still anywhere the player could see it. */
	public static boolean isActive() {
		ClientLevel level = Minecraft.getInstance().level;
		return level != null && !TimeFreeze.boxes(level).isEmpty();
	}

	/** Whether another player has frozen this one. */
	public static boolean isSelfFrozen() {
		LocalPlayer player = Minecraft.getInstance().player;
		return player != null && TimeFreeze.isFrozen(player);
	}

	private static void apply(Minecraft minecraft, FreezeBoxPayload payload) {
		ClientLevel level = minecraft.level;
		if (level == null) {
			return;
		}
		FrozenBoxes boxes = TimeFreeze.boxes(level);
		UUID owner = payload.owner();
		if (payload.box().isEmpty()) {
			boxes.remove(owner);
			SIZES.remove(owner);
			AIMING.remove(owner);
			TimeFreeze.beforeTick(level);
			FrozenVisuals.purge(level);
			return;
		}
		FreezeBox box = payload.box().get();
		if (payload.distance() <= 0) {
			DESTINATIONS.remove(owner);
		}
		if (payload.aiming()) {
			AIMING.add(owner);
		} else {
			AIMING.remove(owner);
		}
		if (payload.distance() > 0) {
			boxes.put(owner, box);
			boxes.settle(owner, payload.distance());
			SIZES.remove(owner);
		} else {
			Size size = SIZES.get(owner);
			SIZES.put(owner, new Size(size == null ? box.half() : size.now, box.half()));
			Player player = level.getPlayerByUUID(owner);
			boxes.put(owner, player == null ? box : TimeGrab.selection(player.getEyePosition(), player.getXRot(), player.getYRot(), box.half()));
		}
	}

	private static void jump(Minecraft minecraft, SwappedPayload.Moved moved) {
		Entity entity = minecraft.level == null ? null : minecraft.level.getEntity(moved.entity());
		if (entity == null || entity == minecraft.player) {
			return;
		}
		TimeFreeze.SUPPORT.forEach(support -> support.beforeMove(entity, moved.step()));
		CORRECTIONS.remove(entity);
		InterpolationHandler gliding = entity.getInterpolation();
		if (gliding != null) {
			gliding.cancel();
		}
		entity.setPos(moved.to());
		entity.setOldPosAndRot();
		FrozenVisuals.move(entity, moved.step());
		entity.getIndirectPassengers().forEach(passenger -> {
			FrozenVisuals.move(passenger, moved.step());
			if (passenger.getVehicle() != null) {
				passenger.getVehicle().positionRider(passenger);
				passenger.setOldPosAndRot();
			}
		});
	}

	private static void tick(Minecraft minecraft) {
		ClientFlight.tick();
		ticks++;
		ClientLevel level = minecraft.level;
		if (level == null || TimeFreeze.boxes(level).isEmpty()) {
			FrozenVisuals.clear();
			return;
		}
		FrozenBoxes boxes = TimeFreeze.boxes(level);
		for (Map.Entry<UUID, FreezeBox> entry : Map.copyOf(boxes.all()).entrySet()) {
			Player player = level.getPlayerByUUID(entry.getKey());
			if (player != null && !boxes.isSettled(entry.getKey())) {
				boxes.put(entry.getKey(), TimeGrab.selection(player.getEyePosition(), player.getXRot(), player.getYRot(), entry.getValue().half()));
			}
		}
		TimeFreeze.beforeTick(level);
		FrozenVisuals.purge(level);
	}

	/** Whether a frozen entity stays where it is seen for now, although the server has it slightly elsewhere. */
	public static boolean correctLater(Entity entity, Optional<Vec3> position, Optional<Float> yRot, Optional<Float> xRot) {
		// Those that glide to where the server has them only do so while they tick.
		if (!entity.level().isClientSide() || entity.getInterpolation() != null || !TimeFreeze.isFrozen(entity)
				|| position.isPresent() && position.get().distanceTo(entity.position()) > 2.0) {
			return false;
		}
		// Only the values, because the entity itself would keep the entry alive.
		WeakReference<Entity> same = new WeakReference<>(entity);
		Runnable earlier = position.isPresent() && yRot.isPresent() ? null : CORRECTIONS.get(entity);
		CORRECTIONS.put(entity, () -> {
			if (earlier != null) {
				earlier.run();
			}
			if (same.get() instanceof Entity later) {
				later.moveOrInterpolateTo(position, yRot, xRot);
			}
		});
		return true;
	}

	/** Before an entity ticks, so once it is not frozen any more. */
	public static void correctNow(Entity entity) {
		Runnable correction = CORRECTIONS.isEmpty() ? null : CORRECTIONS.remove(entity);
		if (correction != null) {
			correction.run();
		}
	}

	// --- each frame -------------------------------------------------------------------------------

	/** Works out where every box is drawn, before anything else of the frame. */
	public static void beforeFrame(ClientLevel level, float partialTick) {
		ClientFlight.beforeFrame(level, partialTick);
		FrozenBoxes boxes = TimeFreeze.boxes(level);
		DESTINATIONS.keySet().retainAll(AIMING);
		if (boxes.isEmpty()) {
			shown = List.of();
			seenOffset = null;
			FrozenTextures.beforeFrame(level);
			return;
		}
		List<Shown> now = new ArrayList<>();
		for (Map.Entry<UUID, FreezeBox> entry : boxes.all().entrySet()) {
			UUID owner = entry.getKey();
			FreezeBox box = entry.getValue();
			FreezeBox drawn = box;
			Player player = level.getPlayerByUUID(owner);
			FreezeBox destination = null;
			if (AIMING.contains(owner) && player != null) {
				Vec3 eyes = player.getEyePosition(partialTick);
				Vec3 look = player.getViewVector(partialTick);
				double time = ticks + partialTick;
				GlidingDestination gliding = DESTINATIONS.computeIfAbsent(owner, key -> new GlidingDestination(box, eyes, look, boxes.distance(owner), time));
				gliding.update(box, eyes, look, boxes.distance(owner), time);
				destination = box.moved(gliding.shown());
				if (player == Minecraft.getInstance().player) {
					seenOffset = gliding.landing();
				}
			} else if (player != null && !boxes.isSettled(owner)) {
				Size size = SIZES.getOrDefault(owner, new Size(box.half(), box.half()));
				drawn = TimeGrab.selection(player.getEyePosition(partialTick), player.getViewXRot(partialTick), player.getViewYRot(partialTick),
						Mth.lerp(partialTick, size.before, size.now));
			}
			now.add(new Shown(owner, drawn, destination, boxes.isFlying(owner)));
		}
		shown = now;
		FrozenTextures.beforeFrame(level);
	}

	public static List<Shown> shown() {
		return shown;
	}

	// --- input ------------------------------------------------------------------------------------

	private static boolean isAiming() {
		LocalPlayer player = Minecraft.getInstance().player;
		return player != null && AIMING.contains(player.getUUID());
	}

	/** Pushes the destination away or pulls it closer. False when there is none, so that the wheel does what it always does. */
	public static boolean scroll(int notches) {
		if (!isAiming()) {
			return false;
		}
		ClientNet.send(new FreezeAimPayload(notches, BlockPos.ZERO));
		return true;
	}

	/** Tells the server exactly where the player sees the destination, so that a click swaps with that and nothing else. */
	public static void beforePress() {
		if (isAiming() && seenOffset != null) {
			ClientNet.send(new FreezeAimPayload(0, seenOffset));
		}
	}
}
