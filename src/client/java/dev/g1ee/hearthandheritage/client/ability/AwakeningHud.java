package dev.g1ee.hearthandheritage.client.ability;

import dev.g1ee.hearthandheritage.ability.AwakeningAbility;
import dev.g1ee.hearthandheritage.ability.AwakeningSkill;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Draws the awakening hotbar while awakened: each skill's icon, a vanilla-style cooldown shade over
 * skills that are cooling down, and a charge bar along the left of a slot while a charge is held.
 */
final class AwakeningHud {
	private static final int COOLDOWN_SHADE = 0x7FFFFFFF;
	private static final int CHARGE_BACK = 0xFF000000;
	private static final int CHARGE_FILL = 0xFFFFC040;
	private static final Map<AwakeningSkill, ItemStack> ICONS = new IdentityHashMap<>();

	private AwakeningHud() {
	}

	static void extract(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		Minecraft minecraft = Minecraft.getInstance();
		LocalPlayer player = minecraft.player;
		AwakeningAbility awakening = ClientAbilities.awakening();
		if (player == null || awakening == null || minecraft.options.hideGui || player.isSpectator()) {
			return;
		}
		int slots = awakening.skills().size();
		int x0 = AwakeningHotbar.barX(graphics.guiWidth());
		int y0 = AwakeningHotbar.barY(minecraft, player, graphics.guiHeight(), slots);
		AwakeningHotbar.drawBar(graphics, x0, y0, slots, ClientAbilities.selectedSlot());

		int x = AwakeningHotbar.itemX(graphics.guiWidth());
		for (int i = 0; i < slots; i++) {
			AwakeningSkill skill = awakening.skills().get(i);
			int y = AwakeningHotbar.itemY(y0, i);
			ItemStack icon = ICONS.computeIfAbsent(skill, s -> s.icon().get());
			graphics.item(player, icon, x, y, 100 + i);

			int left = ClientAbilities.skillCooldown(i);
			if (left > 0 && skill.cooldownTicks() > 0) {
				int height = Math.clamp((int) Math.ceil(16.0 * left / skill.cooldownTicks()), 1, 16);
				graphics.fill(x, y + 16 - height, x + 16, y + 16, COOLDOWN_SHADE);
			}
			float charge = ClientAbilities.chargeProgress(i);
			if (charge >= 0.0F) {
				int height = Math.round(16.0F * charge);
				graphics.fill(x - 2, y, x - 1, y + 16, CHARGE_BACK);
				graphics.fill(x - 2, y + 16 - height, x - 1, y + 16, CHARGE_FILL);
			}
		}
	}
}
