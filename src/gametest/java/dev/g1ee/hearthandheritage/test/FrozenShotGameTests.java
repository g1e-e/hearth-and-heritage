package dev.g1ee.hearthandheritage.test;

import dev.g1ee.hearthandheritage.timefreeze.BoxSwap;
import dev.g1ee.hearthandheritage.timefreeze.FreezeBox;
import dev.g1ee.hearthandheritage.timefreeze.HeldTime;
import dev.g1ee.hearthandheritage.timefreeze.TimeFreeze;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.pig.Pig;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static dev.g1ee.hearthandheritage.test.TestHelpers.check;
import static dev.g1ee.hearthandheritage.test.TestHelpers.player;
import static dev.g1ee.hearthandheritage.test.TestHelpers.remove;

/** What is shot, thrown or spat: it hangs in the air inside the cube, and hits what is in its way afterwards. */
public final class FrozenShotGameTests {
	private static final List<EntityType<?>> SHOTS = List.of(EntityType.ARROW, EntityType.SPECTRAL_ARROW, EntityType.TRIDENT, EntityType.SMALL_FIREBALL, EntityType.FIREBALL,
			EntityType.DRAGON_FIREBALL, EntityType.WITHER_SKULL, EntityType.WIND_CHARGE, EntityType.BREEZE_WIND_CHARGE, EntityType.SHULKER_BULLET, EntityType.LLAMA_SPIT,
			EntityType.SNOWBALL, EntityType.EGG, EntityType.ENDER_PEARL, EntityType.EXPERIENCE_BOTTLE, EntityType.SPLASH_POTION, EntityType.LINGERING_POTION);

	private record Shot(Vec3 at, Vec3 motion, int age) {
		static Shot of(Entity entity) {
			return new Shot(entity.position(), entity.getDeltaMovement(), entity.tickCount);
		}
	}

	private static FreezeBox box(GameTestHelper helper, Vec3 center, double half) {
		return new FreezeBox(helper.absoluteVec(center), new Vec3(0, 0, 1), new Vec3(1, 0, 0), half);
	}

	private static UUID freeze(GameTestHelper helper, FreezeBox box) {
		UUID owner = UUID.randomUUID();
		TimeFreeze.boxes(helper.getLevel()).put(owner, box);
		return owner;
	}

	private static void unfreeze(GameTestHelper helper, UUID owner) {
		TimeFreeze.boxes(helper.getLevel()).remove(owner);
		HeldTime.release(helper.getLevel());
	}

	private static Entity shoot(GameTestHelper helper, EntityType<?> type, Vec3 from, Vec3 motion) {
		Entity shot = type.create(helper.getLevel(), EntitySpawnReason.COMMAND);
		check(helper, shot != null, "no " + type);
		shot.setPos(helper.absoluteVec(from));
		shot.setDeltaMovement(motion);
		helper.getLevel().addFreshEntity(shot);
		return shot;
	}

	@GameTest(maxTicks = 80)
	public void everyShotHangsInTheAir(GameTestHelper helper) {
		List<Entity> shots = new ArrayList<>();
		for (int i = 0; i < SHOTS.size(); i++) {
			shots.add(shoot(helper, SHOTS.get(i), new Vec3(1 + i % 6, 3 + i / 6 * 1.5, 1), new Vec3(0, 0.05, 0.3)));
		}
		// On its own, because one from nowhere goes off at once.
		Entity rocket = new FireworkRocketEntity(helper.getLevel(), null, helper.absoluteVec(new Vec3(4, 2, 4)).x, helper.absoluteVec(new Vec3(4, 2, 4)).y,
				helper.absoluteVec(new Vec3(4, 2, 4)).z, new ItemStack(Items.FIREWORK_ROCKET));
		helper.getLevel().addFreshEntity(rocket);
		shots.add(rocket);
		helper.runAfterDelay(3, () -> {
			Map<Entity, Shot> before = new LinkedHashMap<>();
			shots.forEach(shot -> {
				check(helper, !shot.isRemoved(), shot.getType() + " is gone before anything was frozen");
				before.put(shot, Shot.of(shot));
			});
			UUID owner = freeze(helper, box(helper, new Vec3(4, 4, 4), 5));
			helper.runAfterDelay(30, () -> {
				before.forEach((shot, then) -> check(helper, !shot.isRemoved() && Shot.of(shot).equals(then), shot.getType() + " went from " + then + " to " + Shot.of(shot)));
				unfreeze(helper, owner);
				helper.runAfterDelay(2, () -> {
					before.forEach((shot, then) -> check(helper, shot.isRemoved() || shot.position().distanceTo(then.at) > 0.1, shot.getType() + " still hangs in the air"));
					shots.forEach(Entity::discard);
					helper.succeed();
				});
			});
		});
	}

