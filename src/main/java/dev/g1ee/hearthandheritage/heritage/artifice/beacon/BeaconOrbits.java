package dev.g1ee.hearthandheritage.heritage.artifice.beacon;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * A player's orbit store: {@link BeaconOrbitConfig#LOOP_COUNT} loops of up to
 * {@link BeaconOrbitConfig#LOOP_CAPACITY} orbiters. Saved with the player (survives relog,
 * server restart and Artifice being off). The ammo API for future abilities is {@link #takeRandom} /
 * {@link #take}; callers on the server should go through {@code BeaconServer.takeOrbiter} so the
 * change is synced.
 */
public final class BeaconOrbits {
	public static final Codec<BeaconOrbits> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			OrbitLoop.CODEC.listOf().fieldOf("loops").forGetter(o -> o.loops),
			Codec.LONG.optionalFieldOf("next_id", 1L).forGetter(o -> o.nextId)
	).apply(instance, (loops, nextId) -> {
		BeaconOrbits orbits = new BeaconOrbits(loops);
		orbits.nextId = Math.max(nextId, orbits.maxId() + 1);
		orbits.assignMissingIds();
		return orbits;
	}));

	public static final StreamCodec<RegistryFriendlyByteBuf, BeaconOrbits> STREAM_CODEC =
			OrbitLoop.STREAM_CODEC.apply(ByteBufCodecs.list(BeaconOrbitConfig.LOOP_COUNT)).map(BeaconOrbits::new, o -> o.loops);

	private List<OrbitLoop> loops;

	private BeaconOrbits(List<OrbitLoop> loops) {
		List<OrbitLoop> fixed = new ArrayList<>(BeaconOrbitConfig.LOOP_COUNT);
		List<Orbiter> spill = new ArrayList<>();
		Random fallback = new Random();
		for (int i = 0; i < loops.size(); i++) {
			OrbitLoop loop = loops.get(i);
			if (i < BeaconOrbitConfig.LOOP_COUNT) {
				fixed.add(loop);
			} else {
				spill.addAll(loop.orbiters);
			}
		}
		while (fixed.size() < BeaconOrbitConfig.LOOP_COUNT) {
			fixed.add(new OrbitLoop(fallback.nextLong(), 0.0, 0L, List.of()));
		}
		for (int i = 0; i < fixed.size(); i++) {
			fixed.get(i).capacity = BeaconOrbitConfig.LOOP_CAPACITY[Math.min(i, BeaconOrbitConfig.LOOP_CAPACITY.length - 1)];
		}
		// Rings over capacity (older saves had 16 each) or past the ring count: the extras move into free
		// space, innermost ring first; whatever is left is handed back (inventory, then dropped) by the server.
		for (OrbitLoop loop : fixed) {
			while (loop.orbiters.size() > loop.capacity) {
				spill.add(loop.orbiters.remove(loop.orbiters.size() - 1));
			}
		}
		this.loops = fixed;
		this.overflow = new ArrayList<>();
		for (Orbiter orbiter : spill) {
			OrbitLoop free = null;
			for (OrbitLoop loop : fixed) {
				if (loop.hasSpace()) {
					free = loop;
					break;
				}
			}
			if (free != null) {
				free.orbiters.add(orbiter);
			} else {
				this.overflow.add(orbiter);
			}
		}
	}

	/** The next orbiter id handed out by this store (saved; ids are unique per player). */
	private long nextId = 1L;

	/** Orbiters that no longer fit after a config change; the server hands them back to the player. */
	private final List<Orbiter> overflow;

	/** A new, empty store with random per-loop seeds and phases. */
	public static BeaconOrbits create(RandomSource random, long now) {
		List<OrbitLoop> loops = new ArrayList<>();
		for (int i = 0; i < BeaconOrbitConfig.LOOP_COUNT; i++) {
			loops.add(new OrbitLoop(random.nextLong(), random.nextDouble() * Math.PI * 2.0, now, List.of()));
		}
		return new BeaconOrbits(loops);
	}

	/** An empty snapshot (tells clients the player has no orbiters). */
	public static BeaconOrbits empty() {
		List<OrbitLoop> loops = new ArrayList<>();
		for (int i = 0; i < BeaconOrbitConfig.LOOP_COUNT; i++) {
			loops.add(new OrbitLoop(i, 0.0, 0L, List.of()));
		}
		return new BeaconOrbits(loops);
	}

	/**
	 * An independent deep copy: own loop list and orbiter lists, orbiters with copied stacks. Payloads
	 * carry snapshots, because packets are encoded later on the Netty IO thread while the server thread
	 * keeps changing the live store (picking up, using ammo, launching line blocks).
	 */
	public BeaconOrbits snapshot() {
		List<OrbitLoop> copy = new ArrayList<>(this.loops.size());
		for (OrbitLoop loop : this.loops) {
			copy.add(loop.snapshot());
		}
		return new BeaconOrbits(copy);
	}

	private long maxId() {
		long max = 0L;
		for (OrbitLoop loop : this.loops) {
			for (Orbiter orbiter : loop.orbiters) {
				max = Math.max(max, orbiter.id());
			}
		}
		return max;
	}

	private void assignMissingIds() {
		for (OrbitLoop loop : this.loops) {
			for (Orbiter orbiter : loop.orbiters) {
				orbiter.assignId(this.nextId++);
			}
		}
	}

	/** Gives {@code orbiter} a fresh id and starts its entry animation from {@code from} at tick {@code now}. */
	public void markEntry(Orbiter orbiter, Vec3 from, long now) {
		this.assignMissingIds();
		orbiter.assignId(this.nextId++);
		orbiter.startEntry(from, now);
	}

	/** A copy of {@code incoming} (client side), for comparisons before {@link #adoptStructureKeepingPhase}. */
	public static BeaconOrbits copyOf(BeaconOrbits incoming) {
		return incoming.snapshot();
	}

	public List<OrbitLoop> loops() {
		return java.util.Collections.unmodifiableList(this.loops);
	}

	public int size() {
		int n = 0;
		for (OrbitLoop loop : this.loops) {
			n += loop.orbiters.size();
		}
		return n;
	}

	public boolean isEmpty() {
		return this.size() == 0;
	}

	/** True when every loop is full. */
	public boolean isFull() {
		for (OrbitLoop loop : this.loops) {
			if (loop.hasSpace()) {
				return false;
			}
		}
		return true;
	}

	/**
	 * Adds an orbiter to the loop with space that has the smallest base radius (ties: the lower loop
	 * index), so the rings fill up from the closest one outward. Existing orbiters are not moved.
	 * False (nothing added) when all loops are full. {@code random} is unused (kept for callers).
	 */
	public boolean add(Orbiter orbiter, RandomSource random) {
		int best = -1;
		double bestRadius = Double.POSITIVE_INFINITY;
		double[] radii = BeaconOrbitConfig.BASE_RADIUS;
		for (int l = 0; l < this.loops.size(); l++) {
			if (!this.loops.get(l).hasSpace()) {
				continue;
			}
			double r = l < radii.length ? radii[l] : Double.MAX_VALUE;
			if (r < bestRadius) {
				best = l;
				bestRadius = r;
			}
		}
		if (best < 0) {
			return false;
		}
		this.loops.get(best).orbiters.add(orbiter);
		return true;
	}

	/** Removes and returns a random orbiter (any loop), or null when there are none. */
	public @Nullable Orbiter takeRandom(RandomSource random) {
		int total = this.size();
		if (total == 0) {
			return null;
		}
		int pick = random.nextInt(total);
		for (OrbitLoop loop : this.loops) {
			if (pick < loop.orbiters.size()) {
				return loop.orbiters.remove(pick);
			}
			pick -= loop.orbiters.size();
		}
		return null;
	}

	/** Removes and returns orbiter {@code index} of loop {@code loop}, or null when out of range. */
	public @Nullable Orbiter take(int loop, int index) {
		if (loop < 0 || loop >= this.loops.size()) {
			return null;
		}
		List<Orbiter> orbiters = this.loops.get(loop).orbiters;
		return index >= 0 && index < orbiters.size() ? orbiters.remove(index) : null;
	}

	/** Removes and returns every orbiter (and any overflow). */
	public List<Orbiter> takeAll() {
		List<Orbiter> all = new ArrayList<>(this.overflow);
		this.overflow.clear();
		for (OrbitLoop loop : this.loops) {
			all.addAll(loop.orbiters);
			loop.orbiters.clear();
		}
		return all;
	}

	/** Removes and returns the orbiters that did not fit after a config change. */
	public List<Orbiter> takeOverflow() {
		List<Orbiter> out = new ArrayList<>(this.overflow);
		this.overflow.clear();
		return out;
	}

	/**
	 * Client side: replaces this store's structure (seeds, orbiters) with {@code incoming}'s, but keeps the
	 * client's own integrated spin angle and clock of every loop whose seed is unchanged, so sync packets
	 * never snap or reset the client's phase. Loops whose seed changed take the incoming phase.
	 * Returns, per loop, whether the client phase was kept.
	 */
	public boolean[] adoptStructureKeepingPhase(BeaconOrbits incoming) {
		boolean[] kept = new boolean[incoming.loops.size()];
		List<OrbitLoop> result = new ArrayList<>(incoming.loops.size());
		for (int i = 0; i < incoming.loops.size(); i++) {
			OrbitLoop in = incoming.loops.get(i);
			OrbitLoop copy = in.snapshot();
			if (i < this.loops.size() && this.loops.get(i).seed == in.seed) {
				OrbitLoop mine = this.loops.get(i);
				copy.angle = mine.angle;
				copy.angleTick = mine.angleTick;
				kept[i] = true;
			}
			result.add(copy);
		}
		this.loops = result;
		return kept;
	}

	public void advanceTo(long now) {
		for (int i = 0; i < this.loops.size(); i++) {
			this.loops.get(i).advanceTo(i, now);
		}
	}
}
