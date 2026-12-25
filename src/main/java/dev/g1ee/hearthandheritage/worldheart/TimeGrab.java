package dev.g1ee.hearthandheritage.worldheart;

import dev.g1ee.hearthandheritage.ability.AbilityServer;
import dev.g1ee.hearthandheritage.ability.AwakeningSkill;
import dev.g1ee.hearthandheritage.ability.input.HeldAction;
import dev.g1ee.hearthandheritage.ability.input.InputBinding;
import dev.g1ee.hearthandheritage.ability.input.InputButton;
import dev.g1ee.hearthandheritage.ability.input.InputCondition;
import dev.g1ee.hearthandheritage.ability.input.InputConditions;
import dev.g1ee.hearthandheritage.network.FlightPayload;
import dev.g1ee.hearthandheritage.network.FreezeAimPayload;
import dev.g1ee.hearthandheritage.network.FreezeBoxPayload;
import dev.g1ee.hearthandheritage.network.ModNetworking;
import dev.g1ee.hearthandheritage.network.SwappedPayload;
import dev.g1ee.hearthandheritage.timefreeze.BoxSwap;
import dev.g1ee.hearthandheritage.timefreeze.FreezeBox;
import dev.g1ee.hearthandheritage.timefreeze.FrozenBoxes;
import dev.g1ee.hearthandheritage.timefreeze.HeldTime;
import dev.g1ee.hearthandheritage.timefreeze.TimeFreeze;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * The World Heart's grab. Holding use grows a cube in front of the player in which time stands still. Let
 * go, and the cube stays where it is while the player aims a copy of it, closer or further with the scroll
 * wheel. Attack swaps everything in the two places, and time goes on once it has flown over. Holding use again makes a new cube
 * instead of the old one, and just clicking it lets go of the cube without a swap. The copy starts right on
 * top of the cube, so attacking at once swaps nothing either. A cube stays when the player picks another artifact, until they come back to it.
 */
public final class TimeGrab {
	/** Edge length right after the press. */
	static final double START_SIZE = 3.0;
	static final double GROWTH_PER_TICK = 0.4;
	static final double MAX_SIZE = 48.0;
	/** Between the player's eyes and the near side of a cube. */
	private static final double GAP = 1.5;
	/** Letting go this soon is a click, which cancels. */
	static final int CLICK_TICKS = 5;
	private static final double MAX_DISTANCE = 128.0;

	/** The player has let go of a cube and is choosing where it goes. */
	private static final InputCondition AIMING = InputConditions.register("aiming_time_grab",
			context -> TimeFreeze.boxes(context.player().level()).isSettled(context.player().getUUID()));

	static final List<InputBinding> BINDINGS = List.of(
			InputBinding.on(InputButton.USE).channel(new Select()),
			InputBinding.on(InputButton.ATTACK).when(AIMING).tap(use -> swap(use.player())));

	private static final Map<UUID, Session> SESSIONS = new HashMap<>();

	private static final List<Runnable> NEWS = new ArrayList<>();

	/** The shortest and the longest that everything takes to fly over, and what each block of the way adds. */
	private static final int MIN_FLIGHT = 20;
	private static final int MAX_FLIGHT = 44;
	private static final double FLIGHT_PER_BLOCK = 0.5;
	/** For clients to get ready to show it. */
	private static final int TAKE_OFF = 5;

	/** What a swap has moved, and time still stands still for. The blocks are already in their new places, and clients show them on the way. */
	private record Flight(UUID from, UUID to, BoxSwap swap, long lands) {
	}

	private static final List<Flight> FLIGHTS = new ArrayList<>();

	private static final class Session {
		final ServerLevel level;
		int heldTicks;
		/** Where the player's own game showed the destination when they clicked. */
		@Nullable BlockPos seenOffset;
		@Nullable FreezeBoxPayload sent;

		Session(ServerLevel level) {
			this.level = level;
		}
	}

	private TimeGrab() {
	}

