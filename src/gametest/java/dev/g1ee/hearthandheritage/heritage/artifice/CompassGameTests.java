package dev.g1ee.hearthandheritage.heritage.artifice;

import net.minecraft.world.entity.EntityType;
import dev.g1ee.hhtest.compass.OverlayCapture;
import dev.g1ee.hhtest.sound.SoundCapture;
import dev.g1ee.hhtest.fakedisarm.FakeDisarmMod;
import dev.g1ee.hearthandheritage.network.ArtificeEffectPayload;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.animal.pig.Pig;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CakeBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.LayeredCauldronBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/** Recovery compass Artifice effect. Every click goes through the same validated dispatch as the packet. */
public final class CompassGameTests {
	// --- helpers -------------------------------------------------------------------------------

	private static void check(GameTestHelper helper, boolean condition, String message) {
		if (!condition) {
			throw helper.assertionException(Component.literal(message));
		}
	}

	@SuppressWarnings("removal")
	private static ServerPlayer owner(GameTestHelper helper, double x, double y, double z) {
		ServerPlayer player = helper.makeMockServerPlayerInLevel();
		Vec3 pos = helper.absoluteVec(new Vec3(x, y, z));
		player.teleportTo(pos.x, pos.y, pos.z);
		player.setGameMode(GameType.SURVIVAL);
		ArtificeTestHooks.grantForTest(player);
		ArtificeVault vault = ArtificeServer.vault(player);
		check(helper, vault != null, "owner has no Artifice vault");
		vault.set(0, new ItemStack(Items.RECOVERY_COMPASS));
		vault.set(1, new ItemStack(Items.STICK));
		ArtificeServer.toggleForTest(player, true);
		ArtificeServer.selectForTest(player, 0);
		return player;
	}

	private static void cleanup(GameTestHelper helper, ServerPlayer player) {
		FakeDisarmMod.disarm(player);
		ArtificeTestHooks.revokeTestOwner(player);
		helper.getLevel().getServer().getPlayerList().remove(player);
	}

	/** View rotation (yaw, pitch) from the player's eyes to a point. */
	private static float[] lookAt(ServerPlayer player, Vec3 target) {
		Vec3 eye = player.getEyePosition();
		double dx = target.x - eye.x;
		double dy = target.y - eye.y;
		double dz = target.z - eye.z;
		double horizontal = Math.sqrt(dx * dx + dz * dz);
		float yaw = (float) (Mth.atan2(dz, dx) * (180.0 / Math.PI)) - 90.0F;
		float pitch = (float) -(Mth.atan2(dy, horizontal) * (180.0 / Math.PI));
		return new float[]{yaw, pitch};
	}

	private static void leftClick(GameTestHelper helper, ServerPlayer player, Vec3 relativeTarget) {
		float[] look = lookAt(player, helper.absoluteVec(relativeTarget));
		ArtificeServer.effectForTest(player, ArtificeEffectPayload.ATTACK, look[0], look[1]);
	}

	private static void rightClick(GameTestHelper helper, ServerPlayer player, Vec3 relativeTarget) {
		float[] look = lookAt(player, helper.absoluteVec(relativeTarget));
		ArtificeServer.effectForTest(player, ArtificeEffectPayload.USE, look[0], look[1]);
	}

	/** A saved look that hit block {@code rel} on {@code face} at the face centre (plus {@code yOffset}). */
	private static CompassState.SavedLook hit(GameTestHelper helper, BlockPos rel, Direction face, double yOffset, float yRot, float xRot) {
		BlockPos abs = helper.absolutePos(rel);
		Vec3 location = Vec3.atCenterOf(abs).add(face.getStepX() * 0.5, face.getStepY() * 0.5 + yOffset, face.getStepZ() * 0.5);
		return new CompassState.SavedLook(helper.getLevel().dimension(), abs, face, location, false, yRot, xRot);
	}

	private static CompassState.SavedPos savedPos(GameTestHelper helper, double x, double y, double z) {
		return new CompassState.SavedPos(helper.getLevel().dimension(), helper.absoluteVec(new Vec3(x, y, z)), 0.0F, 0.0F);
	}

	/** Arms the compass: saved pos/look as given and a block selection, ready for a right click. */
	private static CompassState arm(GameTestHelper helper, ServerPlayer player, CompassState.SavedPos pos, CompassState.SavedLook look, BlockPos selectRel) {
		CompassState state = RecoveryCompassEffect.state(player);
		state.pos = pos;
		state.posLook = look;
		state.selectBlock(GlobalPos.of(helper.getLevel().dimension(), helper.absolutePos(selectRel)));
		return state;
	}

	/** Right click whose own look target does not matter (the move uses the saved pos_look). */
	private static void use(ServerPlayer player) {
		ArtificeServer.effectForTest(player, ArtificeEffectPayload.USE, 0.0F, 90.0F);
	}

	private static BlockState at(GameTestHelper helper, BlockPos rel) {
		return helper.getLevel().getBlockState(helper.absolutePos(rel));
	}

	private static int droppedItems(GameTestHelper helper) {
		AABB box = new AABB(helper.absolutePos(new BlockPos(-2, -2, -2))).expandTowards(12, 12, 12);
		return helper.getLevel().getEntitiesOfClass(ItemEntity.class, box).size();
	}

	private static void floor(GameTestHelper helper) {
		for (int x = 0; x < 8; x++) {
			for (int z = 0; z < 8; z++) {
				helper.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
			}
		}
	}

	// --- save / teleport -------------------------------------------------------------------------

	@GameTest
	public void firstUseSavesWithoutTeleport(GameTestHelper helper) {
		floor(helper);
		ServerPlayer player = owner(helper, 1.5, 1.0, 1.5);
		try {
			helper.setBlock(new BlockPos(4, 1, 1), Blocks.GOLD_BLOCK);
			Vec3 before = player.position();
			rightClick(helper, player, new Vec3(4.0, 1.5, 1.5)); // west face of the gold block
			CompassState state = RecoveryCompassEffect.state(player);
			check(helper, state.pos != null && state.posLook != null, "first right click did not save pos and pos_look");
			check(helper, state.pos.position().equals(before), "saved pos is not the player's position");
			check(helper, player.position().equals(before), "first right click teleported the player");
			check(helper, state.posLook.blockPos().equals(helper.absolutePos(new BlockPos(4, 1, 1))) && state.posLook.face() == Direction.WEST && !state.posLook.miss(),
					"pos_look is not the looked-at gold block face: " + state.posLook);
		} finally {
			cleanup(helper, player);
		}
		helper.succeed();
	}

	@GameTest
	public void teleportSwapsPos(GameTestHelper helper) {
		floor(helper);
		ServerPlayer player = owner(helper, 1.5, 1.0, 1.5);
		try {
			helper.setBlock(new BlockPos(4, 1, 1), Blocks.GOLD_BLOCK);
			helper.setBlock(new BlockPos(6, 1, 6), Blocks.DIAMOND_BLOCK);
			Vec3 a = player.position();
			rightClick(helper, player, new Vec3(4.0, 1.5, 1.5));

			Vec3 b = helper.absoluteVec(new Vec3(3.5, 1.0, 6.5));
			player.teleportTo(b.x, b.y, b.z);
			rightClick(helper, player, new Vec3(6.0, 1.5, 6.5)); // west face of the diamond block

			CompassState state = RecoveryCompassEffect.state(player);
			check(helper, player.position().distanceTo(a) < 1.0E-6, "player was not teleported to pos: " + player.position() + " vs " + a);
			check(helper, state.pos != null && state.pos.position().distanceTo(b) < 1.0E-6, "pos was not swapped to the previous spot");
			check(helper, state.posLook != null && state.posLook.blockPos().equals(helper.absolutePos(new BlockPos(6, 1, 6))),
					"pos_look was not swapped to the previous look target");
		} finally {
			cleanup(helper, player);
		}
		helper.succeed();
	}

