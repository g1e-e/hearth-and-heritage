package dev.g1ee.hearthandheritage.ember;

import dev.g1ee.hearthandheritage.compat.Compat;
import dev.g1ee.hearthandheritage.timefreeze.TimeFreeze;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.portal.PortalShape;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * What an ignited Ember's flame lights. Blocks that burn fuel burn for as long as the Ember still does. Anything
 * else is clicked with flint and steel and then a fire charge, the way a player would, so it works for every block
 * of any mod that reacts to those. The flame leaves no loose fire behind.
 */
public final class FireLighting {
	private static final List<Item> LIGHTERS = List.of(Items.FLINT_AND_STEEL, Items.FIRE_CHARGE);
	/** Tells clients, but no neighbouring blocks. */
	private static final int QUIETLY = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

	/** Set while a lighter is used here; {@code LighterItemMixin} then lets it light blocks but not place fire. */
	private static boolean onlyLighting;

	private FireLighting() {
	}

	public static boolean isOnlyLighting() {
		return onlyLighting;
	}

	/**
	 * Every block between the two points, up to and including the one that stops the stream there.
	 *
	 * @param center whether this is the middle of the stream, which also tries for other mods' portals
	 */
	static void alongStream(ServerLevel level, ServerPlayer player, Vec3 from, Vec3 to, int fuel, boolean center) {
		if (!player.mayBuild()) {
			return;
		}
		Vec3 inside = to.add(to.subtract(from).normalize().scale(0.01)); // into the block, not just up to it
		BlockGetter.traverseBlocks(from, inside, level, (l, pos) -> {
			reach(l, player, pos.immutable(), from, inside, fuel, center);
			return null;
		}, l -> null);
	}

	private static void reach(ServerLevel level, ServerPlayer player, BlockPos pos, Vec3 from, Vec3 to, int fuel, boolean center) {
		if (!level.mayInteract(player, pos) || TimeFreeze.isFrozen(level, pos)) {
			return;
		}
		BlockState state = level.getBlockState(pos);
		if (state.isAir()) {
			// Breathing through an unlit nether portal is enough, no need to hit the frame.
			if (PortalShape.findEmptyPortalShape(level, pos, player.getDirection().getClockWise().getAxis()).isPresent()) {
				lightPortal(level, pos);
			}
			return;
		}
		BlockHitResult hit = state.getShape(level, pos).clip(from, to, pos);
		if (hit != null && !fuel(level, pos, state, fuel) && !state.getValueOrElse(BlockStateProperties.LIT, false) && !light(level, player, state, hit) && center) {
			lightPortal(level, pos.relative(hit.getDirection())); // other mods' portals, whose frames only they know
		}
	}

	/** Returns whether the block is one that burns fuel. */
	private static boolean fuel(ServerLevel level, BlockPos pos, BlockState state, int ticks) {
		BlockEntity entity = level.getBlockEntity(pos);
		if (entity instanceof AbstractFurnaceBlockEntity furnace) {
			boolean wasLit = state.getValueOrElse(BlockStateProperties.LIT, false);
			((LongBurning) furnace).hearthAndHeritage$burnFor(ticks);
			if (!wasLit && state.hasProperty(BlockStateProperties.LIT)) {
				level.setBlock(pos, state.setValue(BlockStateProperties.LIT, true), Block.UPDATE_ALL);
				level.playSound(null, pos, SoundEvents.FIRECHARGE_USE, SoundSource.BLOCKS, 0.6F, 1.0F);
			}
			furnace.setChanged();
			return true;
		}
		return entity != null && Compat.burnFor(entity, ticks);
	}

	private static boolean light(ServerLevel level, ServerPlayer player, BlockState state, BlockHitResult hit) {
		// Blocks that store items may take the lighter itself, so of those only the ones that can be lit are clicked.
		boolean clickable = level.getBlockEntity(hit.getBlockPos()) == null || state.hasProperty(BlockStateProperties.LIT);
		onlyLighting = true;
		try {
			for (Item lighter : LIGHTERS) {
				ItemStack stack = new ItemStack(lighter);
				if (clickable && state.useItemOn(stack, level, player, InteractionHand.MAIN_HAND, hit).consumesAction()
						|| stack.useOn(new UseOnContext(level, player, InteractionHand.MAIN_HAND, stack, hit)).consumesAction()) {
					return true;
				}
			}
			return false;
		} finally {
			onlyLighting = false;
		}
	}

	/** Portals light up when a fire is placed in them. If it stays a fire, it was no portal and goes out at once. */
	private static void lightPortal(ServerLevel level, BlockPos pos) {
		if (!level.isInWorldBounds(pos) || !level.getBlockState(pos).isAir()) {
			return;
		}
		level.setBlock(pos, BaseFireBlock.getState(level, pos), QUIETLY);
		BlockState now = level.getBlockState(pos);
		if (now.is(BlockTags.FIRE)) {
			level.setBlock(pos, Blocks.AIR.defaultBlockState(), QUIETLY);
		} else if (!now.isAir()) {
			level.playSound(null, pos, SoundEvents.FIRECHARGE_USE, SoundSource.BLOCKS, 1.0F, 1.0F);
		}
	}

	/** Implemented on furnaces by mixin: vanilla saves their burn time as a short, which is too small for this. */
	public interface LongBurning {
		/** Keeps the furnace burning for at least this many ticks from now. */
		void hearthAndHeritage$burnFor(int ticks);
	}
}
