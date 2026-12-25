package dev.g1ee.hearthandheritage.test;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import dev.g1ee.hearthandheritage.worldheart.TimeGrab;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Real mobs shooting at each other: their shots hang in the air inside the cube, move with it, and still hit afterwards. */
public final class ClientFrozenShotTest implements FabricClientGameTest {
	private static final AABB AROUND = new AABB(-60, -64, -40, 60, 20, 80);
	private static final BlockPos AWAY = new BlockPos(0, 0, 26);
	/** Who shoots, and at whom. */
	private static final Map<String, String> FIGHTS = new LinkedHashMap<>();

	static {
		FIGHTS.put("skeleton", "iron_golem");
		FIGHTS.put("blaze", "iron_golem");
		FIGHTS.put("ghast", "iron_golem");
		FIGHTS.put("breeze", "iron_golem");
		FIGHTS.put("pillager", "iron_golem");
		FIGHTS.put("witch", "iron_golem");
		FIGHTS.put("shulker", "iron_golem");
		FIGHTS.put("llama", "iron_golem");
		FIGHTS.put("snow_golem", "blaze");
		// Last, because it darkens the sky for a while.
		FIGHTS.put("wither", "iron_golem");
	}

	/** Everything there is about a fight that must not change. */
	private record Fight(Map<Integer, Vec3> shots, float health) {
	}

	private static Fight fight(ServerLevel level) {
		LivingEntity target = target(level);
		return new Fight(shots(level), target == null ? 0 : target.getHealth());
	}

	private static Map<Integer, Vec3> shots(Level level) {
		Map<Integer, Vec3> shots = new TreeMap<>();
		level.getEntitiesOfClass(Projectile.class, AROUND).forEach(shot -> shots.put(shot.getId(), shot.position()));
		return shots;
	}

	private static LivingEntity target(ServerLevel level) {
		return level.getEntitiesOfClass(LivingEntity.class, AROUND, entity -> entity.entityTags().contains("target")).stream().findFirst().orElse(null);
	}

	private static void aim(ServerLevel level) {
		LivingEntity target = target(level);
		level.getEntitiesOfClass(Mob.class, AROUND, mob -> mob.entityTags().contains("shooter")).forEach(mob -> mob.setTarget(target));
	}

	/** Shots well on their way, not just leaving the bow and not about to hit. */
	private static boolean isUnderWay(ServerLevel level) {
		LivingEntity target = target(level);
		return target != null && level.getEntitiesOfClass(Projectile.class, AROUND).stream()
				.anyMatch(shot -> shot.tickCount >= 3 && shot.getDeltaMovement().length() > 0.05 && shot.distanceTo(target) > 2.5);
	}

