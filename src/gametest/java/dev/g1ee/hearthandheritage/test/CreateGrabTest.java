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
import dev.g1ee.hearthandheritage.timefreeze.FreezeBox;
import dev.g1ee.hearthandheritage.worldheart.TimeGrab;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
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

import java.nio.file.Path;
import java.util.List;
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
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			var server = world.getServer();
			server.runCommand("gamerule spawn_mobs false");
			server.runCommand("time set 6000");
			ClientTimeGrabTest.giveWorldHeart(context, server);
			context.runOnClient(client -> client.options.hideGui = true);
			contraption(context, world);
			train(context, world);
			context.runOnClient(client -> client.options.hideGui = false);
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

		// With what drives it: nothing moves at all.
		hold(server, new Vec3(0.5, -54.5, 14.5), 7.0);
		context.waitTicks(5);
		context.runOnClient(client -> client.options.hideGui = true);
		Path first = context.takeScreenshot("create_contraption_frozen_1");
		context.waitTicks(40);
		int different = ClientTimeGrabTest.differentPixels(first, context.takeScreenshot("create_contraption_frozen_2"));
		check(different == 0, different + " pixels of the contraption still move");
		server.runOnServer(s -> TimeGrab.cancel(s.getPlayerList().getPlayers().getFirst()));
		context.waitTicks(20);
		different = ClientTimeGrabTest.differentPixels(first, context.takeScreenshot("create_contraption_thawed"));
		check(different > 100, "it stayed frozen");

		// The edge of it freezes all of it, and the bearing underneath.
		hold(server, new Vec3(0.5, -55.5, 9.9), 4.0);
		context.waitTicks(5);
		float angle = server.computeOnServer(s -> bearing(s.overworld(), BEARING).getInterpolatedAngle(1.0F));
		context.waitTicks(40);
		check(server.computeOnServer(s -> bearing(s.overworld(), BEARING).getInterpolatedAngle(1.0F)) == angle, "the bearing still turns");

		// A bite out of it: the rest stays a contraption.
		swap(server, new BlockPos(0, 12, 0));
		context.waitTicks(20);
		int rest = server.computeOnServer(s -> moving(s.overworld(), 0));
		HearthAndHeritage.LOGGER.info("Contraption after a bite: {}", rest);
		check(rest > 60 && rest < whole, "a small cube left " + rest + " of " + whole);
		checkSynced(context, server, 0);
		context.takeScreenshot("create_contraption_bite");
		Contents bite = server.computeOnServer(s -> contents(s.overworld(), 0));
		check(bite.equals(before), "had " + before + ", now " + bite);
		check(server.computeOnServer(s -> bearing(s.overworld(), BEARING).getInterpolatedAngle(1.0F)) != angle, "the bearing did not go on");

		// All that is left, with the bearing: it keeps turning over there.
		BlockPos away = new BlockPos(18, 3, 4);
		hold(server, new Vec3(0.5, -54.5, 14.5), 7.0);
		context.waitTicks(10);
		swap(server, away);
		context.waitTicks(20);
		context.takeScreenshot("create_contraption_moved");
		check(server.computeOnServer(s -> moving(s.overworld(), 0)) == rest, "the contraption fell apart");
		checkSynced(context, server, 0);
		AbstractContraptionEntity seen = context.computeOnClient(client -> contraptions(client.level, 0).getFirst());
		check(BlockPos.containing(seen.position()).equals(BEARING.above().offset(away)), "the client has it at " + seen.position());
		float there = server.computeOnServer(s -> bearing(s.overworld(), BEARING.offset(away)).getInterpolatedAngle(1.0F));
		context.waitTicks(10);
		check(server.computeOnServer(s -> bearing(s.overworld(), BEARING.offset(away)).getInterpolatedAngle(1.0F)) != there, "the bearing stands still over there");
		Contents moved = server.computeOnServer(s -> contents(s.overworld(), 0));
		check(moved.equals(before), "had " + before + ", now " + moved);

		// Without the bearing, everything in the cube comes off, turned to the grid.
		hold(server, new Vec3(18.5, -47.0, 18.5), 7.0);
		context.waitTicks(3);
		swap(server, new BlockPos(0, 20, 0));
		context.waitTicks(20);
		context.takeScreenshot("create_contraption_after");
		check(server.computeOnServer(s -> contraptions(s.overworld(), 0)).isEmpty(), "the contraption is still there");
		check(context.computeOnClient(client -> contraptions(client.level, 0)).isEmpty(), "the client still shows the contraption");
		Contents after = server.computeOnServer(s -> contents(s.overworld(), 0));
		HearthAndHeritage.LOGGER.info("Contraption after: {}", after);
		check(after.equals(before), "had " + before + ", now " + after);
	}

	private static MechanicalBearingBlockEntity bearing(ServerLevel level, BlockPos pos) {
		return (MechanicalBearingBlockEntity) level.getBlockEntity(pos);
	}

	/** A cube along the grid. */
	private static void hold(TestServerContext server, Vec3 center, double half) {
		server.runOnServer(s -> TimeGrab.holdForTest(s.getPlayerList().getPlayers().getFirst(), new FreezeBox(center, new Vec3(0, 0, 1), new Vec3(1, 0, 0), half)));
	}

	private static void swap(TestServerContext server, BlockPos by) {
		server.runOnServer(s -> TimeGrab.swapForTest(s.getPlayerList().getPlayers().getFirst(), by));
	}

	private static BlockPos track(int along) {
		return new BlockPos(200, -60, 6 + along);
	}

	private static void train(ClientGameTestContext context, TestSingleplayerContext world) {
		var server = world.getServer();
		server.runCommand("tp @a 188.5 -60 16.5 -90 0");
		server.runCommand("setblock 184 -46 16 glass");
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

		// All of it with its track: it is still a train over there.
		BlockPos away = new BlockPos(0, 14, 0);
		hold(server, new Vec3(200.5, -53.0, 14.5), 11.0);
		context.waitTicks(10);
		swap(server, away);
		server.runCommand("tp @a 184.5 -45 16.5 -90 0");
		context.waitTicks(30);
		context.takeScreenshot("create_train_moved");
		check(server.computeOnServer(s -> moving(s.overworld(), 200)) == whole, "the train fell apart");
		check(server.computeOnServer(s -> Create.RAILWAYS.trains.values().iterator().next().graph != null), "the train lost its track");
		double high = context.computeOnClient(client -> contraptions(client.level, 200).getFirst().getY());
		check(high > -50, "the client has the train at " + high);
		checkSynced(context, server, 200);
		Contents moved = server.computeOnServer(s -> contents(s.overworld(), 200));
		check(moved.equals(before), "had " + before + ", now " + moved);

		// The second carriage, up to its wheels. The train stays.
		hold(server, new Vec3(200.5, -40.2, 21.5), 4.0);
		context.waitTicks(10);
		context.takeScreenshot("create_train_frozen");
		swap(server, new BlockPos(-12, 6, 0));
		context.waitTicks(20);
		int rest = server.computeOnServer(s -> moving(s.overworld(), 200));
		HearthAndHeritage.LOGGER.info("Train after a bite: {}", rest);
		check(rest > 0 && rest < whole, "a small cube left " + rest + " of " + whole);
		checkSynced(context, server, 200);
		check(server.computeOnServer(s -> Create.RAILWAYS.trains.size()) == 1, "the train is gone already");
		check(server.computeOnServer(s -> contraptions(s.overworld(), 200).stream().flatMap(entity -> entity.getContraption().getBlocks().values().stream())
				.filter(info -> info.state().getBlock() instanceof AbstractBogeyBlock<?>).count()) == 3, "wheels came off before the rest");
		Contents bite = server.computeOnServer(s -> contents(s.overworld(), 200));
		check(bite.equals(before), "had " + before + ", now " + bite);
		context.takeScreenshot("create_train_bite");

		// The rest, wheels and all, but not the track.
		hold(server, new Vec3(200.5, -45.0 + 11.0, 14.5), 11.0);
		context.waitTicks(3);
		swap(server, new BlockPos(0, 24, 0));
		context.waitTicks(30);
		Contents after = server.computeOnServer(s -> contents(s.overworld(), 200));
		context.takeScreenshot("create_train_after");
		HearthAndHeritage.LOGGER.info("Train after: {}, {} on it", after, (int) server.computeOnServer(s -> moving(s.overworld(), 200)));
		check(server.computeOnServer(s -> contraptions(s.overworld(), 200)).isEmpty() && server.computeOnServer(s -> Create.RAILWAYS.trains.isEmpty()), "the train is still there");
		check(context.computeOnClient(client -> client.level.getEntitiesOfClass(CarriageContraptionEntity.class, new AABB(100, -64, -60, 300, 60, 90))).isEmpty(), "the client still shows the train");
		check(after.equals(before), "had " + before + ", now " + after);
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
