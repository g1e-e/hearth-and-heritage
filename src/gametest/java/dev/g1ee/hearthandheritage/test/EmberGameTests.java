package dev.g1ee.hearthandheritage.test;

import dev.g1ee.hearthandheritage.ability.AbilityServer;
import dev.g1ee.hearthandheritage.ember.Ember;
import dev.g1ee.hearthandheritage.ember.EmberServer;
import dev.g1ee.hearthandheritage.ember.FuelEating;
import dev.g1ee.hearthandheritage.ember.SoulEmber;
import dev.g1ee.hearthandheritage.heritage.HeritageServer;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;

import java.util.function.Consumer;

import static dev.g1ee.hearthandheritage.test.TestHelpers.check;
import static dev.g1ee.hearthandheritage.test.TestHelpers.player;
import static dev.g1ee.hearthandheritage.test.TestHelpers.remove;

/** Eating fuel, what being ignited does, and what the flame does to blocks and mobs. */
public final class EmberGameTests {
	/** In front of the player at the height of their eyes. */
	private static final BlockPos TARGET = new BlockPos(1, 2, 4);

	private static ServerPlayer ember(GameTestHelper helper, int fuel) {
		ServerPlayer player = player(helper);
		HeritageServer.setHeritageForTest(player, Ember.ID);
		EmberServer.setFuelForTest(player, fuel);
		Vec3 feet = helper.absoluteVec(new Vec3(1.5, 1.0, 1.5));
		player.snapTo(feet.x, feet.y, feet.z);
		Vec3 to = helper.absoluteVec(Vec3.atCenterOf(TARGET)).subtract(player.getEyePosition());
		player.setYRot((float) Math.toDegrees(Math.atan2(-to.x, to.z)));
		player.setXRot((float) -Math.toDegrees(Math.atan2(to.y, to.horizontalDistance())));
		player.setNoGravity(true);
		return player;
	}

	private static ItemStack eat(ServerPlayer player, ItemStack stack) {
		player.setItemInHand(InteractionHand.MAIN_HAND, stack);
		stack.use(player.level(), player, InteractionHand.MAIN_HAND);
		if (!FuelEating.isEating(player)) {
			return stack;
		}
		ItemStack left = stack.finishUsingItem(player.level(), player);
		player.stopUsingItem();
		return left;
	}

	/** Breathes at the target for a second and then runs the checks. */
	private static void breathe(GameTestHelper helper, ServerPlayer player, Consumer<ServerPlayer> then) {
		AbilityServer.pressButtonForTest(player);
		helper.runAfterDelay(20, () -> {
			try {
				check(helper, Ember.breath(player).isPresent(), "not breathing fire");
				then.accept(player);
				helper.succeed();
			} finally {
				remove(helper, player);
			}
		});
	}

	private static AbstractFurnaceBlockEntity furnace(GameTestHelper helper) {
		return helper.getBlockEntity(TARGET, AbstractFurnaceBlockEntity.class);
	}

	private static CompoundTag saved(GameTestHelper helper) {
		return furnace(helper).saveWithoutMetadata(helper.getLevel().registryAccess());
	}

	@GameTest(maxTicks = 60)
	public void eatsFuelAndStacksIt(GameTestHelper helper) {
		ServerPlayer player = ember(helper, 0);
		try {
			ItemStack coal = eat(player, new ItemStack(Items.COAL, 3));
			check(helper, coal.getCount() == 2, "coal left: " + coal);
			check(helper, EmberServer.fuel(player) == 1600, "one coal gave " + EmberServer.fuel(player));
			eat(player, new ItemStack(Items.OAK_PLANKS));
			check(helper, EmberServer.fuel(player) == 1900, "coal and planks gave " + EmberServer.fuel(player));
			ItemStack bucket = eat(player, new ItemStack(Items.LAVA_BUCKET));
			check(helper, bucket.is(Items.BUCKET), "the lava bucket left " + bucket);
			check(helper, EmberServer.fuel(player) == 21900, "lava added up to " + EmberServer.fuel(player));
			eat(player, new ItemStack(Items.BOW));
			check(helper, EmberServer.fuel(player) == 22200, "a bow without arrows was not eaten");
			eat(player, new ItemStack(Items.STONE));
			check(helper, EmberServer.fuel(player) == 22200, "stone was eaten");
			helper.succeed();
		} finally {
			remove(helper, player);
		}
	}

