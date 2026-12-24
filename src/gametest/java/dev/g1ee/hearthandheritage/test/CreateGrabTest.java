package dev.g1ee.hearthandheritage.test;

import com.zurrtum.create.AllBlocks;
import com.zurrtum.create.Create;
import com.zurrtum.create.content.contraptions.AbstractContraptionEntity;
import com.zurrtum.create.content.contraptions.actors.trainControls.ControlsBlock;
import com.zurrtum.create.content.contraptions.bearing.BearingBlock;
import com.zurrtum.create.content.contraptions.bearing.MechanicalBearingBlockEntity;
import com.zurrtum.create.content.contraptions.glue.SuperGlueEntity;
import com.zurrtum.create.content.fluids.tank.FluidTankBlockEntity;
import com.zurrtum.create.content.kinetics.base.DirectionalKineticBlock;
import com.zurrtum.create.content.kinetics.motor.CreativeMotorBlockEntity;
import com.zurrtum.create.content.logistics.vault.ItemVaultBlockEntity;
import com.zurrtum.create.content.trains.bogey.AbstractBogeyBlock;
import com.zurrtum.create.content.trains.entity.CarriageContraptionEntity;
import com.zurrtum.create.content.trains.station.StationBlockEntity;
import com.zurrtum.create.foundation.blockEntity.behaviour.scrollValue.ServerScrollValueBehaviour;
import com.zurrtum.create.infrastructure.fluids.FluidStack;
import dev.g1ee.hearthandheritage.HearthAndHeritage;
import dev.g1ee.hearthandheritage.client.ability.ClientAbilities;
import dev.g1ee.hearthandheritage.client.worldheart.FlyingBlocks;
import dev.g1ee.hearthandheritage.config.HearthConfig;
import dev.g1ee.hearthandheritage.heritage.HeritageServer;
import dev.g1ee.hearthandheritage.kindling.Kindling;
import dev.g1ee.hearthandheritage.worldheart.GrabServer;
import dev.g1ee.hearthandheritage.worldheart.WorldHeart;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LayeredCauldronBlock;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** The World Heart's grab on Create's contraptions and trains. Only loaded when Create is there. */
final class CreateGrabTest {
	private static final BlockPos BEARING = new BlockPos(0, -58, 14);
	private static final BlockPos STATION = new BlockPos(203, -60, 6);
	private static final int CAPACITY = FluidTankBlockEntity.getCapacityMultiplier();

	/** Everything of value in an area, wherever it is: how many blocks, and what is in them. */
	private record Contents(int blocks, int diamonds, int emeralds, int water, int cauldrons, int dropped) {
	}

	private CreateGrabTest() {
	}

	private static void check(boolean condition, String message) {
		if (!condition) {
			throw new AssertionError(message);
		}
	}

