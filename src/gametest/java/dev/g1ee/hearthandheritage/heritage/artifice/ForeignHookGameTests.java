package dev.g1ee.hearthandheritage.heritage.artifice;

import net.minecraft.world.entity.EntityType;
import dev.g1ee.hhtest.foreign.ForeignCapture;
import dev.g1ee.hhtest.foreign.ForeignCapture.Site;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.animal.pig.Pig;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.projectile.throwableitemprojectile.Snowball;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import static dev.g1ee.hearthandheritage.heritage.artifice.TridentGameTests.cleanup;
import static dev.g1ee.hearthandheritage.heritage.artifice.TridentGameTests.owner;
import static dev.g1ee.hearthandheritage.heritage.artifice.TridentGameTests.setup;

/**
 * TIN-13 chain-safety regression: another mod's GlitchCore-style capture {@code @Redirect} on a call
 * Artifice wraps must still run (and see a non-null stack) while Artifice substitutes its item. Before
 * the call-through change these hooks skipped the original inside an Artifice frame, leaving such a
 * capture unset, which is exactly what crashed GlitchCore in TIN-12.
 */
public final class ForeignHookGameTests {
	private static void check(GameTestHelper helper, boolean condition, String message) {
		if (!condition) {
			throw helper.assertionException(Component.literal(message));
		}
	}

	private static void ran(GameTestHelper helper, Site site, String action) {
		check(helper, ForeignCapture.calls(site) > 0 && ForeignCapture.seen(site) != null,
				action + ": another mod's capture on " + site + " did not run (calls " + ForeignCapture.calls(site) + ")");
	}

	private static void floor(GameTestHelper helper) {
		for (int x = 0; x < 5; x++) {
			for (int z = 0; z < 5; z++) {
				helper.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
			}
		}
	}

	@GameTest
	public void foreignCaptureRunsOnArtificeUse(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			setup(helper, owner, new ItemStack(Items.DIRT, 3), 1, new ItemStack(Items.SNOWBALL));
			ForeignCapture.reset();
			owner.gameMode.useItem(owner, helper.getLevel(), owner.getInventory().getSelectedItem(), InteractionHand.MAIN_HAND);
			ran(helper, Site.USE_ITEM, "Artifice throw");
			check(helper, !helper.getLevel().getEntitiesOfClass(Snowball.class, new AABB(owner.blockPosition()).inflate(16)).isEmpty(), "no snowball thrown");
			check(helper, owner.getInventory().getSelectedItem().getCount() == 2, "the throw was not paid with dirt");
			helper.succeed();
		} finally {
			cleanup(helper, owner);
		}
	}

	@GameTest
	public void foreignCaptureRunsOnArtificeUseOnBlockAndMining(GameTestHelper helper) {
		floor(helper);
		ServerPlayer owner = owner(helper);
		try {
			ArtificeVault vault = setup(helper, owner, new ItemStack(Items.DIRT, 2), 2, new ItemStack(Items.COBBLESTONE));
			ForeignCapture.reset();
			BlockPos floor = helper.absolutePos(new BlockPos(3, 0, 3));
			owner.gameMode.useItemOn(owner, helper.getLevel(), owner.getInventory().getSelectedItem(), InteractionHand.MAIN_HAND,
					new BlockHitResult(Vec3.atCenterOf(floor).add(0, 0.5, 0), Direction.UP, floor, false));
			ran(helper, Site.USE_ITEM_ON, "Artifice block placement");
			helper.assertBlockPresent(Blocks.COBBLESTONE, new BlockPos(3, 1, 3));
			vault.set(2, new ItemStack(Items.IRON_PICKAXE));
			ForeignCapture.reset();
			float speed = owner.getDestroySpeed(Blocks.STONE.defaultBlockState());
			ran(helper, Site.DESTROY_SPEED, "Artifice mining speed");
			check(helper, speed > 1.0F, "the Artifice pickaxe speed was not used: " + speed);
			helper.setBlock(new BlockPos(1, 1, 3), Blocks.STONE);
			check(helper, owner.gameMode.destroyBlock(helper.absolutePos(new BlockPos(1, 1, 3))), "mining failed");
			ran(helper, Site.DESTROY_BLOCK, "Artifice block break");
			helper.succeed();
		} finally {
			cleanup(helper, owner);
		}
	}

	@GameTest
	public void foreignCaptureRunsOnArtificeAttackAndInteract(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			setup(helper, owner, ItemStack.EMPTY, 0, new ItemStack(Items.DIAMOND_SWORD));
			Zombie zombie = helper.spawn(EntityType.ZOMBIE, new BlockPos(2, 1, 1));
			float before = zombie.getHealth();
			ForeignCapture.reset();
			ArtificeGameTests.fullyCharge(owner);
			owner.attack(zombie);
			ran(helper, Site.ATTACK_WEAPON, "Artifice melee");
			check(helper, ForeignCapture.seen(Site.ATTACK_WEAPON).is(Items.DIAMOND_SWORD) || ForeignCapture.seen(Site.ATTACK_WEAPON).isEmpty(),
					"capture saw an unexpected weapon: " + ForeignCapture.seen(Site.ATTACK_WEAPON));
			check(helper, before - zombie.getHealth() >= 6.5F, "Artifice sword damage changed: " + (before - zombie.getHealth()));
			zombie.discard();
			setup(helper, owner, new ItemStack(Items.DIRT), 1, new ItemStack(Items.STICK));
			Pig pig = helper.spawn(EntityType.PIG, new BlockPos(2, 1, 1));
			ForeignCapture.reset();
			owner.interactOn(pig, InteractionHand.MAIN_HAND, pig.position());
			ran(helper, Site.INTERACT_ON, "Artifice entity interaction");
			pig.discard();
			helper.succeed();
		} finally {
			cleanup(helper, owner);
		}
	}

	@GameTest
	public void foreignCaptureSeesVanillaItemWithArtificeOff(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			setup(helper, owner, new ItemStack(Items.SNOWBALL, 4), 1, new ItemStack(Items.ENDER_PEARL));
			ArtificeServer.toggleForTest(owner, false);
			ForeignCapture.reset();
			owner.gameMode.useItem(owner, helper.getLevel(), owner.getInventory().getSelectedItem(), InteractionHand.MAIN_HAND);
			ran(helper, Site.USE_ITEM, "vanilla throw");
			check(helper, ForeignCapture.seen(Site.USE_ITEM).is(Items.SNOWBALL), "capture did not see the vanilla snowball: " + ForeignCapture.seen(Site.USE_ITEM));
			helper.succeed();
		} finally {
			cleanup(helper, owner);
		}
	}
}
