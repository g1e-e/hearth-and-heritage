package dev.g1ee.hearthandheritage.heritage.artifice;

import dev.g1ee.hhtest.fakedisarm.FakeDisarmMod;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.arrow.ThrownTrident;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/** Tridents and spears used from Artifice. */
public final class TridentGameTests {
	private static void check(GameTestHelper helper, boolean condition, String message) {
		if (!condition) {
			throw helper.assertionException(Component.literal(message));
		}
	}

	@SuppressWarnings("removal")
	static ServerPlayer owner(GameTestHelper helper) {
		ServerPlayer player = helper.makeMockServerPlayerInLevel();
		Vec3 pos = helper.absoluteVec(new Vec3(1.5, 1.0, 1.5));
		player.teleportTo(pos.x, pos.y, pos.z);
		player.setGameMode(GameType.SURVIVAL);
		ArtificeTestHooks.grantForTest(player);
		return player;
	}

	static void cleanup(GameTestHelper helper, ServerPlayer player) {
		MinecraftServer server = helper.getLevel().getServer();
		FakeDisarmMod.disarm(player);
		ArtificeTestHooks.revokeTestOwner(player);
		server.getPlayerList().remove(player);
		AABB box = new AABB(player.blockPosition()).inflate(64);
		helper.getLevel().getEntitiesOfClass(ThrownTrident.class, box).forEach(e -> e.discard());
		helper.getLevel().getEntitiesOfClass(ItemEntity.class, box).forEach(e -> e.discard());
	}

	static List<ThrownTrident> tridents(GameTestHelper helper, ServerPlayer player) {
		return helper.getLevel().getEntitiesOfClass(ThrownTrident.class, new AABB(player.blockPosition()).inflate(64));
	}

	/** Hotbar holds {@code hotbar} (selected); Artifice slot {@code slot} holds {@code stack}; Artifice on with that slot. */
	static ArtificeVault setup(GameTestHelper helper, ServerPlayer player, ItemStack hotbar, int slot, ItemStack stack) {
		player.getInventory().setSelectedSlot(0);
		player.getInventory().setItem(0, hotbar);
		ArtificeVault vault = ArtificeServer.vault(player);
		check(helper, vault != null, "no vault");
		for (int i = 0; i < ArtificeVault.SIZE; i++) {
			vault.set(i, ItemStack.EMPTY);
		}
		vault.set(slot, stack);
		ArtificeServer.toggleForTest(player, true);
		ArtificeServer.selectForTest(player, slot);
		return vault;
	}

	static void charge(GameTestHelper helper, ServerPlayer player, int ticks) {
		player.gameMode.useItem(player, helper.getLevel(), player.getInventory().getSelectedItem(), InteractionHand.MAIN_HAND);
		check(helper, player.isUsingItem(), "did not start using the Artifice item (use item " + player.getUseItem() + ")");
		for (int i = 0; i < ticks; i++) {
			player.doTick();
		}
		check(helper, player.isUsingItem(), "stopped using mid-charge");
	}

	@GameTest
	public void tridentThrowFromArtifice(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			ArtificeVault vault = setup(helper, owner, new ItemStack(Items.STICK), 2, new ItemStack(Items.TRIDENT));
			charge(helper, owner, 15);
			owner.releaseUsingItem();
			List<ThrownTrident> thrown = tridents(helper, owner);
			check(helper, thrown.size() == 1, "expected one thrown trident, got " + thrown.size());
			check(helper, vault.get(2).is(Items.TRIDENT) && vault.get(2).getCount() == 1 && vault.get(2).getDamageValue() == 0, "the Artifice trident was used up or worn by the throw: " + vault.get(2));
			check(helper, owner.getInventory().getSelectedItem().isEmpty() && owner.getInventory().countItem(Items.TRIDENT) == 0, "the vanilla stick did not pay for the throw");
			helper.succeed();
		} finally {
			cleanup(helper, owner);
		}
	}
}