	static void run(ClientGameTestContext context) {
		double maxRadius = HearthConfig.grab().maxPullRadius;
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			var server = world.getServer();
			server.runCommand("gamerule spawn_mobs false");
			server.runCommand("time set 6000");
			server.runOnServer(s -> {
				ServerPlayer player = s.getPlayerList().getPlayers().getFirst();
				Kindling.addOwnerForTest(player.getUUID());
				HeritageServer.setHeritageForTest(player, Kindling.ID);
				Kindling.equipped(player).setItem(0, new ItemStack(WorldHeart.ITEM));
			});
			contraption(context, world);
			train(context, world);
		} finally {
			HearthConfig.grab().maxPullRadius = maxRadius;
		}
	}

	private static List<AbstractContraptionEntity> contraptions(Level level, int x) {
		return level.getEntitiesOfClass(AbstractContraptionEntity.class, new AABB(x - 60, -64, -60, x + 60, 60, 90), Entity::isAlive);
	}

	/** Blocks held by contraptions there, not counting air. */
	private static int moving(Level level, int x) {
		return contraptions(level, x).stream().mapToInt(entity -> (int) entity.getContraption().getBlocks().values().stream()
				.filter(info -> !info.state().isAir()).count()).sum();
	}

	private static Contents contents(ServerLevel level, int x) {
		int blocks = moving(level, x);
		int diamonds = 0;
		int emeralds = 0;
		int water = 0;
		int cauldrons = 0;
		for (BlockPos pos : BlockPos.betweenClosed(x - 50, -63, -40, x + 50, 40, 80)) {
			var state = level.getBlockState(pos);
			blocks += state.isAir() ? 0 : 1;
			cauldrons += state.is(Blocks.WATER_CAULDRON) && state.getValue(LayeredCauldronBlock.LEVEL) == 2 ? 1 : 0;
			var entity = level.getBlockEntity(pos);
			Container items = entity instanceof ItemVaultBlockEntity vault ? vault.getInventoryOfBlock() : entity instanceof Container container ? container : null;
			for (int i = 0; items != null && i < items.getContainerSize(); i++) {
				diamonds += items.getItem(i).is(Items.DIAMOND) ? items.getItem(i).getCount() : 0;
				emeralds += items.getItem(i).is(Items.EMERALD) ? items.getItem(i).getCount() : 0;
			}
			water += entity instanceof FluidTankBlockEntity tank ? tank.getTankInventory().getFluid().getAmount() : 0;
		}
		for (AbstractContraptionEntity entity : contraptions(level, x)) {
			var storage = entity.getContraption().getStorage();
			for (Container items : storage.getAllItemStorages().values()) {
				for (int i = 0; i < items.getContainerSize(); i++) {
					diamonds += items.getItem(i).is(Items.DIAMOND) ? items.getItem(i).getCount() : 0;
					emeralds += items.getItem(i).is(Items.EMERALD) ? items.getItem(i).getCount() : 0;
				}
			}
			for (var tank : storage.getFluids().storages.values()) {
				water += tank.getStack(0).getAmount();
			}
			cauldrons += (int) entity.getContraption().getBlocks().values().stream().filter(info -> info.state().is(Blocks.WATER_CAULDRON)).count();
		}
		int dropped = level.getEntitiesOfClass(ItemEntity.class, new AABB(x - 60, -64, -60, x + 60, 60, 90)).stream().mapToInt(item -> item.getItem().getCount()).sum();
		return new Contents(blocks, diamonds, emeralds, water, cauldrons, dropped);
	}

	/** A chest, a vault of four blocks, a tank of eight and a cauldron, all with something in them. */
	private static void fill(ServerLevel level, BlockPos at) {
		level.setBlockAndUpdate(at, Blocks.CHEST.defaultBlockState());
		((Container) level.getBlockEntity(at)).setItem(5, new ItemStack(Items.DIAMOND, 33));
		level.setBlockAndUpdate(at.east(), Blocks.WATER_CAULDRON.defaultBlockState().setValue(LayeredCauldronBlock.LEVEL, 2));
		for (BlockPos pos : BlockPos.betweenClosed(at.offset(0, 0, 1), at.offset(1, 1, 2))) {
			level.setBlockAndUpdate(pos, AllBlocks.FLUID_TANK.defaultBlockState());
		}
	}

	private static void fillLater(ServerLevel level, BlockPos at) {
		FluidTankBlockEntity tank = ((FluidTankBlockEntity) level.getBlockEntity(at.offset(0, 0, 1))).getControllerBE();
		tank.getTankInventory().setFluid(new FluidStack(Fluids.WATER, 5 * CAPACITY + 7));
	}

	private static void glue(ServerLevel level, BlockPos from, BlockPos to) {
		level.addFreshEntity(new SuperGlueEntity(level, AABB.encapsulatingFullBlocks(from, to)));
	}

	private static void hold(ClientGameTestContext context) {
		context.waitTicks(5);
		context.getInput().holdMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
	}

	private static void release(ClientGameTestContext context) {
		context.getInput().releaseMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
		context.waitTicks(50);
		context.waitFor(client -> FlyingBlocks.count() == 0);
	}

	private static void radius(TestServerContext server, double radius) {
		server.runOnServer(s -> HearthConfig.grab().maxPullRadius = radius);
	}

	/** The client draws what the server has. */
	private static void checkSynced(ClientGameTestContext context, TestServerContext server, int x) {
		context.waitTicks(5);
		int there = server.computeOnServer(s -> moving(s.overworld(), x));
		int seen = context.computeOnClient(client -> moving(client.level, x));
		check(there == seen, "the contraption has " + there + " blocks but looks like it has " + seen);
	}

	private static void contraption(ClientGameTestContext context, TestSingleplayerContext world) {
		var server = world.getServer();
		server.runCommand("tp @a 0.5 -60 0.5 0 -8");
		server.runOnServer(s -> {
			ServerLevel level = s.overworld();
			level.setBlockAndUpdate(BEARING.below(2), Blocks.STONE.defaultBlockState());
			level.setBlockAndUpdate(BEARING.below(), Blocks.STONE.defaultBlockState());
			level.setBlockAndUpdate(BEARING, AllBlocks.MECHANICAL_BEARING.defaultBlockState().setValue(BearingBlock.FACING, Direction.UP));
			for (BlockPos pos : BlockPos.betweenClosed(BEARING.offset(-4, 1, -4), BEARING.offset(4, 2, 4))) {
				level.setBlockAndUpdate(pos, Blocks.OAK_PLANKS.defaultBlockState());
			}
			fill(level, BEARING.offset(0, 3, 0));
			level.setBlockAndUpdate(BEARING.offset(-2, 3, 0), AllBlocks.ITEM_VAULT.defaultBlockState());
			level.setBlockAndUpdate(BEARING.offset(-3, 3, 0), AllBlocks.ITEM_VAULT.defaultBlockState());
			glue(level, BEARING.offset(-4, 1, -4), BEARING.offset(4, 5, 4));
		});
		context.waitTicks(20);
		server.runOnServer(s -> {
			fillLater(s.overworld(), BEARING.offset(0, 3, 0));
			((ItemVaultBlockEntity) s.overworld().getBlockEntity(BEARING.offset(-2, 3, 0))).getInventoryOfBlock().setItem(0, new ItemStack(Items.EMERALD, 50));
			((ItemVaultBlockEntity) s.overworld().getBlockEntity(BEARING.offset(-3, 3, 0))).getInventoryOfBlock().setItem(3, new ItemStack(Items.EMERALD, 14));
		});
		context.waitTicks(5);
		Contents before = server.computeOnServer(s -> contents(s.overworld(), 0));
		// Powered, the bearing picks its contraption up by itself and slowly turns it.
		server.runOnServer(s -> {
			s.overworld().setBlockAndUpdate(BEARING.below(), AllBlocks.CREATIVE_MOTOR.defaultBlockState().setValue(DirectionalKineticBlock.FACING, Direction.UP));
			var motor = (CreativeMotorBlockEntity) s.overworld().getBlockEntity(BEARING.below());
			motor.getBehaviour(ServerScrollValueBehaviour.TYPE).setValue(4);
		});
		context.waitTicks(40);
		int whole = server.computeOnServer(s -> moving(s.overworld(), 0));
		HearthAndHeritage.LOGGER.info("Contraption of {}, {}", whole, before);
		check(whole == 162 + 10 + 2, "assembled " + whole + " blocks");
		check(before.diamonds() == 33 && before.emeralds() == 64 && before.water() == 5 * CAPACITY + 7 && before.cauldrons() == 1, "set up wrong: " + before);
		check(server.computeOnServer(s -> contents(s.overworld(), 0)).equals(before), "counted wrong once assembled");
		context.getInput().pressKey(Objects.requireNonNull(ClientAbilities.abilityKey()));
		context.waitFor(client -> ClientAbilities.awakening() != null);
		context.takeScreenshot("create_contraption_before");

		// A bite out of it: the rest stays a contraption.
		radius(server, 2.0);
		context.getInput().lookAt(0.0F, -4.0F);
		hold(context);
		context.waitTicks(4);
		check(server.computeOnServer(s -> GrabServer.distance(s.getPlayerList().getPlayers().getFirst())) > 0.0, "could not grab a contraption");
		release(context);
		int rest = server.computeOnServer(s -> moving(s.overworld(), 0));
		HearthAndHeritage.LOGGER.info("Contraption after a bite: {}", rest);
		check(rest > 60 && rest < whole, "a small grab left " + rest + " of " + whole);
		checkSynced(context, server, 0);
		context.takeScreenshot("create_contraption_bite");
		Contents bite = server.computeOnServer(s -> contents(s.overworld(), 0));
		check(bite.equals(before), "had " + before + ", now " + bite);
		check(server.computeOnServer(s -> ((MechanicalBearingBlockEntity) s.overworld().getBlockEntity(BEARING)).isRunning()), "the bearing stopped");

		// All of it, from its edge.
		radius(server, 16.0);
		context.getInput().lookAt(6.0F, -5.0F);
		hold(context);
		for (int i = 0; i < 3; i++) {
			context.waitTick();
			context.getInput().scroll(1); // it pulls from up to 8 blocks away at first
		}
		for (int i = 1; i <= 45; i++) {
			context.getInput().lookAt(6.0F - i * 0.25F, -5.0F - i * 0.3F);
			context.waitTick();
		}
		context.takeScreenshot("create_contraption_pulled");
		release(context);
		context.waitTicks(10);
		Contents after = server.computeOnServer(s -> contents(s.overworld(), 0));
		HearthAndHeritage.LOGGER.info("Contraption after: {}", after);
		check(server.computeOnServer(s -> contraptions(s.overworld(), 0)).isEmpty(), "the contraption is still there");
		check(context.computeOnClient(client -> contraptions(client.level, 0)).isEmpty(), "the client still shows the contraption");
		check(after.equals(before), "had " + before + ", now " + after);
		context.takeScreenshot("create_contraption_after");
	}

	private static BlockPos track(int along) {
		return new BlockPos(200, -60, 6 + along);
	}

	private static void train(ClientGameTestContext context, TestSingleplayerContext world) {
		var server = world.getServer();
		server.runCommand("tp @a 188.5 -60 16.5 -90 0");
		context.waitTicks(40);
		server.runOnServer(s -> {
			ServerLevel level = s.overworld();
			for (int i = -4; i < 34; i++) {
				level.setBlockAndUpdate(track(i), AllBlocks.TRACK.defaultBlockState());
			}
		});
		context.waitTicks(20);
		server.runCommand("setblock 203 -60 6 create:track_station{TargetTrack:[I;-3,0,0],TargetDirection:1b}");
		context.waitTicks(20);
		server.runOnServer(s -> {
			ServerLevel level = s.overworld();
			StationBlockEntity station = (StationBlockEntity) level.getBlockEntity(STATION);
			check(station.getStation() != null, "the station found no track");
			Direction ahead = station.getAssemblyDirection();
			check(ahead == Direction.SOUTH, "the station faces " + ahead);
			station.enterAssemblyMode(s.getPlayerList().getPlayers().getFirst());
			// Two carriages: one on two bogeys, one on one.
			carriage(level, 1, 7, 10);
			carriage(level, 13, 13, 5);
			level.setBlockAndUpdate(track(8).above(3), AllBlocks.TRAIN_CONTROLS.defaultBlockState().setValue(ControlsBlock.FACING, ahead));
			fill(level, track(2).above(3));
		});
		context.waitTicks(20);
		server.runOnServer(s -> fillLater(s.overworld(), track(2).above(3)));
		context.waitTicks(5);
		Contents before = server.computeOnServer(s -> contents(s.overworld(), 200));
		server.runOnServer(s -> {
			StationBlockEntity station = (StationBlockEntity) s.overworld().getBlockEntity(STATION);
			station.assemble(UUID.randomUUID());
			check(station.lastException == null, "no train: " + (station.lastException == null ? "" : station.lastException.component.getString()));
			station.exitAssemblyMode();
			check(Create.RAILWAYS.trains.size() == 1, "no train was made");
		});
		context.waitTicks(20);
		int whole = server.computeOnServer(s -> moving(s.overworld(), 200));
		HearthAndHeritage.LOGGER.info("Train of {}, {}", whole, before);
		check(server.computeOnServer(s -> contraptions(s.overworld(), 200).size()) == 2, "the train does not have two carriages");
		check(server.computeOnServer(s -> contents(s.overworld(), 200)).equals(before), "counted wrong once assembled");
		context.takeScreenshot("create_train_before");

		// The second carriage, up to its wheels. The train stays.
		radius(server, 5.0);
		context.getInput().lookAt(-73.0F, -4.0F);
		hold(context);
		context.waitTicks(6);
		context.takeScreenshot("create_train_pulled");
		release(context);
		int rest = server.computeOnServer(s -> moving(s.overworld(), 200));
		HearthAndHeritage.LOGGER.info("Train after a bite: {}", rest);
		check(rest > 0 && rest < whole, "a small grab left " + rest + " of " + whole);
		checkSynced(context, server, 200);
		check(server.computeOnServer(s -> Create.RAILWAYS.trains.size()) == 1, "the train is gone already");
		check(server.computeOnServer(s -> contraptions(s.overworld(), 200).stream().flatMap(entity -> entity.getContraption().getBlocks().values().stream())
				.filter(info -> info.state().getBlock() instanceof AbstractBogeyBlock<?>).count()) == 3, "wheels came off before the rest");
		Contents bite = server.computeOnServer(s -> contents(s.overworld(), 200));
		check(bite.equals(before), "had " + before + ", now " + bite);
		context.takeScreenshot("create_train_bite");

		// The rest, wheels and all.
		radius(server, 20.0);
		context.getInput().lookAt(-100.0F, -4.0F);
		hold(context);
		for (int i = 1; i <= 45; i++) {
			context.getInput().lookAt(-100.0F + i * 0.8F, -4.0F - i * 0.4F);
			context.waitTick();
		}
		release(context);
		context.takeScreenshot("create_train_shaped");
		// Whatever the pull did not get to is still a train, and comes off with the next.
		for (int i = 0; i < 4 && server.computeOnServer(s -> !Create.RAILWAYS.trains.isEmpty()); i++) {
			float[] aim = server.computeOnServer(s -> {
				var entity = contraptions(s.overworld(), 200).getFirst();
				var info = entity.getContraption().getBlocks().values().stream().filter(block -> !block.state().isAir()).findFirst().orElseThrow();
				Vec3 to = entity.toGlobalVector(Vec3.atCenterOf(info.pos()), 1.0F).subtract(s.getPlayerList().getPlayers().getFirst().getEyePosition());
				return new float[]{(float) Math.toDegrees(Math.atan2(-to.x, to.z)), (float) -Math.toDegrees(Math.atan2(to.y, to.horizontalDistance()))};
			});
			context.getInput().lookAt(aim[0], aim[1]);
			hold(context);
			context.waitTicks(15);
			release(context);
			HearthAndHeritage.LOGGER.info("Train after another pull: {}", (int) server.computeOnServer(s -> moving(s.overworld(), 200)));
		}
		context.waitTicks(10);
		Contents after = server.computeOnServer(s -> contents(s.overworld(), 200));
		context.takeScreenshot("create_train_after");
		HearthAndHeritage.LOGGER.info("Train after: {}, {} on it", after, (int) server.computeOnServer(s -> moving(s.overworld(), 200)));
		check(server.computeOnServer(s -> contraptions(s.overworld(), 200)).isEmpty() && server.computeOnServer(s -> Create.RAILWAYS.trains.isEmpty()), "the train is still there");
		check(context.computeOnClient(client -> client.level.getEntitiesOfClass(CarriageContraptionEntity.class, new AABB(100, -64, -60, 300, 60, 90))).isEmpty(), "the client still shows the train");
		check(after.diamonds() == before.diamonds() && after.water() == before.water() && after.cauldrons() == before.cauldrons(), "had " + before + ", now " + after);
		check(after.blocks() + after.dropped() == before.blocks() + before.dropped(), "had " + before + ", now " + after);
	}

	private static void carriage(ServerLevel level, int first, int second, int length) {
		level.setBlockAndUpdate(track(first).above(), AllBlocks.SMALL_BOGEY.defaultBlockState().setValue(AbstractBogeyBlock.AXIS, Direction.Axis.Z));
		level.setBlockAndUpdate(track(second).above(), AllBlocks.SMALL_BOGEY.defaultBlockState().setValue(AbstractBogeyBlock.AXIS, Direction.Axis.Z));
		BlockPos from = track(first - (first == second ? 2 : 1)).offset(-1, 2, 0);
		BlockPos to = from.offset(2, 0, length - 1);
		BlockPos.betweenClosed(from, to).forEach(pos -> level.setBlock(pos, Blocks.SPRUCE_PLANKS.defaultBlockState(), Block.UPDATE_ALL));
		glue(level, from.below(), to.above(3));
	}
}