	// --- placement context -----------------------------------------------------------------------

	@GameTest
	public void logAxisAndSlabHalfFromPlacement(GameTestHelper helper) {
		floor(helper);
		ServerPlayer player = owner(helper, 0.5, 1.0, 7.5);
		try {
			helper.setBlock(new BlockPos(1, 1, 1), Blocks.OAK_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.Y));
			helper.setBlock(new BlockPos(4, 1, 1), Blocks.STONE);
			// Log onto the east face of (4,1,1): lands in (5,1,1) with axis X.
			arm(helper, player, savedPos(helper, 0.5, 1.0, 7.5), hit(helper, new BlockPos(4, 1, 1), Direction.EAST, 0.0, -90.0F, 0.0F), new BlockPos(1, 1, 1));
			use(player);
			BlockState log = at(helper, new BlockPos(5, 1, 1));
			check(helper, log.is(Blocks.OAK_LOG) && log.getValue(RotatedPillarBlock.AXIS) == Direction.Axis.X, "log axis not from the placement context: " + log);
			check(helper, at(helper, new BlockPos(1, 1, 1)).isAir(), "log was copied, not moved");

			// Bottom slab onto the upper half of the east face of (4,1,4): lands in (5,1,4) as a top slab.
			helper.setBlock(new BlockPos(1, 1, 4), Blocks.STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM));
			helper.setBlock(new BlockPos(4, 1, 4), Blocks.STONE);
			arm(helper, player, savedPos(helper, 0.5, 1.0, 7.5), hit(helper, new BlockPos(4, 1, 4), Direction.EAST, 0.3, -90.0F, 0.0F), new BlockPos(1, 1, 4));
			use(player);
			BlockState slab = at(helper, new BlockPos(5, 1, 4));
			check(helper, slab.is(Blocks.STONE_SLAB) && slab.getValue(SlabBlock.TYPE) == SlabType.TOP, "slab half not from the placement context: " + slab);
			check(helper, droppedItems(helper) == 0, "items dropped");
		} finally {
			cleanup(helper, player);
		}
		helper.succeed();
	}

	// --- data preserved ---------------------------------------------------------------------------

	@GameTest
	public void keepsChestCauldronAndCakeData(GameTestHelper helper) {
		floor(helper);
		ServerPlayer player = owner(helper, 0.5, 1.0, 7.5);
		try {
			ServerLevel level = helper.getLevel();
			BlockPos chestRel = new BlockPos(1, 1, 1);
			helper.setBlock(chestRel, Blocks.CHEST);
			ChestBlockEntity chest = (ChestBlockEntity) level.getBlockEntity(helper.absolutePos(chestRel));
			check(helper, chest != null, "no chest block entity");
			chest.setItem(3, new ItemStack(Items.DIAMOND, 5));
			chest.setItem(20, new ItemStack(Items.ENCHANTED_GOLDEN_APPLE, 2));
			chest.setComponents(DataComponentMap.builder().set(DataComponents.CUSTOM_NAME, Component.literal("Hoard")).build());
			CompoundTag before = chest.saveWithoutMetadata(level.registryAccess());

			arm(helper, player, savedPos(helper, 0.5, 1.0, 7.5), hit(helper, new BlockPos(5, 0, 1), Direction.UP, 0.0, 0.0F, 45.0F), chestRel);
			use(player);
			BlockEntity moved = level.getBlockEntity(helper.absolutePos(new BlockPos(5, 1, 1)));
			check(helper, moved instanceof ChestBlockEntity, "chest not at the destination");
			CompoundTag after = moved.saveWithoutMetadata(level.registryAccess());
			check(helper, before.equals(after), "chest NBT changed: " + before + " vs " + after);
			check(helper, ((ChestBlockEntity) moved).getItem(3).is(Items.DIAMOND) && ((ChestBlockEntity) moved).getItem(3).getCount() == 5, "chest items lost");
			check(helper, at(helper, chestRel).isAir(), "chest left behind");

			BlockPos cauldronRel = new BlockPos(1, 1, 3);
			helper.setBlock(cauldronRel, Blocks.WATER_CAULDRON.defaultBlockState().setValue(LayeredCauldronBlock.LEVEL, 2));
			arm(helper, player, savedPos(helper, 0.5, 1.0, 7.5), hit(helper, new BlockPos(5, 0, 3), Direction.UP, 0.0, 0.0F, 45.0F), cauldronRel);
			use(player);
			BlockState cauldron = at(helper, new BlockPos(5, 1, 3));
			check(helper, cauldron.is(Blocks.WATER_CAULDRON) && cauldron.getValue(LayeredCauldronBlock.LEVEL) == 2, "cauldron level not kept: " + cauldron);

			BlockPos cakeRel = new BlockPos(1, 1, 5);
			helper.setBlock(cakeRel, Blocks.CAKE.defaultBlockState().setValue(CakeBlock.BITES, 3));
			arm(helper, player, savedPos(helper, 0.5, 1.0, 7.5), hit(helper, new BlockPos(5, 0, 5), Direction.UP, 0.0, 0.0F, 45.0F), cakeRel);
			use(player);
			BlockState cake = at(helper, new BlockPos(5, 1, 5));
			check(helper, cake.is(Blocks.CAKE) && cake.getValue(CakeBlock.BITES) == 3, "cake bites not kept: " + cake);
			check(helper, droppedItems(helper) == 0, "items dropped or spilled");
		} finally {
			cleanup(helper, player);
		}
		helper.succeed();
	}

	// --- swaps ---------------------------------------------------------------------------------

	@GameTest
	public void swapsWhenDestinationOccupied(GameTestHelper helper) {
		floor(helper);
		ServerPlayer player = owner(helper, 0.5, 1.0, 7.5);
		try {
			helper.setBlock(new BlockPos(1, 1, 1), Blocks.GOLD_BLOCK);
			helper.setBlock(new BlockPos(5, 1, 5), Blocks.DIAMOND_BLOCK);
			// The saved look hit the top of (5,0,5); its cell (5,1,5) is now occupied by diamond.
			arm(helper, player, savedPos(helper, 0.5, 1.0, 7.5), hit(helper, new BlockPos(5, 0, 5), Direction.UP, 0.0, 0.0F, 45.0F), new BlockPos(1, 1, 1));
			use(player);
			check(helper, at(helper, new BlockPos(5, 1, 5)).is(Blocks.GOLD_BLOCK), "gold not moved into the occupied cell");
			check(helper, at(helper, new BlockPos(1, 1, 1)).is(Blocks.DIAMOND_BLOCK), "diamond not swapped back into the gold's cell");
			check(helper, droppedItems(helper) == 0, "items dropped");
		} finally {
			cleanup(helper, player);
		}
		helper.succeed();
	}

	@GameTest
	public void movesDoorAndBedAsOnePiece(GameTestHelper helper) {
		floor(helper);
		ServerPlayer player = owner(helper, 0.5, 1.0, 7.5);
		try {
			// Door at (2,1,2)/(2,2,2) facing north; the destination cells hold dirt and glass.
			BlockState door = Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.NORTH);
			helper.setBlock(new BlockPos(2, 1, 2), door.setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER));
			helper.setBlock(new BlockPos(2, 2, 2), door.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
			helper.setBlock(new BlockPos(5, 1, 5), Blocks.DIRT);
			helper.setBlock(new BlockPos(5, 2, 5), Blocks.GLASS);
			// Select the UPPER half: the whole door moves. Saved look yaw 0 = facing south.
			arm(helper, player, savedPos(helper, 0.5, 1.0, 7.5), hit(helper, new BlockPos(5, 0, 5), Direction.UP, 0.0, 0.0F, 60.0F), new BlockPos(2, 2, 2));
			use(player);
			BlockState lower = at(helper, new BlockPos(5, 1, 5));
			BlockState upper = at(helper, new BlockPos(5, 2, 5));
			check(helper, lower.is(Blocks.OAK_DOOR) && lower.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER, "door lower half not at the destination: " + lower);
			check(helper, upper.is(Blocks.OAK_DOOR) && upper.getValue(DoorBlock.HALF) == DoubleBlockHalf.UPPER, "door upper half not at the destination: " + upper);
			check(helper, lower.getValue(DoorBlock.FACING) == Direction.SOUTH && upper.getValue(DoorBlock.FACING) == Direction.SOUTH, "door facing not from the placement context: " + lower);
			check(helper, lower.getValue(DoorBlock.HINGE) == upper.getValue(DoorBlock.HINGE), "door halves disagree on the hinge");
			check(helper, at(helper, new BlockPos(2, 1, 2)).is(Blocks.DIRT) && at(helper, new BlockPos(2, 2, 2)).is(Blocks.GLASS),
					"occupants not swapped into the matching original cells");

			// Bed: foot (2,1,5) facing north (head at (2,1,4)); placed looking east, so it turns to face east.
			helper.setBlock(new BlockPos(2, 1, 5), Blocks.RED_BED.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH).setValue(BlockStateProperties.BED_PART, BedPart.FOOT));
			helper.setBlock(new BlockPos(2, 1, 4), Blocks.RED_BED.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH).setValue(BlockStateProperties.BED_PART, BedPart.HEAD));
			helper.setBlock(new BlockPos(6, 1, 2), Blocks.PUMPKIN);       // where the head will land
			helper.setBlock(new BlockPos(5, 1, 3), Blocks.MELON);         // an unused candidate cell, must stay
			arm(helper, player, savedPos(helper, 0.5, 1.0, 7.5), hit(helper, new BlockPos(5, 0, 2), Direction.UP, 0.0, -90.0F, 60.0F), new BlockPos(2, 1, 4));
			use(player);
			BlockState foot = at(helper, new BlockPos(5, 1, 2));
			BlockState head = at(helper, new BlockPos(6, 1, 2));
			check(helper, foot.is(Blocks.RED_BED) && foot.getValue(BlockStateProperties.BED_PART) == BedPart.FOOT
					&& foot.getValue(BlockStateProperties.HORIZONTAL_FACING) == Direction.EAST, "bed foot wrong: " + foot);
			check(helper, head.is(Blocks.RED_BED) && head.getValue(BlockStateProperties.BED_PART) == BedPart.HEAD
					&& head.getValue(BlockStateProperties.HORIZONTAL_FACING) == Direction.EAST, "bed head wrong: " + head);
			check(helper, at(helper, new BlockPos(2, 1, 4)).is(Blocks.PUMPKIN), "pumpkin not swapped into the bed head's original cell");
			check(helper, at(helper, new BlockPos(2, 1, 5)).isAir(), "bed foot's original cell not empty");
			check(helper, at(helper, new BlockPos(5, 1, 3)).is(Blocks.MELON), "an unused candidate cell was changed");
			check(helper, droppedItems(helper) == 0, "a door or bed half popped off");
		} finally {
			cleanup(helper, player);
		}
		helper.succeed();
	}

	// --- block updates ---------------------------------------------------------------------------

	@GameTest
	public void fenceDisconnectsAfterNeighbourMoves(GameTestHelper helper) {
		floor(helper);
		ServerPlayer player = owner(helper, 0.5, 1.0, 7.5);
		try {
			helper.setBlock(new BlockPos(2, 1, 2), Blocks.OAK_FENCE);
			helper.setBlock(new BlockPos(3, 1, 2), Blocks.STONE);
			check(helper, at(helper, new BlockPos(2, 1, 2)).getValue(FenceBlock.EAST), "precondition: fence not connected to the stone");
			helper.setBlock(new BlockPos(4, 1, 6), Blocks.OAK_FENCE);
			arm(helper, player, savedPos(helper, 0.5, 1.0, 7.5), hit(helper, new BlockPos(5, 0, 6), Direction.UP, 0.0, 0.0F, 60.0F), new BlockPos(3, 1, 2));
			use(player);
			check(helper, at(helper, new BlockPos(5, 1, 6)).is(Blocks.STONE), "stone not moved");
			check(helper, !at(helper, new BlockPos(2, 1, 2)).getValue(FenceBlock.EAST), "fence still connected after its neighbour moved away");
			check(helper, at(helper, new BlockPos(4, 1, 6)).getValue(FenceBlock.EAST), "fence at the destination did not connect to the arriving stone");
		} finally {
			cleanup(helper, player);
		}
		helper.succeed();
	}

	// --- refusals ----------------------------------------------------------------------------------

	@GameTest
	public void refusesBedrock(GameTestHelper helper) {
		floor(helper);
		ServerPlayer player = owner(helper, 1.5, 1.0, 1.5);
		try {
			helper.setBlock(new BlockPos(4, 1, 1), Blocks.BEDROCK);
			leftClick(helper, player, new Vec3(4.0, 1.5, 1.5));
			CompassState state = RecoveryCompassEffect.state(player);
			check(helper, !state.hasSelection(), "bedrock was selected");

			// A swap must never move bedrock either: destination (5,1,5) holds bedrock.
			helper.setBlock(new BlockPos(1, 1, 5), Blocks.GOLD_BLOCK);
			helper.setBlock(new BlockPos(5, 1, 5), Blocks.BEDROCK);
			arm(helper, player, savedPos(helper, 1.5, 1.0, 7.5), hit(helper, new BlockPos(5, 0, 5), Direction.UP, 0.0, 0.0F, 60.0F), new BlockPos(1, 1, 5));
			use(player);
			check(helper, at(helper, new BlockPos(5, 1, 5)).is(Blocks.BEDROCK), "bedrock was moved");
			check(helper, at(helper, new BlockPos(1, 1, 5)).is(Blocks.GOLD_BLOCK), "gold moved although the destination was bedrock");
			check(helper, !state.hasSelection(), "selection kept although the move was refused");
			check(helper, player.position().distanceTo(helper.absoluteVec(new Vec3(1.5, 1.0, 7.5))) < 1.0E-6, "player not teleported on a refused move");
		} finally {
			cleanup(helper, player);
		}
		helper.succeed();
	}

	// --- entities ----------------------------------------------------------------------------------

	@GameTest
	public void teleportsSelectedEntity(GameTestHelper helper) {
		floor(helper);
		ServerPlayer player = owner(helper, 1.5, 1.0, 1.5);
		try {
			Pig pig = helper.spawn(EntityType.PIG, new BlockPos(4, 1, 1));
			pig.setNoAi(true);
			pig.setCustomName(Component.literal("Wilbur"));
			leftClick(helper, player, Vec3.atBottomCenterOf(new BlockPos(4, 1, 1)).add(0.0, 0.45, 0.0));
			CompassState state = RecoveryCompassEffect.state(player);
			check(helper, pig.getUUID().equals(state.selectedEntity), "pig not selected");

			state.pos = savedPos(helper, 1.5, 1.0, 6.5);
			state.posLook = hit(helper, new BlockPos(5, 0, 5), Direction.UP, 0.0, 0.0F, 60.0F);
			use(player);
			Vec3 expected = helper.absoluteVec(new Vec3(5.5, 1.0, 5.5));
			check(helper, pig.isAlive() && pig.position().distanceTo(expected) < 1.0E-6, "pig not moved onto the target: " + pig.position());
			check(helper, "Wilbur".equals(pig.getCustomName().getString()), "pig lost its data");
			check(helper, !state.hasSelection(), "selection not cleared after the move");
		} finally {
			cleanup(helper, player);
		}
		helper.succeed();
	}

	// --- selection ---------------------------------------------------------------------------------

	@GameTest
	public void leftClickSelectsDeselectsAndMoves(GameTestHelper helper) {
		floor(helper);
		ServerPlayer player = owner(helper, 1.5, 1.0, 1.5);
		try {
			helper.setBlock(new BlockPos(4, 1, 1), Blocks.GOLD_BLOCK);
			Zombie zombie = helper.spawn(EntityType.ZOMBIE, new BlockPos(1, 1, 4));
			zombie.setNoAi(true);
			CompassState state = RecoveryCompassEffect.state(player);
			GlobalPos gold = GlobalPos.of(helper.getLevel().dimension(), helper.absolutePos(new BlockPos(4, 1, 1)));
			Vec3 standing = player.position();

			// Nothing selected: select. Same thing again: deselect.
			leftClick(helper, player, new Vec3(4.0, 1.5, 1.5));
			check(helper, gold.equals(state.selectedBlock) && state.selectedEntity == null, "gold not selected");
			leftClick(helper, player, new Vec3(4.0, 1.5, 1.5));
			check(helper, !state.hasSelection(), "clicking the selected block did not deselect it");
			check(helper, at(helper, new BlockPos(4, 1, 1)).is(Blocks.GOLD_BLOCK), "deselecting moved the block");

			// Entity selected: clicking the entity deselects, clicking elsewhere moves it (no selection swap).
			Vec3 zombieAim = Vec3.atBottomCenterOf(new BlockPos(1, 1, 4)).add(0.0, 1.0, 0.0);
			leftClick(helper, player, zombieAim);
			check(helper, zombie.getUUID().equals(state.selectedEntity) && state.selectedBlock == null, "zombie not selected");
			leftClick(helper, player, zombieAim);
			check(helper, !state.hasSelection(), "clicking the selected entity did not deselect it");
			leftClick(helper, player, zombieAim);
			check(helper, state.selectedEntity != null, "zombie not re-selected");

			state.pos = savedPos(helper, 1.5, 1.0, 6.5);
			state.posLook = hit(helper, new BlockPos(5, 0, 5), Direction.UP, 0.0, 0.0F, 60.0F);
			CompassState.SavedPos pos = state.pos;
			CompassState.SavedLook posLook = state.posLook;

			leftClick(helper, player, new Vec3(4.0, 1.5, 1.5)); // west face of the gold: the zombie goes to (3,1,1)
			Vec3 expected = helper.absoluteVec(new Vec3(3.5, 1.0, 1.5));
			check(helper, zombie.isAlive() && zombie.position().distanceTo(expected) < 1.0E-6, "zombie not moved to the looked-at spot: " + zombie.position());
			check(helper, at(helper, new BlockPos(4, 1, 1)).is(Blocks.GOLD_BLOCK), "the block under the crosshair was selected instead of being the target");
			check(helper, !state.hasSelection(), "selection not cleared after the move");
			check(helper, player.position().equals(standing), "left click move teleported the player");
			check(helper, pos.equals(state.pos) && posLook.equals(state.posLook), "left click move changed pos / pos_look");
			check(helper, zombie.getHealth() == zombie.getMaxHealth(), "left click hurt the zombie");
		} finally {
			cleanup(helper, player);
		}
		helper.succeed();
	}

	@GameTest
	public void leftClickMovesBlockWithoutTeleport(GameTestHelper helper) {
		floor(helper);
		ServerPlayer player = owner(helper, 1.5, 1.0, 1.5);
		try {
			helper.setBlock(new BlockPos(4, 1, 1), Blocks.GOLD_BLOCK);
			CompassState state = RecoveryCompassEffect.state(player);
			state.pos = savedPos(helper, 6.5, 1.0, 6.5);
			state.posLook = hit(helper, new BlockPos(6, 0, 6), Direction.UP, 0.0, 0.0F, 60.0F);
			CompassState.SavedPos pos = state.pos;
			CompassState.SavedLook posLook = state.posLook;
			Vec3 standing = player.position();

			leftClick(helper, player, new Vec3(4.0, 1.5, 1.5));
			check(helper, state.selectedBlock != null, "gold not selected");
			leftClick(helper, player, new Vec3(4.5, 1.0, 4.5)); // top of the floor at (4,0,4): lands in (4,1,4)
			check(helper, at(helper, new BlockPos(4, 1, 4)).is(Blocks.GOLD_BLOCK), "gold not moved to the looked-at cell");
			check(helper, at(helper, new BlockPos(4, 1, 1)).isAir(), "gold left behind");
			check(helper, player.position().equals(standing), "player teleported by a left click move");
			check(helper, pos.equals(state.pos) && posLook.equals(state.posLook), "pos / pos_look changed by a left click move");
			check(helper, !state.hasSelection(), "selection not cleared");
			check(helper, droppedItems(helper) == 0, "items dropped");

			// Nothing in range under the crosshair: the point at max range along the view.
			leftClick(helper, player, new Vec3(4.0, 1.5, 4.5)); // select the gold again (its west face)
			// aim straight up: nothing is hit, the target is the cell 5 blocks along the view
			leftClick(helper, player, new Vec3(1.5, 7.9, 1.5));
			BlockPos expected = BlockPos.containing(player.getEyePosition().add(0.0, RecoveryCompassEffect.BLOCK_RANGE, 0.0));
			check(helper, helper.getLevel().getBlockState(expected).is(Blocks.GOLD_BLOCK), "gold not moved to the max range point " + expected);
			check(helper, at(helper, new BlockPos(4, 1, 4)).isAir(), "gold left behind at the previous cell");
		} finally {
			cleanup(helper, player);
		}
		helper.succeed();
	}

	// --- forced placement ------------------------------------------------------------------------

	@GameTest
	public void forcedTorchWithoutSupportBreaks(GameTestHelper helper) {
		floor(helper);
		ServerPlayer player = owner(helper, 0.5, 1.0, 7.5);
		try {
			// A standing torch forced into mid-air: its own placement says yes, the update breaks it.
			helper.setBlock(new BlockPos(1, 1, 1), Blocks.TORCH);
			helper.setBlock(new BlockPos(4, 3, 1), Blocks.STONE);
			arm(helper, player, savedPos(helper, 0.5, 1.0, 7.5), hit(helper, new BlockPos(4, 3, 1), Direction.EAST, 0.0, -90.0F, 0.0F), new BlockPos(1, 1, 1));
			use(player);
			check(helper, at(helper, new BlockPos(5, 3, 1)).isAir(), "unsupported torch stayed: " + at(helper, new BlockPos(5, 3, 1)));
			check(helper, at(helper, new BlockPos(1, 1, 1)).isAir(), "torch left behind");
			check(helper, droppedItems(helper) == 1, "broken torch did not drop (items: " + droppedItems(helper) + ")");

			// A wall torch on top of a lone block has no wall to hang on: placement returns nothing, it is placed anyway, then pops.
			helper.setBlock(new BlockPos(1, 1, 3), Blocks.WALL_TORCH.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST));
			helper.setBlock(new BlockPos(4, 3, 4), Blocks.STONE);
			arm(helper, player, savedPos(helper, 0.5, 1.0, 7.5), hit(helper, new BlockPos(4, 3, 4), Direction.UP, 0.0, -90.0F, 0.0F), new BlockPos(1, 1, 3));
			use(player);
			check(helper, at(helper, new BlockPos(4, 4, 4)).isAir(), "unsupported wall torch stayed: " + at(helper, new BlockPos(4, 4, 4)));
			check(helper, at(helper, new BlockPos(1, 1, 3)).isAir(), "wall torch left behind");
			check(helper, droppedItems(helper) == 2, "broken wall torch did not drop (items: " + droppedItems(helper) + ")");

			// A supported torch is not touched by the update.
			helper.setBlock(new BlockPos(1, 1, 5), Blocks.TORCH);
			arm(helper, player, savedPos(helper, 0.5, 1.0, 7.5), hit(helper, new BlockPos(5, 0, 6), Direction.UP, 0.0, 0.0F, 45.0F), new BlockPos(1, 1, 5));
			use(player);
			check(helper, at(helper, new BlockPos(5, 1, 6)).is(Blocks.TORCH), "supported torch was lost");
			check(helper, droppedItems(helper) == 2, "supported torch dropped");
		} finally {
			cleanup(helper, player);
		}
		helper.succeed();
	}

	@GameTest
	public void forcedDestinationIgnoresEntitiesAndSupport(GameTestHelper helper) {
		floor(helper);
		ServerPlayer player = owner(helper, 0.5, 1.0, 7.5);
		try {
			// An entity standing in the target cell no longer refuses the move.
			Pig pig = helper.spawn(EntityType.PIG, new BlockPos(5, 1, 5));
			pig.setNoAi(true);
			helper.setBlock(new BlockPos(1, 1, 1), Blocks.GOLD_BLOCK);
			arm(helper, player, savedPos(helper, 0.5, 1.0, 7.5), hit(helper, new BlockPos(5, 0, 5), Direction.UP, 0.0, 0.0F, 45.0F), new BlockPos(1, 1, 1));
			use(player);
			check(helper, at(helper, new BlockPos(5, 1, 5)).is(Blocks.GOLD_BLOCK), "gold refused because an entity is in the way");

			// So does the arriving player's own spot.
			helper.setBlock(new BlockPos(1, 1, 3), Blocks.GOLD_BLOCK);
			arm(helper, player, savedPos(helper, 3.5, 1.0, 3.5), hit(helper, new BlockPos(3, 0, 3), Direction.UP, 0.0, 0.0F, 45.0F), new BlockPos(1, 1, 3));
			use(player);
			check(helper, at(helper, new BlockPos(3, 1, 3)).is(Blocks.GOLD_BLOCK), "gold refused because the player arrives there");
		} finally {
			cleanup(helper, player);
		}
		helper.succeed();
	}

	@GameTest
	public void naturalLeavesStayNaturalAfterMove(GameTestHelper helper) {
		floor(helper);
		ServerPlayer player = owner(helper, 0.5, 1.0, 7.5);
		try {
			BlockState natural = Blocks.OAK_LEAVES.defaultBlockState()
					.setValue(LeavesBlock.PERSISTENT, false).setValue(LeavesBlock.DISTANCE, 7);
			BlockState placedByPlayer = natural.setValue(LeavesBlock.PERSISTENT, true);
			helper.setBlock(new BlockPos(1, 1, 1), natural);
			helper.setBlock(new BlockPos(1, 1, 3), placedByPlayer);

			arm(helper, player, savedPos(helper, 0.5, 1.0, 7.5), hit(helper, new BlockPos(5, 0, 1), Direction.UP, 0.0, 0.0F, 45.0F), new BlockPos(1, 1, 1));
			use(player);
			BlockState moved = at(helper, new BlockPos(5, 1, 1));
			check(helper, moved.is(Blocks.OAK_LEAVES) && !moved.getValue(LeavesBlock.PERSISTENT), "natural leaves became persistent: " + moved);
			check(helper, moved.getValue(LeavesBlock.DISTANCE) == 7, "leaves distance not carried over: " + moved);
			// They decay like any natural leaves: a random tick removes them.
			moved.randomTick(helper.getLevel(), helper.absolutePos(new BlockPos(5, 1, 1)), helper.getLevel().getRandom());
			check(helper, at(helper, new BlockPos(5, 1, 1)).isAir(), "moved natural leaves did not decay");

			arm(helper, player, savedPos(helper, 0.5, 1.0, 7.5), hit(helper, new BlockPos(5, 0, 3), Direction.UP, 0.0, 0.0F, 45.0F), new BlockPos(1, 1, 3));
			use(player);
			BlockState kept = at(helper, new BlockPos(5, 1, 3));
			check(helper, kept.is(Blocks.OAK_LEAVES) && kept.getValue(LeavesBlock.PERSISTENT), "persistent leaves lost their flag: " + kept);
		} finally {
			cleanup(helper, player);
		}
		helper.succeed();
	}

	// --- clearing the selection --------------------------------------------------------------------

	@GameTest
	public void selectionClearsOnSlotChangeToggleAndRemoval(GameTestHelper helper) {
		floor(helper);
		ServerPlayer player = owner(helper, 1.5, 1.0, 1.5);
		try {
			helper.setBlock(new BlockPos(4, 1, 1), Blocks.GOLD_BLOCK);
			CompassState state = RecoveryCompassEffect.state(player);

			// Switching the selected Artifice slot away from the compass.
			leftClick(helper, player, new Vec3(4.0, 1.5, 1.5));
			check(helper, state.hasSelection(), "precondition: gold selected");
			ArtificeServer.selectForTest(player, 1);
			check(helper, !state.hasSelection(), "selection survived switching away from the compass");
			ArtificeServer.selectForTest(player, 0);
			check(helper, !state.hasSelection(), "selection came back when switching back to the compass");

			// Turning the Artifice hotbar off.
			leftClick(helper, player, new Vec3(4.0, 1.5, 1.5));
			check(helper, state.hasSelection(), "precondition: gold selected again");
			ArtificeServer.toggleForTest(player, false);
			check(helper, !state.hasSelection(), "selection survived turning Artifice off");
			ArtificeServer.toggleForTest(player, true);
			check(helper, !state.hasSelection(), "selection came back when Artifice was turned on");

			// The compass leaves its slot (checked every tick).
			leftClick(helper, player, new Vec3(4.0, 1.5, 1.5));
			check(helper, state.hasSelection(), "precondition: gold selected a third time");
			ArtificeVault vault = ArtificeServer.vault(player);
			vault.set(0, new ItemStack(Items.STICK));
			ArtificeServer.effectsValidate(player);
			check(helper, !state.hasSelection(), "selection survived the compass leaving its slot");
		} finally {
			cleanup(helper, player);
		}
		helper.succeed();
	}

	@GameTest
	public void selectionClearsWhenAMoveFails(GameTestHelper helper) {
		floor(helper);
		ServerPlayer player = owner(helper, 1.5, 1.0, 1.5);
		try {
			helper.setBlock(new BlockPos(4, 1, 1), Blocks.GOLD_BLOCK);
			CompassState state = RecoveryCompassEffect.state(player);

			// Left click move of a block that has meanwhile vanished: the move fails, the selection is dropped.
			leftClick(helper, player, new Vec3(4.0, 1.5, 1.5));
			check(helper, state.hasSelection(), "precondition: gold selected");
			helper.setBlock(new BlockPos(4, 1, 1), Blocks.AIR);
			leftClick(helper, player, new Vec3(4.5, 1.0, 4.5));
			check(helper, !state.hasSelection(), "selection kept after a failed left click move");
			check(helper, at(helper, new BlockPos(4, 1, 4)).isAir(), "something was placed by a failed move");

			// Right click move into an immovable block: the player still teleports, the selection is dropped.
			helper.setBlock(new BlockPos(1, 1, 5), Blocks.GOLD_BLOCK);
			helper.setBlock(new BlockPos(5, 1, 5), Blocks.BEDROCK);
			arm(helper, player, savedPos(helper, 1.5, 1.0, 7.5), hit(helper, new BlockPos(5, 0, 5), Direction.UP, 0.0, 0.0F, 60.0F), new BlockPos(1, 1, 5));
			use(player);
			check(helper, at(helper, new BlockPos(1, 1, 5)).is(Blocks.GOLD_BLOCK) && at(helper, new BlockPos(5, 1, 5)).is(Blocks.BEDROCK), "a refused move changed blocks");
			check(helper, !state.hasSelection(), "selection kept after a refused right click move");
		} finally {
			cleanup(helper, player);
		}
		helper.succeed();
	}

	@GameTest
	public void neverBreaksOrAttacksWhileActive(GameTestHelper helper) {
		floor(helper);
		ServerPlayer player = owner(helper, 1.5, 1.0, 1.5);
		try {
			player.setGameMode(GameType.CREATIVE);
			BlockPos stone = helper.absolutePos(new BlockPos(3, 1, 1));
			helper.setBlock(new BlockPos(3, 1, 1), Blocks.STONE);
			int maxY = helper.getLevel().getMaxY();
			player.gameMode.handleBlockBreakAction(stone, ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK, Direction.UP, maxY, 1);
			check(helper, helper.getLevel().getBlockState(stone).is(Blocks.STONE), "creative left click broke a block with the compass active");

			Zombie zombie = helper.spawn(EntityType.ZOMBIE, new BlockPos(1, 1, 3));
			zombie.setNoAi(true);
			ArtificeGameTests.fullyCharge(player);
			player.attack(zombie);
			check(helper, zombie.getHealth() == zombie.getMaxHealth(), "attack went through with the compass active");

			// Control: with Artifice off the same packet does break the block.
			ArtificeServer.toggleForTest(player, false);
			player.gameMode.handleBlockBreakAction(stone, ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK, Direction.UP, maxY, 2);
			check(helper, helper.getLevel().getBlockState(stone).isAir(), "control: creative left click did not break the block with Artifice off");
		} finally {
			cleanup(helper, player);
		}
		helper.succeed();
	}

	// --- t744: everything works with an empty vanilla hotbar slot ---------------------------------

	/**
	 * The compass is not a consumable: with nothing in the selected vanilla hotbar slot, left click
	 * selects, right click saves then teleports, and left click moves the selection.
	 */
	@GameTest
	public void emptyVanillaHandCompassSelectSaveTeleportAndMove(GameTestHelper helper) {
		floor(helper);
		ServerPlayer player = owner(helper, 1.5, 1.0, 1.5);
		try {
			player.getInventory().setSelectedSlot(0);
			player.getInventory().setItem(0, ItemStack.EMPTY);
			check(helper, player.getInventory().getSelectedItem().isEmpty(), "test setup: the vanilla hotbar slot is not empty");
			check(helper, !Artifice.predictedConsuming(new ItemStack(Items.RECOVERY_COMPASS), player), "the compass is treated as a consumable");
			helper.setBlock(new BlockPos(4, 1, 1), Blocks.GOLD_BLOCK);
			helper.setBlock(new BlockPos(6, 1, 6), Blocks.DIAMOND_BLOCK);
			CompassState state = RecoveryCompassEffect.state(player);
			// left click selects
			leftClick(helper, player, new Vec3(4.0, 1.5, 1.5));
			check(helper, state.selectedBlock != null, "left click did not select with an empty hand");
			leftClick(helper, player, new Vec3(4.0, 1.5, 1.5)); // and deselects
			check(helper, !state.hasSelection(), "left click on the selection did not deselect");
			// right click saves, second right click teleports
			Vec3 a = player.position();
			rightClick(helper, player, new Vec3(4.0, 1.5, 1.5));
			check(helper, state.pos != null && state.posLook != null, "right click did not save with an empty hand");
			Vec3 b = helper.absoluteVec(new Vec3(3.5, 1.0, 6.5));
			player.teleportTo(b.x, b.y, b.z);
			rightClick(helper, player, new Vec3(6.0, 1.5, 6.5));
			check(helper, player.position().distanceTo(a) < 1.0E-6, "right click did not teleport with an empty hand: " + player.position());
			// left click select, then left click elsewhere moves it
			leftClick(helper, player, new Vec3(4.0, 1.5, 1.5));
			check(helper, state.selectedBlock != null, "gold not selected");
			leftClick(helper, player, new Vec3(4.5, 1.0, 4.5));
			check(helper, at(helper, new BlockPos(4, 1, 4)).is(Blocks.GOLD_BLOCK) && at(helper, new BlockPos(4, 1, 1)).isAir(), "left click did not move the gold with an empty hand");
			check(helper, player.getInventory().getSelectedItem().isEmpty(), "something appeared in the vanilla hand");
			ArtificeVault vault = ArtificeServer.vault(player);
			check(helper, vault != null && vault.get(0).is(Items.RECOVERY_COMPASS) && vault.get(0).getCount() == 1, "the Artifice compass changed");
		} finally {
			cleanup(helper, player);
		}
		helper.succeed();
	}

	// --- no action-bar text ----------------------------------------------------------------------

	@GameTest
	public void compassActionsSendNoActionBarText(GameTestHelper helper) {
		floor(helper);
		ServerPlayer player = owner(helper, 1.5, 1.0, 1.5);
		try {
			helper.setBlock(new BlockPos(4, 1, 1), Blocks.GOLD_BLOCK);
			helper.setBlock(new BlockPos(6, 1, 1), Blocks.BEDROCK);
			OverlayCapture.reset();
			// Select, deselect, select again, save (first right click), move (left click).
			leftClick(helper, player, new Vec3(4.0, 1.5, 1.5));
			leftClick(helper, player, new Vec3(4.0, 1.5, 1.5));
			leftClick(helper, player, new Vec3(4.0, 1.5, 1.5));
			rightClick(helper, player, new Vec3(4.0, 1.5, 1.5));
			leftClick(helper, player, new Vec3(4.5, 1.0, 4.5));
			// Immovable under the crosshair, and a right-click teleport of nothing selected.
			leftClick(helper, player, new Vec3(6.0, 1.5, 1.5));
			use(player);
			check(helper, OverlayCapture.messages().isEmpty(), "compass sent action-bar text: " + OverlayCapture.messages());
		} finally {
			cleanup(helper, player);
		}
		helper.succeed();
	}

	// --- waterlogged moves -----------------------------------------------------------------------

	@GameTest
	public void waterloggedBlockLeavesFluidAtOrigin(GameTestHelper helper) {
		floor(helper);
		ServerPlayer player = owner(helper, 0.5, 1.0, 7.5);
		try {
			BlockState wet = Blocks.STONE_SLAB.defaultBlockState()
					.setValue(SlabBlock.TYPE, SlabType.BOTTOM)
					.setValue(BlockStateProperties.WATERLOGGED, true);
			helper.setBlock(new BlockPos(1, 1, 1), wet);
			arm(helper, player, savedPos(helper, 0.5, 1.0, 7.5),
					hit(helper, new BlockPos(5, 0, 1), Direction.UP, 0.0, 0.0F, 45.0F), new BlockPos(1, 1, 1));
			use(player);
			BlockState dest = at(helper, new BlockPos(5, 1, 1));
			check(helper, dest.is(Blocks.STONE_SLAB) && dest.getValue(SlabBlock.TYPE) == SlabType.BOTTOM,
					"slab not moved: " + dest);
			check(helper, !dest.getValue(BlockStateProperties.WATERLOGGED) && dest.getFluidState().isEmpty(),
					"moved slab kept its water: " + dest);
			BlockState origin = at(helper, new BlockPos(1, 1, 1));
			check(helper, origin.is(Blocks.WATER) && origin.getFluidState().is(Fluids.WATER) && origin.getFluidState().isSource(),
					"origin did not keep a water source: " + origin);
			check(helper, droppedItems(helper) == 0, "items dropped");
		} finally {
			cleanup(helper, player);
		}
		helper.succeed();
	}

	@GameTest
	public void waterloggedBlockIntoWaterStaysWaterlogged(GameTestHelper helper) {
		floor(helper);
		ServerPlayer player = owner(helper, 0.5, 1.0, 7.5);
		try {
			BlockState wet = Blocks.OAK_FENCE.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true);
			helper.setBlock(new BlockPos(1, 1, 1), wet);
			helper.setBlock(new BlockPos(5, 1, 1), Blocks.WATER);
			arm(helper, player, savedPos(helper, 0.5, 1.0, 7.5),
					hit(helper, new BlockPos(5, 1, 1), Direction.UP, 0.0, 0.0F, 45.0F), new BlockPos(1, 1, 1));
			use(player);
			// Looking at the water block from above: the replaceable fluid is replaced, landing in (5,1,1).
			BlockState dest = at(helper, new BlockPos(5, 1, 1));
			check(helper, dest.is(Blocks.OAK_FENCE) && dest.getValue(BlockStateProperties.WATERLOGGED)
							&& dest.getFluidState().is(Fluids.WATER) && dest.getFluidState().isSource(),
					"fence moved into water was not waterlogged: " + dest);
			BlockState origin = at(helper, new BlockPos(1, 1, 1));
			check(helper, origin.is(Blocks.WATER) && origin.getFluidState().isSource(),
					"origin did not keep a water source: " + origin);
		} finally {
			cleanup(helper, player);
		}
		helper.succeed();
	}

	@GameTest
	public void leftClickMoveLeavesWaterAtOrigin(GameTestHelper helper) {
		floor(helper);
		ServerPlayer player = owner(helper, 1.5, 1.0, 1.5);
		try {
			BlockState wet = Blocks.STONE_SLAB.defaultBlockState()
					.setValue(SlabBlock.TYPE, SlabType.BOTTOM)
					.setValue(BlockStateProperties.WATERLOGGED, true);
			helper.setBlock(new BlockPos(4, 1, 1), wet);
			leftClick(helper, player, new Vec3(4.0, 1.5, 1.5));
			leftClick(helper, player, new Vec3(4.5, 1.0, 4.5));
			BlockState dest = at(helper, new BlockPos(4, 1, 4));
			check(helper, dest.is(Blocks.STONE_SLAB) && !dest.getValue(BlockStateProperties.WATERLOGGED),
					"left-click move kept the water on the slab: " + dest);
			BlockState origin = at(helper, new BlockPos(4, 1, 1));
			check(helper, origin.is(Blocks.WATER) && origin.getFluidState().isSource(),
					"origin did not keep a water source: " + origin);
		} finally {
			cleanup(helper, player);
		}
		helper.succeed();
	}

	// --- teleport sound --------------------------------------------------------------------------

	@GameTest
	public void playerTeleportPlaysSoundAtDepartureAndArrival(GameTestHelper helper) {
		floor(helper);
		ServerPlayer player = owner(helper, 1.5, 1.0, 1.5);
		try {
			helper.setBlock(new BlockPos(4, 1, 1), Blocks.GOLD_BLOCK);
			SoundCapture.reset();
			Vec3 a = player.position();
			rightClick(helper, player, new Vec3(4.0, 1.5, 1.5)); // save only
			check(helper, SoundCapture.of(RecoveryCompassEffect.TELEPORT_SOUND).isEmpty(), "saving a position played the teleport sound");
			Vec3 b = helper.absoluteVec(new Vec3(3.5, 1.0, 6.5));
			player.teleportTo(b.x, b.y, b.z);
			rightClick(helper, player, new Vec3(4.0, 1.5, 1.5)); // teleport back to a
			check(helper, player.position().distanceTo(a) < 1.0E-6, "player was not teleported to pos");
			var played = SoundCapture.of(RecoveryCompassEffect.TELEPORT_SOUND);
			check(helper, played.size() == 2, "expected departure and arrival teleport sounds, got " + played.size());
			var positions = played.stream().map(SoundCapture.Played::pos).toList();
			check(helper, hasSoundNear(positions, b, 1.0E-6), "no teleport sound at the departure position " + b + ": " + positions);
			check(helper, hasSoundNear(positions, a, 1.0E-6), "no teleport sound at the arrival position " + a + ": " + positions);
			for (var sound : played) {
				check(helper, sound.except() == null, "teleport sound excluded a player");
				check(helper, sound.source() == SoundSource.PLAYERS && sound.volume() == 1.0F && sound.pitch() == 1.0F,
						"teleport sound source/volume/pitch wrong: " + sound);
			}
		} finally {
			cleanup(helper, player);
		}
		helper.succeed();
	}

	// --- nether star does not trigger ---------------------------------------------------------------

	@GameTest
	public void netherStarDoesNotTriggerAbility(GameTestHelper helper) {
		floor(helper);
		ServerPlayer player = owner(helper, 1.5, 1.0, 1.5);
		try {
			ArtificeServer.vault(player).set(0, new ItemStack(Items.NETHER_STAR));
			check(helper, !Artifice.itemEffectActive(player), "the nether star activates the Artifice ability");
			check(helper, Artifice.itemEffectActive(swapVault(player, Items.RECOVERY_COMPASS)), "the recovery compass does not activate the Artifice ability");
			ArtificeServer.vault(player).set(0, new ItemStack(Items.NETHER_STAR));
			helper.setBlock(new BlockPos(4, 1, 1), Blocks.GOLD_BLOCK);
			CompassState state = RecoveryCompassEffect.state(player);
			SoundCapture.reset();
			leftClick(helper, player, new Vec3(4.0, 1.5, 1.5));
			check(helper, !state.hasSelection(), "left click with a nether star selected something");
			rightClick(helper, player, new Vec3(4.0, 1.5, 1.5));
			rightClick(helper, player, new Vec3(4.0, 1.5, 1.5));
			check(helper, state.pos == null, "right click with a nether star saved a position");
			check(helper, SoundCapture.of(RecoveryCompassEffect.TELEPORT_SOUND).isEmpty(), "nether star played the teleport sound");
		} finally {
			cleanup(helper, player);
		}
		helper.succeed();
	}

	private static ServerPlayer swapVault(ServerPlayer player, net.minecraft.world.item.Item item) {
		ArtificeServer.vault(player).set(0, new ItemStack(item));
		return player;
	}

	// --- teleport sound for moved blocks and entities ----------------------------------------------

	private static List<Vec3> teleportSounds() {
		return SoundCapture.of(RecoveryCompassEffect.TELEPORT_SOUND).stream().map(SoundCapture.Played::pos).toList();
	}

	private static boolean hasSoundNear(List<Vec3> sounds, Vec3 pos, double radius) {
		return sounds.stream().anyMatch(s -> s.distanceTo(pos) <= radius);
	}

	@GameTest
	public void leftClickBlockMovePlaysSoundAtOriginAndDestination(GameTestHelper helper) {
		floor(helper);
		ServerPlayer player = owner(helper, 1.5, 1.0, 1.5);
		try {
			helper.setBlock(new BlockPos(4, 1, 1), Blocks.GOLD_BLOCK);
			leftClick(helper, player, new Vec3(4.0, 1.5, 1.5));
			SoundCapture.reset();
			leftClick(helper, player, new Vec3(4.5, 1.0, 4.5)); // top of the floor at (4,0,4): lands in (4,1,4)
			check(helper, at(helper, new BlockPos(4, 1, 4)).is(Blocks.GOLD_BLOCK), "gold not moved");
			List<Vec3> sounds = teleportSounds();
			check(helper, sounds.size() == 2, "expected two teleport sounds, got " + sounds);
			check(helper, hasSoundNear(sounds, Vec3.atCenterOf(helper.absolutePos(new BlockPos(4, 1, 1))), 0.01), "no sound at the block's origin: " + sounds);
			check(helper, hasSoundNear(sounds, Vec3.atCenterOf(helper.absolutePos(new BlockPos(4, 1, 4))), 0.01), "no sound at the block's destination: " + sounds);
		} finally {
			cleanup(helper, player);
		}
		helper.succeed();
	}

	@GameTest
	public void leftClickEntityMovePlaysSoundAtOriginAndDestination(GameTestHelper helper) {
		floor(helper);
		ServerPlayer player = owner(helper, 1.5, 1.0, 1.5);
		try {
			Zombie zombie = helper.spawn(EntityType.ZOMBIE, new BlockPos(1, 1, 4));
			zombie.setNoAi(true);
			Vec3 origin = zombie.position();
			Vec3 zombieAim = Vec3.atBottomCenterOf(new BlockPos(1, 1, 4)).add(0.0, 1.0, 0.0);
			leftClick(helper, player, zombieAim);
			check(helper, zombie.getUUID().equals(RecoveryCompassEffect.state(player).selectedEntity), "zombie not selected");
			SoundCapture.reset();
			leftClick(helper, player, new Vec3(4.0, 1.5, 1.5)); // west face of the floor-level... gold? none: floor block (4,0,1)
			Vec3 dest = zombie.position();
			check(helper, dest.distanceTo(origin) > 1.0, "zombie not moved: " + dest);
			List<Vec3> sounds = teleportSounds();
			check(helper, sounds.size() == 2, "expected two teleport sounds, got " + sounds);
			check(helper, hasSoundNear(sounds, origin, 0.01), "no sound at the entity's origin: " + sounds);
			check(helper, hasSoundNear(sounds, dest, 0.01), "no sound at the entity's destination: " + sounds);
		} finally {
			cleanup(helper, player);
		}
		helper.succeed();
	}

	@GameTest
	public void refusedBlockMovePlaysNoTeleportSound(GameTestHelper helper) {
		floor(helper);
		ServerPlayer player = owner(helper, 1.5, 1.0, 7.5);
		try {
			helper.setBlock(new BlockPos(1, 1, 5), Blocks.GOLD_BLOCK);
			helper.setBlock(new BlockPos(5, 1, 5), Blocks.BEDROCK);
			CompassState state = RecoveryCompassEffect.state(player);
			// Same setup as refusesBedrock: right click moves the gold into the bedrock (refused), player still teleports.
			// Player stands away from the saved pos, so its own departure and arrival are distinct spots.
			Vec3 departure = helper.absoluteVec(new Vec3(6.5, 1.0, 1.5));
			player.teleportTo(departure.x, departure.y, departure.z);
			Vec3 arrival = helper.absoluteVec(new Vec3(1.5, 1.0, 7.5));
			arm(helper, player, savedPos(helper, 1.5, 1.0, 7.5), hit(helper, new BlockPos(5, 0, 5), Direction.UP, 0.0, 0.0F, 60.0F), new BlockPos(1, 1, 5));
			SoundCapture.reset();
			use(player);
			check(helper, at(helper, new BlockPos(1, 1, 5)).is(Blocks.GOLD_BLOCK) && at(helper, new BlockPos(5, 1, 5)).is(Blocks.BEDROCK), "a refused move changed blocks");
			List<Vec3> sounds = teleportSounds();
			check(helper, sounds.size() == 2, "a refused block move should add no sounds beyond the player's departure and arrival, got " + sounds);
			check(helper, hasSoundNear(sounds, departure, 0.01) && hasSoundNear(sounds, arrival, 0.01), "player departure/arrival sounds missing: " + sounds);
		} finally {
			cleanup(helper, player);
		}
		helper.succeed();
	}

	@GameTest
	public void rightClickCarryingBlockPlaysOncePerPosition(GameTestHelper helper) {
		floor(helper);
		ServerPlayer player = owner(helper, 0.5, 1.0, 7.5);
		try {
			helper.setBlock(new BlockPos(1, 1, 1), Blocks.GOLD_BLOCK);
			// Saved pos (player arrival) is inside the gold block's origin cell: dedupe to one sound there.
			arm(helper, player, savedPos(helper, 1.5, 1.0, 1.5), hit(helper, new BlockPos(5, 0, 1), Direction.UP, 0.0, 0.0F, 45.0F), new BlockPos(1, 1, 1));
			SoundCapture.reset();
			use(player);
			check(helper, at(helper, new BlockPos(5, 1, 1)).is(Blocks.GOLD_BLOCK), "gold not moved");
			List<Vec3> sounds = teleportSounds();
			check(helper, sounds.size() == 3, "expected block origin (shared with player arrival) + block destination + player departure, got " + sounds);
			check(helper, hasSoundNear(sounds, Vec3.atCenterOf(helper.absolutePos(new BlockPos(5, 1, 1))), 0.01), "no sound at the block's destination: " + sounds);
		} finally {
			cleanup(helper, player);
		}
		helper.succeed();
	}

	@GameTest
	public void rightClickCarryingBlockAtDistinctSpotsPlaysThreeSounds(GameTestHelper helper) {
		floor(helper);
		ServerPlayer player = owner(helper, 0.5, 1.0, 7.5);
		try {
			helper.setBlock(new BlockPos(1, 1, 1), Blocks.GOLD_BLOCK);
			Vec3 arrival = helper.absoluteVec(new Vec3(6.5, 1.0, 6.5));
			arm(helper, player, savedPos(helper, 6.5, 1.0, 6.5), hit(helper, new BlockPos(5, 0, 1), Direction.UP, 0.0, 0.0F, 45.0F), new BlockPos(1, 1, 1));
			SoundCapture.reset();
			use(player);
			check(helper, at(helper, new BlockPos(5, 1, 1)).is(Blocks.GOLD_BLOCK), "gold not moved");
			List<Vec3> sounds = teleportSounds();
			check(helper, sounds.size() == 4, "expected block origin + block destination + player departure + player arrival, got " + sounds);
			check(helper, hasSoundNear(sounds, Vec3.atCenterOf(helper.absolutePos(new BlockPos(1, 1, 1))), 0.01), "no sound at the block's origin: " + sounds);
			check(helper, hasSoundNear(sounds, Vec3.atCenterOf(helper.absolutePos(new BlockPos(5, 1, 1))), 0.01), "no sound at the block's destination: " + sounds);
			check(helper, hasSoundNear(sounds, arrival, 0.01), "no sound at the player's arrival: " + sounds);
		} finally {
			cleanup(helper, player);
		}
		helper.succeed();
	}

	@GameTest
	public void rightClickCarryingEntityPlaysOncePerPosition(GameTestHelper helper) {
		floor(helper);
		ServerPlayer player = owner(helper, 0.5, 1.0, 7.5);
		try {
			Zombie zombie = helper.spawn(EntityType.ZOMBIE, new BlockPos(1, 1, 1));
			zombie.setNoAi(true);
			Vec3 origin = zombie.position();
			CompassState state = RecoveryCompassEffect.state(player);
			// Saved pos (player arrival) is the zombie's own cell.
			state.pos = savedPos(helper, 1.5, 1.0, 1.5);
			state.posLook = hit(helper, new BlockPos(5, 0, 5), Direction.UP, 0.0, 0.0F, 45.0F);
			state.selectEntity(zombie.getUUID());
			Vec3 departure = player.position();
			SoundCapture.reset();
			use(player);
			Vec3 dest = zombie.position();
			check(helper, dest.distanceTo(origin) > 1.0, "zombie not moved: " + dest);
			List<Vec3> sounds = teleportSounds();
			check(helper, sounds.size() == 3, "expected entity origin (shared with player arrival) + entity destination + player departure, got " + sounds);
			check(helper, hasSoundNear(sounds, origin, 1.0), "no sound at the entity's origin: " + sounds);
			check(helper, hasSoundNear(sounds, dest, 0.01), "no sound at the entity's destination: " + sounds);
			check(helper, hasSoundNear(sounds, departure, 0.01), "no sound at the player's departure: " + sounds);
		} finally {
			cleanup(helper, player);
		}
		helper.succeed();
	}
}