	@GameTest(maxTicks = 60)
	public void itemsWithTheirOwnUseKeepIt(GameTestHelper helper) {
		ServerPlayer player = ember(helper, 0);
		try {
			player.getInventory().setItem(5, new ItemStack(Items.ARROW));
			ItemStack bow = new ItemStack(Items.BOW);
			player.setItemInHand(InteractionHand.MAIN_HAND, bow);
			bow.use(player.level(), player, InteractionHand.MAIN_HAND);
			check(helper, player.isUsingItem() && !FuelEating.isEating(player), "a bow with arrows does not draw");
			player.stopUsingItem();
			player.setShiftKeyDown(true);
			eat(player, new ItemStack(Items.FISHING_ROD));
			check(helper, EmberServer.fuel(player) == 300, "a fishing rod was not eaten while crouching");
			helper.succeed();
		} finally {
			remove(helper, player);
		}
	}

	@GameTest(maxTicks = 60)
	public void othersCannotEatFuel(GameTestHelper helper) {
		ServerPlayer player = player(helper);
		try {
			HeritageServer.setHeritageForTest(player, null);
			check(helper, eat(player, new ItemStack(Items.COAL)).getCount() == 1, "ate coal without being an Ember");
			helper.succeed();
		} finally {
			remove(helper, player);
		}
	}

	@GameTest(maxTicks = 60)
	public void ignitedBuffsAndFeedsUntilItRunsOut(GameTestHelper helper) {
		ServerPlayer player = ember(helper, 30);
		player.getFoodData().setFoodLevel(5);
		double damage = player.getAttributeValue(Attributes.ATTACK_DAMAGE);
		double mining = player.getAttributeValue(Attributes.BLOCK_BREAK_SPEED);
		double jump = player.getAttributeValue(Attributes.JUMP_STRENGTH);
		helper.runAfterDelay(5, () -> {
			check(helper, player.getAttributeValue(Attributes.ATTACK_DAMAGE) > damage, "no more damage");
			check(helper, player.getAttributeValue(Attributes.BLOCK_BREAK_SPEED) > mining, "no faster mining");
			check(helper, player.getAttributeValue(Attributes.JUMP_STRENGTH) > jump, "no higher jump");
			check(helper, player.getActiveEffects().isEmpty(), "has a potion effect");
			check(helper, player.getFoodData().getFoodLevel() == 20 && player.getFoodData().getSaturationLevel() >= 20.0F, "not full");
		});
		helper.runAfterDelay(40, () -> {
			try {
				check(helper, EmberServer.fuel(player) == 0, "still burning");
				check(helper, player.getAttributeValue(Attributes.ATTACK_DAMAGE) == damage && player.getAttributeValue(Attributes.JUMP_STRENGTH) == jump
						&& player.getAttributeValue(Attributes.BLOCK_BREAK_SPEED) == mining, "the buff stayed");
				helper.succeed();
			} finally {
				remove(helper, player);
			}
		});
	}

	@GameTest(maxTicks = 60)
	public void breathingBurnsTwiceAsMuch(GameTestHelper helper) {
		ServerPlayer player = ember(helper, 1000);
		int[] before = new int[2];
		helper.runAfterDelay(5, () -> before[0] = EmberServer.fuel(player));
		helper.runAfterDelay(15, () -> {
			check(helper, before[0] - EmberServer.fuel(player) == 10, "burned " + (before[0] - EmberServer.fuel(player)) + " in 10 ticks");
			AbilityServer.pressButtonForTest(player);
		});
		helper.runAfterDelay(20, () -> before[1] = EmberServer.fuel(player));
		helper.runAfterDelay(30, () -> {
			check(helper, before[1] - EmberServer.fuel(player) == 20, "burned " + (before[1] - EmberServer.fuel(player)) + " in 10 ticks of breathing");
			AbilityServer.releaseButtonForTest(player);
		});
		helper.runAfterDelay(33, () -> {
			try {
				check(helper, Ember.breath(player).isEmpty(), "still breathing after letting go");
				helper.succeed();
			} finally {
				remove(helper, player);
			}
		});
	}

	@GameTest(maxTicks = 60)
	public void aTapIsAShortPuff(GameTestHelper helper) {
		ServerPlayer player = ember(helper, 1000);
		AbilityServer.pressButtonForTest(player);
		AbilityServer.releaseButtonForTest(player);
		helper.runAfterDelay(4, () -> check(helper, Ember.breath(player).isPresent(), "a tap did nothing"));
		helper.runAfterDelay(14, () -> {
			try {
				check(helper, Ember.breath(player).isEmpty(), "a tap went on");
				helper.succeed();
			} finally {
				remove(helper, player);
			}
		});
	}

