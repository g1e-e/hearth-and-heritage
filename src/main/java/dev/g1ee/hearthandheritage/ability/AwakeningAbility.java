package dev.g1ee.hearthandheritage.ability;

import net.minecraft.server.level.ServerPlayer;

import java.util.List;

/**
 * Pressing the ability button enters the awakening; pressing it again ends it. While awakened, a
 * vertical hotbar with one slot per {@link AwakeningSkill} appears, scrolling picks the slot, and
 * clicks (with movement conditions) fire the selected skill. Dying, logging out, changing heritage
 * or running past {@link #maxDurationTicks()} also ends it. The cooldown starts when it ends.
 */
public non-sealed class AwakeningAbility extends Ability {
	public static final int MAX_SKILLS = 9;

	private final List<AwakeningSkill> skills;
	private final int maxDurationTicks;

	/** @param maxDurationTicks how long it can last, or 0 for no limit */
	public AwakeningAbility(int cooldownTicks, int maxDurationTicks, List<AwakeningSkill> skills) {
		super(cooldownTicks);
		if (skills.isEmpty() || skills.size() > MAX_SKILLS || maxDurationTicks < 0) {
			throw new IllegalArgumentException("An awakening needs 1 to " + MAX_SKILLS + " skills");
		}
		this.skills = List.copyOf(skills);
		this.maxDurationTicks = maxDurationTicks;
	}

	public List<AwakeningSkill> skills() {
		return skills;
	}

	public int maxDurationTicks() {
		return maxDurationTicks;
	}

	public void onEnter(ServerPlayer player) {
	}

	public void onExit(ServerPlayer player) {
	}

	/** Called every server tick while awakened, with the ticks since it started. */
	public void tick(ServerPlayer player, int awakenedTicks) {
	}
}