	/** An arrow is faster than a small cube is wide. It may not jump over the edge, or over the whole cube. */
	@GameTest(maxTicks = 80)
	public void shotsFromOutsideStopAtTheEdge(GameTestHelper helper) {
		Pig pig = helper.spawnWithNoFreeWill(EntityType.PIG, new BlockPos(3, 2, 6));
		helper.setBlock(new BlockPos(3, 1, 6), Blocks.STONE);
		float health = pig.getHealth();
		UUID owner = freeze(helper, box(helper, new Vec3(3.5, 2.5, 6.5), 1.0));
		helper.runAfterDelay(2, () -> {
			Entity arrow = shoot(helper, EntityType.ARROW, new Vec3(3.5, 2.6, 1.0), new Vec3(0, 0, 7));
			helper.runAfterDelay(20, () -> {
				Vec3 at = helper.relativeVec(arrow.position());
				check(helper, !arrow.isRemoved() && pig.getHealth() == health, "the arrow hit the frozen pig");
				check(helper, at.z > 5 && at.z < 6, "the arrow is at " + at);
				check(helper, arrow.getDeltaMovement().z > 6, "the arrow lost its speed");
				unfreeze(helper, owner);
				helper.runAfterDelay(5, () -> {
					check(helper, pig.getHealth() < health || pig.isDeadOrDying(), "the arrow did not hit the pig afterwards");
					helper.succeed();
				});
			});
		});
	}

	@GameTest(maxTicks = 80)
	public void whatIsInFrontOfTheEdgeIsStillHit(GameTestHelper helper) {
		Pig pig = helper.spawnWithNoFreeWill(EntityType.PIG, new BlockPos(3, 2, 3));
		float health = pig.getHealth();
		helper.setBlock(new BlockPos(3, 1, 3), Blocks.STONE);
		helper.setBlock(new BlockPos(5, 2, 3), Blocks.STONE);
		UUID owner = freeze(helper, box(helper, new Vec3(4, 2.5, 6.5), 2.0));
		helper.runAfterDelay(2, () -> {
			shoot(helper, EntityType.ARROW, new Vec3(3.5, 2.6, 1.0), new Vec3(0, 0, 7));
			Entity other = shoot(helper, EntityType.ARROW, new Vec3(5.5, 2.6, 1.0), new Vec3(0, 0, 7));
			helper.runAfterDelay(5, () -> {
				check(helper, pig.getHealth() < health || pig.isDeadOrDying(), "the arrow went through the pig");
				check(helper, helper.relativeVec(other.position()).z < 3.2, "the arrow went through the stone");
				unfreeze(helper, owner);
				helper.succeed();
			});
		});
	}

	/** A shot goes along with the cube, and is as fast as before over there. */
	@GameTest(maxTicks = 80)
	public void shotsFlyOnAfterTheSwap(GameTestHelper helper) {
		Vec3i by = new Vec3i(4, 0, 0);
		Pig pig = helper.spawnWithNoFreeWill(EntityType.PIG, new BlockPos(5, 2, 6));
		helper.setBlock(new BlockPos(5, 1, 6), Blocks.STONE);
		float health = pig.getHealth();
		Entity fireball = shoot(helper, EntityType.SMALL_FIREBALL, new Vec3(1.5, 2.3, 1.0), new Vec3(0, 0, 0.3));
		// One that is stuck in a block, which goes along too.
		BlockPos wall = new BlockPos(2, 2, 3);
		helper.setBlock(wall, Blocks.OAK_PLANKS);
		Entity stuck = shoot(helper, EntityType.ARROW, new Vec3(2.5, 2.6, 1.0), new Vec3(0, 0, 1.5));
		helper.runAfterDelay(4, () -> {
			FreezeBox box = box(helper, new Vec3(1.5, 2.5, 2.5), 1.5);
			UUID owner = freeze(helper, box);
			Shot before = Shot.of(fireball);
			Vec3 stuckAt = stuck.position();
			helper.runAfterDelay(10, () -> {
				ServerPlayer player = player(helper);
				BoxSwap swap = new BoxSwap(helper.getLevel(), player, box, by);
				swap.run();
				TimeFreeze.boxes(helper.getLevel()).remove(owner);
				swap.settle();
				HeldTime.release(helper.getLevel());
				remove(helper, player);
				check(helper, fireball.position().distanceTo(before.at.add(4, 0, 0)) < 1.0E-6, "the fireball went from " + before.at + " to " + fireball.position());
				check(helper, fireball.getDeltaMovement().equals(before.motion), "the fireball flew at " + before.motion + " and now at " + fireball.getDeltaMovement());
				helper.runAfterDelay(20, () -> {
					check(helper, fireball.isRemoved() && pig.getHealth() < health, "the fireball did not hit the pig on the other side");
					helper.assertBlockPresent(Blocks.OAK_PLANKS, wall.offset(by));
					check(helper, !stuck.isRemoved() && stuck.position().distanceTo(stuckAt.add(4, 0, 0)) < 1.0E-3, "the arrow in the planks went from " + stuckAt + " to " + stuck.position());
					helper.succeed();
				});
			});
		});
	}
}