	@Override
	public void runTest(ClientGameTestContext context) {
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			TestServerContext server = world.getServer();
			server.runCommand("gamemode creative @a");
			server.runCommand("gamerule spawn_mobs false");
			server.runCommand("gamerule mob_griefing false");
			server.runCommand("gamerule advance_time false");
			server.runCommand("time set 6000");
			server.runCommand("difficulty normal");
			server.runCommand("tp @a 0.5 -56 0.5 0 10");
			world.getClientLevel().waitForChunksRender();
			ClientTimeGrabTest.giveWorldHeart(context, server);
			context.runOnClient(client -> client.options.hideGui = true);
			List<String> wrong = new ArrayList<>();
			FIGHTS.forEach((shooter, target) -> {
				String problem = run(context, server, shooter, target);
				HearthAndHeritage.LOGGER.info("Structure {}: {}", shooter, problem == null ? "fine" : problem);
				if (problem != null) {
					wrong.add(shooter + " " + problem);
				}
				server.runOnServer(s -> TimeGrab.cancel(s.getPlayerList().getPlayers().getFirst()));
				// Not killed, because that would leave smoke behind the next cube.
				server.runOnServer(s -> s.overworld().getEntitiesOfClass(Entity.class, AROUND, entity -> !(entity instanceof Player)).forEach(Entity::discard));
				context.waitTicks(3);
				context.runOnClient(client -> client.particleEngine.clearParticles());
			});
			if (!wrong.isEmpty()) {
				throw new AssertionError(wrong.toString());
			}
			context.runOnClient(client -> client.options.hideGui = false);
		}
	}

	private static String run(ClientGameTestContext context, TestServerContext server, String shooter, String target) {
		String held = switch (shooter) {
			case "skeleton" -> ",equipment:{mainhand:{id:\"minecraft:bow\"},head:{id:\"minecraft:iron_helmet\"}}";
			case "pillager" -> ",equipment:{mainhand:{id:\"minecraft:crossbow\"}}";
			default -> "";
		};
		// Blazes often miss, so there is a wall behind the target for a shot to end at.
		server.runCommand("fill 9 -60 6 9 -50 20 stone");
		server.runCommand("summon " + target + " 5.5 -60 12.5 {NoAI:1b,Silent:1b,Tags:[\"target\"]}");
		server.runCommand("summon " + shooter + " -4.5 -60 12.5 {PersistenceRequired:1b,Tags:[\"shooter\"]" + held + "}");
		boolean shot = false;
		for (int i = 0; i < 300 && !shot; i++) {
			shot = server.computeOnServer(s -> {
				aim(s.overworld());
				boolean underWay = isUnderWay(s.overworld());
				if (underWay) {
					// At once, because a bolt can hit within the next tick.
					ClientTimeGrabTest.hold(s, new Vec3(0.5, -48.2, 14.5), 12.4);
				}
				return underWay;
			});
			context.waitTick();
		}
		if (!shot) {
			return "does not shoot";
		}
		context.waitTicks(4);
		Fight before = server.computeOnServer(s -> fight(s.overworld()));
		Map<Integer, Vec3> seen = context.computeOnClient(client -> shots(client.level));
		Path first = context.takeScreenshot("shots_" + shooter + "_1");
		context.waitTicks(40);
		int pixels = ClientTimeGrabTest.differentPixels(first, context.takeScreenshot("shots_" + shooter + "_2"));
		Fight still = server.computeOnServer(s -> fight(s.overworld()));
		if (before.shots.isEmpty() || !still.equals(before)) {
			return "went from " + before + " to " + still;
		}
		if (!context.computeOnClient(client -> shots(client.level)).equals(seen) || !seen.keySet().equals(before.shots.keySet())) {
			return "on the client went from " + seen + " to " + context.computeOnClient(client -> shots(client.level)) + ", the server has " + before.shots;
		}
		double off = before.shots.entrySet().stream().mapToDouble(entry -> entry.getValue().distanceTo(seen.get(entry.getKey()))).max().orElse(0);
		// The sky behind the cube gets darker because of a wither.
		if (pixels > 0 && !shooter.equals("wither")) {
			return "still changes " + pixels + " pixels";
		}
		ClientTimeGrabTest.swap(context, server, AWAY);
		context.waitTicks(1);
		Map<Integer, Vec3> swapped = server.computeOnServer(s -> shots(s.overworld()));
		for (var entry : swapped.entrySet()) {
			Vec3 from = before.shots.get(entry.getKey());
			if (from != null && entry.getValue().distanceTo(from.add(Vec3.atLowerCornerOf(AWAY))) > 6) {
				return "left a shot behind: from " + from + " to " + entry.getValue();
			}
		}
		context.takeScreenshot("shots_" + shooter + "_swapped");
		boolean hit = false;
		for (int i = 0; i < 100 && !hit; i++) {
			context.waitTick();
			hit = server.computeOnServer(s -> {
				Entity one = target(s.overworld());
				return one == null || fight(s.overworld()).health < before.health || before.shots.keySet().stream().allMatch(id -> s.overworld().getEntity(id) == null);
			});
		}
		HearthAndHeritage.LOGGER.info("Structure {} had {} shots in the air, seen up to {} blocks off, health from {} to {}", shooter, before.shots.size(), off, before.health,
				server.computeOnServer(s -> fight(s.overworld()).health));
		return hit ? null : "never hit anything after the swap";
	}
}