	@GameTest(maxTicks = 60)
	public void furnaceBurnsForTheFuelThatIsLeft(GameTestHelper helper) {
		helper.setBlock(TARGET, Blocks.FURNACE.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH));
		breathe(helper, ember(helper, 1000), player -> {
			helper.assertBlockProperty(TARGET, BlockStateProperties.LIT, true);
			int lit = saved(helper).getIntOr("lit_time_remaining", 0);
			check(helper, lit > 900 && lit < 1000, "lit for " + lit);
		});
	}

	/** Vanilla saves the time as a short, which ends at 32767. */
	@GameTest(maxTicks = 60)
	public void furnaceBurnsForHours(GameTestHelper helper) {
		helper.setBlock(TARGET, Blocks.SMOKER);
		breathe(helper, ember(helper, 200_000), player -> {
			CompoundTag tag = saved(helper);
			int lit = tag.getIntOr("lit_time_remaining", 0) + tag.getIntOr("hearth_and_heritage:more_lit_time", 0);
			check(helper, tag.getIntOr("lit_time_remaining", 0) > 0 && lit > 199_900 && lit < 200_000, "lit for " + lit + ": " + tag);
		});
	}

	private static void lights(GameTestHelper helper, Block block) {
		helper.setBlock(TARGET.below(), Blocks.STONE);
		helper.setBlock(TARGET, block.defaultBlockState().setValue(BlockStateProperties.LIT, false));
		ServerPlayer player = ember(helper, 1000);
		if (block != Blocks.CAMPFIRE) {
			player.setXRot(player.getXRot() + 6.0F); // candles are low
		} else {
			player.setXRot(player.getXRot() + 4.0F);
		}
		breathe(helper, player, p -> helper.assertBlockProperty(TARGET, BlockStateProperties.LIT, true));
	}

	@GameTest(maxTicks = 60)
	public void lightsCampfire(GameTestHelper helper) {
		lights(helper, Blocks.CAMPFIRE);
	}

	@GameTest(maxTicks = 60)
	public void lightsCandle(GameTestHelper helper) {
		lights(helper, Blocks.CANDLE);
	}

	@GameTest(maxTicks = 60)
	public void lightsTnt(GameTestHelper helper) {
		helper.setBlock(TARGET, Blocks.TNT);
		breathe(helper, ember(helper, 1000), player -> {
			helper.assertBlockPresent(Blocks.AIR, TARGET);
			helper.killAllEntities();
		});
	}

	@GameTest(maxTicks = 60)
	public void sparkLightsNothing(GameTestHelper helper) {
		BlockPos near = new BlockPos(1, 2, 3);
		helper.setBlock(near, Blocks.TNT);
		breathe(helper, ember(helper, 0), player -> helper.assertBlockPresent(Blocks.TNT, near));
	}

	@GameTest(maxTicks = 60)
	public void leavesNoFireAndKeepsPots(GameTestHelper helper) {
		helper.setBlock(TARGET, Blocks.DECORATED_POT);
		helper.setBlock(TARGET.below(), Blocks.OAK_PLANKS);
		helper.setBlock(TARGET.south(), Blocks.OAK_PLANKS);
		breathe(helper, ember(helper, 1000), player -> {
			check(helper, saved(helper, TARGET).get("item") == null, "the pot took something: " + saved(helper, TARGET));
			BlockPos.betweenClosed(new BlockPos(0, 1, 2), new BlockPos(3, 4, 6)).forEach(pos ->
					check(helper, !helper.getBlockState(pos).is(net.minecraft.tags.BlockTags.FIRE), "fire at " + pos));
		});
	}

	private static CompoundTag saved(GameTestHelper helper, BlockPos pos) {
		return helper.getLevel().getBlockEntity(helper.absolutePos(pos)).saveWithoutMetadata(helper.getLevel().registryAccess());
	}

	/** Aimed at the opening of the frame, not at the frame. */
	@GameTest(maxTicks = 60)
	public void lightsNetherPortal(GameTestHelper helper) {
		for (int x = 0; x <= 3; x++) {
			for (int y = 1; y <= 5; y++) {
				if (x == 0 || x == 3 || y == 1 || y == 5) {
					helper.setBlock(new BlockPos(x, y, 4), Blocks.OBSIDIAN);
				}
			}
		}
		breathe(helper, ember(helper, 1000), player -> helper.assertBlockPresent(Blocks.NETHER_PORTAL, TARGET));
	}

	@GameTest(maxTicks = 60)
	public void burnsMobs(GameTestHelper helper) {
		Cow cow = helper.spawnWithNoFreeWill(EntityType.COW, new Vec3(1.5, 1.0, 4.0));
		cow.setNoGravity(true);
		float health = cow.getHealth();
		breathe(helper, ember(helper, 1000), player -> {
			check(helper, cow.isOnFire(), "the cow is not burning");
			check(helper, cow.getHealth() <= health - 4.0F, "the cow has " + cow.getHealth() + " of " + health);
			check(helper, cow.getLastHurtByMob() == player, "nobody is to blame");
			cow.discard();
		});
	}

	// --- Soul Ember -------------------------------------------------------------------------------

	private static ServerPlayer soulEmber(GameTestHelper helper, int fuel) {
		ServerPlayer player = ember(helper, fuel);
		SoulEmber.evolveForTest(player);
		return player;
	}

	@GameTest(maxTicks = 60)
	public void evolvesInASoulSandValley(GameTestHelper helper) {
		helper.setBiome(Biomes.SOUL_SAND_VALLEY);
		ServerPlayer player = ember(helper, 2000);
		SoulEmber.setProgressForTest(player, SoulEmber.EVOLVE_TICKS - 10);
		helper.runAfterDelay(5, () -> check(helper, !Ember.isSoul(player), "evolved too soon"));
		helper.runAfterDelay(15, () -> {
			check(helper, Ember.isSoul(player), "did not evolve, at " + SoulEmber.progress(player));
			int fuel = EmberServer.fuel(player);
			check(helper, fuel > 3900 && fuel < 4000, "the fuel left was not doubled: " + fuel);
			eat(player, new ItemStack(Items.COAL));
			check(helper, EmberServer.fuel(player) == fuel + 3200, "coal gave " + (EmberServer.fuel(player) - fuel));
			player.hurtServer(helper.getLevel(), player.damageSources().genericKill(), Float.MAX_VALUE);
			ServerPlayer respawned = helper.getLevel().getServer().getPlayerList().respawn(player, false, Entity.RemovalReason.KILLED);
			try {
				check(helper, Ember.isSoul(respawned), "death took the evolution");
				helper.succeed();
			} finally {
				remove(helper, respawned);
			}
		});
	}

	@GameTest(maxTicks = 60)
	public void evolvingStartsOverOutsideTheValley(GameTestHelper helper) {
		ServerPlayer player = ember(helper, 2000);
		SoulEmber.setProgressForTest(player, SoulEmber.EVOLVE_TICKS - 10);
		helper.runAfterDelay(15, () -> {
			try {
				check(helper, !Ember.isSoul(player) && SoulEmber.progress(player) == 0, "kept " + SoulEmber.progress(player));
				helper.succeed();
			} finally {
				remove(helper, player);
			}
		});
	}

	@GameTest(maxTicks = 60)
	public void evolvingStartsOverWithoutFuel(GameTestHelper helper) {
		helper.setBiome(Biomes.SOUL_SAND_VALLEY);
		ServerPlayer player = ember(helper, 5);
		SoulEmber.setProgressForTest(player, 1000);
		helper.runAfterDelay(3, () -> check(helper, SoulEmber.progress(player) > 1000, "no progress"));
		helper.runAfterDelay(15, () -> {
			try {
				check(helper, SoulEmber.progress(player) == 0, "kept " + SoulEmber.progress(player));
				helper.succeed();
			} finally {
				remove(helper, player);
			}
		});
	}

	@GameTest(maxTicks = 60)
	public void soulEmberDoesTwiceTheDamage(GameTestHelper helper) {
		Cow cow = helper.spawnWithNoFreeWill(EntityType.COW, new Vec3(1.5, 1.0, 4.0));
		cow.setNoGravity(true);
		cow.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100.0);
		cow.setHealth(100.0F);
		breathe(helper, soulEmber(helper, 1000), player -> {
			check(helper, cow.getHealth() == 92.0F, "two hits left the cow with " + cow.getHealth());
			check(helper, player.getAttributeValue(Attributes.ATTACK_DAMAGE) == 7.0, "attack damage " + player.getAttributeValue(Attributes.ATTACK_DAMAGE));
			cow.discard();
		});
	}
}
