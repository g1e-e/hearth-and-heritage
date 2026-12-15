package dev.g1ee.hearthandheritage.heritage.artifice;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Beacon auto-block: while the beacon is the selected slot of the active Artifice
 * hotbar, imminent hits are blocked by a temporary obsidian pillar (see {@link ArtificeLineAbility#placeTemp}).
 * <ul>
 *   <li>Projectiles not owned by the player are simulated {@link #LOOKAHEAD_TICKS} ahead every server
 *       tick; one predicted to enter the player's hitbox gets a pillar where its path crosses the
 *       {@link #SPHERE_RADIUS} sphere around the player's center (once per projectile).</li>
 *   <li>Any damage with an attacker or direct source entity is cancelled when it lands, and a pillar
 *       goes where the attacker-to-player line crosses that sphere.</li>
 * </ul>
 * The pillar runs in a straight voxel line from the closest solid block (within {@link #ANCHOR_RADIUS})
 * to the intercept cell, detouring around the player's hitbox (BFS) when the line would pass through
 * it; with no solid block nearby, a single block goes at the intercept cell.
 */
final class BeaconGuard {
	static final double SPHERE_RADIUS = 1.6;
	static final int ANCHOR_RADIUS = 5;
	/** Ticks of projectile flight predicted ahead (pillar blocks live 10 ticks, so they exist before impact). */
	static final int LOOKAHEAD_TICKS = 8;
	/** Projectiles further than this (blocks) from the player are not considered. */
	static final double SCAN_RADIUS = 64.0;
	/** Extra room around the straight line the detour search may use (blocks). */
	private static final int DETOUR_MARGIN = 3;
	private static final int DETOUR_MAX_NODES = 4096;
	/** Air/fluid inertia applied per tick by vanilla projectiles (approximation for the prediction). */
	private static final double DRAG = 0.99;
	private static final long HANDLED_TTL_TICKS = 200;

	/** "player|projectile" -> expiry tick: projectiles that already got a pillar. */
	private static final Map<String, Long> HANDLED = new HashMap<>();
	/** Pillars whose cells are still being placed (at most MAX_PLACEMENTS_PER_TICK per tick each). */
	private static final List<Pillar> PILLARS = new ArrayList<>();

	/** One pillar's cells still to place, in order. */
	private static final class Pillar {
		final ServerLevel level;
		final UUID player;
		final ArrayDeque<BlockPos> cells;
		/** Damage: the tip (center of the last cell the pillar advanced to), and entities already hit by this pillar. */
		@Nullable Vec3 tip;
		final Set<UUID> hit = new HashSet<>();

		Pillar(ServerLevel level, UUID player, List<BlockPos> cells) {
			this.level = level;
			this.player = player;
			this.cells = new ArrayDeque<>(cells);
		}
	}

	private BeaconGuard() {
	}

	private static boolean guarding(ServerPlayer player) {
		if (!player.isAlive() || player.isSpectator()) {
			return false;
		}
		ArtificeVault vault = ArtificeServer.vault(player);
		return vault != null && vault.active && vault.selected >= 0 && vault.selected < ArtificeVault.SIZE
				&& vault.get(vault.selected).is(Items.BEACON);
	}

	/**
	 * Places up to the per-tick limit of each pillar, re-validating each cell (any block but bedrock/barrier,
	 * see placeTemp; not in the player's hitbox), then damages like the beacon's right-click line: entities
	 * within 0.4 of the path the tip advanced along this placement step take 8 x the length of that path
	 * (distance along the cell centers, so detours count their full length), each entity once per pillar;
	 * the defending player is never hit. The tip starts at the first cell, which therefore does no damage.
	 */
	private static void placePillar(Pillar pillar, ServerPlayer player) {
		int placed = 0;
		List<Vec3> advanced = new ArrayList<>();
		while (placed < ArtificeLineAbility.MAX_PLACEMENTS_PER_TICK && !pillar.cells.isEmpty()) {
			BlockPos cell = pillar.cells.poll();
			advanced.add(Vec3.atCenterOf(cell));
			if (player.getBoundingBox().intersects(new AABB(cell))) {
				continue;
			}
			if (ArtificeLineAbility.placeTemp(pillar.level, player, cell, Blocks.OBSIDIAN.defaultBlockState(), BeaconEffect.PLACE_SOUND, ArtificeLineAbility.PILLAR_DECAY_TICKS)) {
				placed++;
			}
		}
		if (advanced.isEmpty()) {
			return;
		}
		if (pillar.tip == null) {
			pillar.tip = advanced.remove(0);
		}
		double length = 0.0;
		Vec3 from = pillar.tip;
		for (Vec3 to : advanced) {
			length += from.distanceTo(to);
			from = to;
		}
		from = pillar.tip;
		for (Vec3 to : advanced) {
			if (length > 0.0) {
				ArtificeLineAbility.damageAlong(pillar.level, player, from, to, (float) (BeaconEffect.LINE_DAMAGE_PER_BLOCK * length), pillar.hit);
			}
			from = to;
		}
		pillar.tip = from;
	}

	private static void placePillars(MinecraftServer server) {
		Iterator<Pillar> it = PILLARS.iterator();
		while (it.hasNext()) {
			Pillar pillar = it.next();
			ServerPlayer player = server.getPlayerList().getPlayer(pillar.player);
			if (player == null || player.level() != pillar.level) {
				it.remove();
				continue;
			}
			placePillar(pillar, player);
			if (pillar.cells.isEmpty()) {
				it.remove();
			}
		}
	}

	// --- projectiles --------------------------------------------------------------------------

	static void tick(MinecraftServer server) {
		placePillars(server);
		long now = server.getTickCount();
		if (!HANDLED.isEmpty()) {
			HANDLED.values().removeIf(expire -> expire <= now);
		}
		for (ServerPlayer player : List.copyOf(server.getPlayerList().getPlayers())) {
			if (!guarding(player)) {
				continue;
			}
			ServerLevel level = (ServerLevel) player.level();
			AABB hitbox = player.getBoundingBox();
			for (Projectile projectile : level.getEntitiesOfClass(Projectile.class, hitbox.inflate(SCAN_RADIUS),
					p -> p.isAlive() && p.getOwner() != player)) {
				String key = player.getUUID() + "|" + projectile.getUUID();
				if (HANDLED.containsKey(key)) {
					continue;
				}
				Vec3 intercept = predictIntercept(player, projectile);
				if (intercept != null) {
					HANDLED.put(key, now + HANDLED_TTL_TICKS);
					pillar(level, player, intercept);
				}
			}
		}
	}

	/** Where the predicted path crosses the guard sphere, or null when it will not hit the player within the look-ahead. */
	private static @Nullable Vec3 predictIntercept(ServerPlayer player, Projectile projectile) {
		Vec3 velocity = projectile.getDeltaMovement();
		if (velocity.lengthSqr() < 1.0E-4) {
			return null;
		}
		Vec3 center = player.getBoundingBox().getCenter();
		AABB target = player.getBoundingBox().inflate(projectile.getBbWidth() / 2.0);
		double gravity = projectile.isNoGravity() ? 0.0 : projectile.getGravity();
		double r2 = SPHERE_RADIUS * SPHERE_RADIUS;
		Vec3 pos = projectile.position();
		Vec3 crossing = pos.distanceToSqr(center) <= r2 ? pos : null;
		for (int t = 0; t < LOOKAHEAD_TICKS; t++) {
			Vec3 next = pos.add(velocity);
			if (crossing == null) {
				crossing = sphereEntry(pos, next, center, r2);
			}
			if (target.contains(pos) || target.clip(pos, next).isPresent()) {
				return crossing != null ? crossing : pos;
			}
			pos = next;
			velocity = velocity.scale(DRAG).add(0.0, -gravity, 0.0);
		}
		return null;
	}

	/** First point of segment a->b inside the sphere (center, r^2), or null. */
	private static @Nullable Vec3 sphereEntry(Vec3 a, Vec3 b, Vec3 center, double r2) {
		Vec3 d = b.subtract(a);
		Vec3 f = a.subtract(center);
		double qa = d.dot(d);
		if (qa < 1.0E-9) {
			return null;
		}
		double qb = 2.0 * f.dot(d);
		double qc = f.dot(f) - r2;
		double disc = qb * qb - 4.0 * qa * qc;
		if (disc < 0.0) {
			return null;
		}
		double t = (-qb - Math.sqrt(disc)) / (2.0 * qa);
		return t >= 0.0 && t <= 1.0 ? a.add(d.scale(t)) : null;
	}

	// --- instant hits -------------------------------------------------------------------------

	/** LivingIncomingDamageEvent: cancels attacker/direct-source damage and pillars toward the source. */
	static boolean allowDamage(LivingEntity entity, DamageSource source, float amount) {
		if (!(entity instanceof ServerPlayer player)) {
			return true;
		}
		Entity attacker = source.getEntity();
		Entity direct = source.getDirectEntity();
		if ((attacker == null || attacker == player) && (direct == null || direct == player)) {
			return true;
		}
		if (!guarding(player)) {
			return true;
		}
		Vec3 center = player.getBoundingBox().getCenter();
		Vec3 from = direct != null && direct != player ? direct.position().add(0.0, direct.getBbHeight() / 2.0, 0.0)
				: source.getSourcePosition() != null ? source.getSourcePosition()
				: attacker.position().add(0.0, attacker.getBbHeight() / 2.0, 0.0);
		Vec3 dir = from.subtract(center);
		if (dir.lengthSqr() < 1.0E-6) {
			dir = player.getViewVector(1.0F);
		}
		pillar((ServerLevel) player.level(), player, center.add(dir.normalize().scale(SPHERE_RADIUS)));
		return false;
	}

	// --- pillar -------------------------------------------------------------------------------

	private static void pillar(ServerLevel level, ServerPlayer player, Vec3 intercept) {
		AABB hitbox = player.getBoundingBox();
		BlockPos goal = BlockPos.containing(intercept);
		BlockPos anchor = closestSolid(level, intercept, goal);
		List<BlockPos> path;
		if (anchor == null) {
			path = List.of(goal);
		} else {
			path = straight(anchor, goal);
			if (path.stream().anyMatch(cell -> inside(hitbox, cell))) {
				path = detour(anchor, goal, hitbox);
			}
		}
		List<BlockPos> cells = new ArrayList<>();
		for (BlockPos cell : path) {
			if (!inside(hitbox, cell)) {
				cells.add(cell.immutable());
			}
		}
		if (!cells.isEmpty()) {
			// Queued; this tick's share is placed at the end of the server tick (placePillars), then 2 per tick.
			Pillar pillar = new Pillar(level, player.getUUID(), cells);
			PILLARS.add(pillar);
			// Damage can land after the end-of-tick placement; give this tick's share right away then.
			if (level.getServer().getTickCount() == ArtificeServer.CURRENT_TICK_END) {
				placePillar(pillar, player);
				if (pillar.cells.isEmpty()) {
					PILLARS.remove(pillar);
				}
			}
		}
	}

	private static boolean inside(AABB hitbox, BlockPos cell) {
		return hitbox.intersects(new AABB(cell));
	}

	private static boolean solid(ServerLevel level, BlockPos pos) {
		if (!level.isLoaded(pos)) {
			return false;
		}
		BlockState state = level.getBlockState(pos);
		return !state.isAir() && !state.canBeReplaced() && !state.getCollisionShape(level, pos).isEmpty();
	}

	/** The solid block closest to {@code point} within {@link #ANCHOR_RADIUS}, or null. */
	private static @Nullable BlockPos closestSolid(ServerLevel level, Vec3 point, BlockPos goal) {
		BlockPos best = null;
		double bestDist = (double) ANCHOR_RADIUS * ANCHOR_RADIUS;
		BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
		for (int dx = -ANCHOR_RADIUS; dx <= ANCHOR_RADIUS; dx++) {
			for (int dy = -ANCHOR_RADIUS; dy <= ANCHOR_RADIUS; dy++) {
				for (int dz = -ANCHOR_RADIUS; dz <= ANCHOR_RADIUS; dz++) {
					cursor.set(goal.getX() + dx, goal.getY() + dy, goal.getZ() + dz);
					double dist = point.distanceToSqr(Vec3.atCenterOf(cursor));
					if (dist <= bestDist && solid(level, cursor)) {
						bestDist = dist;
						best = cursor.immutable();
					}
				}
			}
		}
		return best;
	}

	/** Face-connected voxel line from (excluding) {@code from} to (including) {@code to}. */
	private static List<BlockPos> straight(BlockPos from, BlockPos to) {
		List<BlockPos> cells = new ArrayList<>();
		Vec3 a = Vec3.atCenterOf(from);
		Vec3 b = Vec3.atCenterOf(to);
		int samples = Math.max(1, (int) Math.ceil(a.distanceTo(b) / 0.05));
		BlockPos last = from;
		for (int i = 1; i <= samples; i++) {
			BlockPos cell = BlockPos.containing(a.lerp(b, (double) i / samples));
			if (!cell.equals(last)) {
				// Fill diagonal steps so the pillar has no gaps (face-connected).
				for (BlockPos fill : connect(last, cell)) {
					cells.add(fill);
				}
				last = cell;
			}
		}
		if (!cells.contains(to) && !to.equals(from)) {
			cells.add(to);
		}
		return cells;
	}

	/** Steps from {@code a} to an adjacent-or-diagonal {@code b} one axis at a time (excluding a). */
	private static List<BlockPos> connect(BlockPos a, BlockPos b) {
		List<BlockPos> out = new ArrayList<>(3);
		BlockPos cur = a;
		if (cur.getX() != b.getX()) {
			cur = new BlockPos(b.getX(), cur.getY(), cur.getZ());
			out.add(cur);
		}
		if (cur.getY() != b.getY()) {
			cur = new BlockPos(cur.getX(), b.getY(), cur.getZ());
			out.add(cur);
		}
		if (cur.getZ() != b.getZ()) {
			cur = new BlockPos(cur.getX(), cur.getY(), b.getZ());
			out.add(cur);
		}
		return out;
	}

	/** Shortest face-connected path from {@code from} to {@code to} avoiding the player's hitbox (BFS). */
	private static List<BlockPos> detour(BlockPos from, BlockPos to, AABB hitbox) {
		if (inside(hitbox, to)) {
			return List.of();
		}
		int minX = Math.min(from.getX(), to.getX()) - DETOUR_MARGIN, maxX = Math.max(from.getX(), to.getX()) + DETOUR_MARGIN;
		int minY = Math.min(from.getY(), to.getY()) - DETOUR_MARGIN, maxY = Math.max(from.getY(), to.getY()) + DETOUR_MARGIN;
		int minZ = Math.min(from.getZ(), to.getZ()) - DETOUR_MARGIN, maxZ = Math.max(from.getZ(), to.getZ()) + DETOUR_MARGIN;
		Map<BlockPos, BlockPos> parent = new HashMap<>();
		ArrayDeque<BlockPos> queue = new ArrayDeque<>();
		parent.put(from, from);
		queue.add(from);
		while (!queue.isEmpty() && parent.size() < DETOUR_MAX_NODES) {
			BlockPos cur = queue.poll();
			if (cur.equals(to)) {
				List<BlockPos> path = new ArrayList<>();
				for (BlockPos p = to; !p.equals(from); p = parent.get(p)) {
					path.add(p);
				}
				Collections.reverse(path);
				return path;
			}
			for (Direction direction : Direction.values()) {
				BlockPos next = cur.relative(direction);
				if (next.getX() < minX || next.getX() > maxX || next.getY() < minY || next.getY() > maxY
						|| next.getZ() < minZ || next.getZ() > maxZ || parent.containsKey(next) || inside(hitbox, next)) {
					continue;
				}
				parent.put(next, cur);
				queue.add(next);
			}
		}
		// No route found: fall back to a single block at the intercept cell.
		return List.of(to);
	}

	static void forget(ServerPlayer player) {
		String prefix = player.getUUID() + "|";
		Iterator<String> it = HANDLED.keySet().iterator();
		while (it.hasNext()) {
			if (it.next().startsWith(prefix)) {
				it.remove();
			}
		}
		PILLARS.removeIf(pillar -> pillar.player.equals(player.getUUID()));
	}

	static void clearPillars() {
		PILLARS.clear();
	}
}