	static void init() {
		ModNetworking.receive(FreezeAimPayload.TYPE, TimeGrab::aim);
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			NEWS.forEach(Runnable::run);
			NEWS.clear();
			land(flight -> server.getTickCount() >= flight.lands);
			for (UUID owner : List.copyOf(SESSIONS.keySet())) {
				ServerPlayer player = server.getPlayerList().getPlayer(owner);
				if (player != null) {
					tick(player);
				}
			}
		});
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> land(flight -> true));
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> cancel(handler.player));
	}

	private static final class Select implements HeldAction {
		@Override
		public boolean start(ServerPlayer player) {
			if (TimeFreeze.isFrozen(player)) {
				return false;
			}
			cancel(player);
			SESSIONS.put(player.getUUID(), new Session(player.level()));
			return tick(player, 0);
		}

		@Override
		public boolean tick(ServerPlayer player, int heldTicks) {
			Session session = SESSIONS.get(player.getUUID());
			if (session == null || session.level != player.level()) {
				return false;
			}
			session.heldTicks = heldTicks;
			double size = Math.min(MAX_SIZE, START_SIZE + GROWTH_PER_TICK * heldTicks);
			TimeFreeze.boxes(session.level).put(player.getUUID(), selection(player.getEyePosition(), player.getXRot(), player.getYRot(), size / 2));
			return true;
		}

		@Override
		public void end(ServerPlayer player, boolean released) {
			Session session = SESSIONS.get(player.getUUID());
			if (session == null) {
				return;
			}
			FrozenBoxes boxes = TimeFreeze.boxes(session.level);
			FreezeBox box = boxes.get(player.getUUID());
			boolean click = released && session.heldTicks <= CLICK_TICKS;
			if (!click && box != null && session.level == player.level() && player.isAlive()) {
				boxes.settle(player.getUUID(), GAP + box.half());
			} else {
				cancel(player);
			}
		}
	}

	// --- where the cubes are (also used by the client) ---------------------------------------------

	public static FreezeBox selection(Vec3 eyes, float xRot, float yRot, double half) {
		return FreezeBox.inFrontOf(eyes, xRot, yRot, GAP, half);
	}

	/** The nearest the destination can be when looking this way: the player always stays out of it. */
	private static double nearest(FreezeBox box, Vec3 look) {
		return GAP + box.reach(look);
	}

	/**
	 * How far the destination is from the cube. It follows the player's aim in whole blocks and keeps the
	 * cube's own tilt, so that every block lands exactly on the grid.
	 */
	public static BlockPos offset(FreezeBox box, Vec3 eyes, Vec3 look, double distance) {
		Vec3 to = exactOffset(box, eyes, look, distance);
		return new BlockPos((int) Math.round(to.x), (int) Math.round(to.y), (int) Math.round(to.z));
	}

	/** The same before it is brought to whole blocks. */
	public static Vec3 exactOffset(FreezeBox box, Vec3 eyes, Vec3 look, double distance) {
		return eyes.add(look.scale(Math.max(distance, nearest(box, look)))).subtract(box.center());
	}

	// --- aiming -----------------------------------------------------------------------------------

	private static void aim(ServerPlayer player, FreezeAimPayload aim) {
		Session session = SESSIONS.get(player.getUUID());
		if (session == null) {
			return;
		}
		FrozenBoxes boxes = TimeFreeze.boxes(session.level);
		FreezeBox box = boxes.get(player.getUUID());
		if (box == null || !boxes.isSettled(player.getUUID())) {
			return;
		}
		if (aim.scroll() == 0) {
			boolean near = box.moved(aim.offset()).center().closerThan(player.getEyePosition(), MAX_DISTANCE + 2 * box.half());
			session.seenOffset = near ? aim.offset() : null;
			return;
		}
		double nearest = nearest(box, player.getLookAngle());
		double distance = Math.max(boxes.distance(player.getUUID()), nearest);
		// Bigger steps further out, so that far away is not a hundred notches away.
		double step = Math.max(1.0, Math.floor(distance / 10.0));
		distance = Math.clamp(distance + Math.clamp(aim.scroll(), -10, 10) * step, nearest, Math.max(nearest, MAX_DISTANCE));
		boxes.settle(player.getUUID(), distance);
		send(player, session);
	}

	private static void swap(ServerPlayer player) {
		Session session = SESSIONS.get(player.getUUID());
		if (session == null) {
			return;
		}
		FrozenBoxes boxes = TimeFreeze.boxes(session.level);
		FreezeBox box = boxes.get(player.getUUID());
		Vec3i offset = session.seenOffset != null ? session.seenOffset
				: offset(box, player.getEyePosition(), player.getLookAngle(), boxes.distance(player.getUUID()));
		land(flight -> flight.swap.level() == session.level);
		BoxSwap swap = new BoxSwap(session.level, player, box, offset);
		swap.run();
		SwappedPayload news = swap.news();
		if (news == null) {
			cancel(player);
			return;
		}
		int ticks = Math.clamp(MIN_FLIGHT + (int) (FLIGHT_PER_BLOCK * Math.sqrt(offset.distSqr(Vec3i.ZERO))), MIN_FLIGHT, MAX_FLIGHT);
		Flight flight = new Flight(UUID.randomUUID(), UUID.randomUUID(), swap, session.level.getServer().getTickCount() + TAKE_OFF + ticks);
		boxes.putFlying(flight.from, player.getUUID(), box);
		boxes.putFlying(flight.to, player.getUUID(), box.moved(offset));
		FLIGHTS.add(flight);
		FlightPayload start = new FlightPayload(flight.from, flight.to, player.getUUID(), box, new BlockPos(offset), swap.movable().toByteArray(), ticks);
		session.level.players().forEach(watcher -> ModNetworking.send(watcher, start));
		tellLater(session.level, news);
		cancel(player);
	}

	/** Lets time go on for what has arrived. */
	private static void land(Predicate<Flight> which) {
		for (Flight flight : List.copyOf(FLIGHTS)) {
			if (which.test(flight)) {
				FLIGHTS.remove(flight);
				ServerLevel level = flight.swap.level();
				for (UUID box : List.of(flight.from, flight.to)) {
					TimeFreeze.boxes(level).remove(box);
					tellLater(level, new FreezeBoxPayload(box, Optional.empty(), 0.0, false));
				}
				HeldTime.release(level);
				flight.swap.settle();
			}
		}
	}

	public static boolean isFlyingForTest() {
		return !FLIGHTS.isEmpty();
	}

	/** Freezes exactly this, as if the player had just let go of it. */
	public static void holdForTest(ServerPlayer player, FreezeBox box) {
		cancel(player);
		SESSIONS.put(player.getUUID(), new Session(player.level()));
		TimeFreeze.boxes(player.level()).put(player.getUUID(), box);
		TimeFreeze.boxes(player.level()).settle(player.getUUID(), GAP + box.half());
	}

	public static void swapForTest(ServerPlayer player, BlockPos offset) {
		SESSIONS.get(player.getUUID()).seenOffset = offset;
		swap(player);
	}

	/** Lets time go on, and removes both cubes. */
	public static void cancel(ServerPlayer player) {
		Session session = SESSIONS.remove(player.getUUID());
		if (session == null) {
			return;
		}
		TimeFreeze.boxes(session.level).remove(player.getUUID());
		HeldTime.release(session.level);
		tellLater(session.level, new FreezeBoxPayload(player.getUUID(), Optional.empty(), 0.0, false));
	}

	/** At the end of the tick, when the clients have been told about changed blocks. Until then everything stays still for them. */
	private static void tellLater(ServerLevel level, CustomPacketPayload payload) {
		NEWS.add(() -> level.players().forEach(watcher -> ModNetworking.send(watcher, payload)));
	}

	private static void tick(ServerPlayer player) {
		Session session = SESSIONS.get(player.getUUID());
		if (!player.isAlive() || player.isSpectator() || player.level() != session.level || TimeFreeze.isFrozen(player)) {
			cancel(player);
			return;
		}
		send(player, session);
	}

	/** Tells everyone in the level about the cube, if anything changed, and now and then for who just came. */
	private static void send(ServerPlayer player, Session session) {
		FrozenBoxes boxes = TimeFreeze.boxes(session.level);
		AwakeningSkill skill = AbilityServer.selectedSkill(player);
		boolean aiming = boxes.isSettled(player.getUUID()) && skill != null && skill.id().equals(WorldHeart.ID);
		FreezeBoxPayload payload = new FreezeBoxPayload(player.getUUID(), Optional.ofNullable(boxes.get(player.getUUID())),
				boxes.distance(player.getUUID()), aiming);
		if (!payload.equals(session.sent) || session.level.getGameTime() % 20 == 0) {
			session.sent = payload;
			session.level.players().forEach(watcher -> ModNetworking.send(watcher, payload));
		}
	}
}
