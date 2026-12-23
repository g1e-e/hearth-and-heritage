package dev.g1ee.hearthandheritage.kindling;

import dev.g1ee.hearthandheritage.ability.AbilityServer;
import dev.g1ee.hearthandheritage.ability.AwakeningAbility;
import dev.g1ee.hearthandheritage.ability.AwakeningSkill;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Optional;

/** Activates the player's artifacts. Its hotbar slots are whatever they have equipped and attuned. */
public final class KindlingAwakening extends AwakeningAbility {
	KindlingAwakening() {
		super(0, 0);
	}

	@Override
	public List<Optional<AwakeningSkill>> slots(Player player) {
		return Kindling.skills(player);
	}

	@Override
	public boolean firstSlotSeparate(Player player) {
		return Kindling.isHearth(player);
	}

	private static boolean hasArtifact(ServerPlayer player) {
		return Kindling.hotbar(player).stream().anyMatch(Optional::isPresent);
	}

	@Override
	public @Nullable Component whyNot(ServerPlayer player) {
		return hasArtifact(player) ? null : Component.translatable("ability.hearth_and_heritage.kindling.no_artifact");
	}

	@Override
	public void tick(ServerPlayer player, int awakenedTicks) {
		if (!hasArtifact(player)) {
			AbilityServer.endAwakening(player); // the only artifact was taken out
		}
	}

	@Override
	public void onFired(ServerPlayer player, AwakeningSkill skill) {
		KindlingServer.onArtifactUsed(player, skill.id());
	}
}
