package dev.g1ee.hearthandheritage.mixin;

import net.minecraft.network.chat.HoverEvent;
import net.minecraft.world.item.ItemStackTemplate;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Item hover events (an item's display name in chat, e.g. a death message naming a held weapon)
 * are serialized with a codec that only accepts counts 1-99. A big Artifice stack (up to 512)
 * would make that chat packet fail to encode, so the hover's count is capped at 99. Only the
 * tooltip count shown on hover is affected; no item is created or changed.
 */
@Mixin(HoverEvent.ShowItem.class)
abstract class HoverEventShowItemMixin {
	private static final int HH$CODEC_MAX_COUNT = 99;

	@Shadow
	@Final
	@Mutable
	private ItemStackTemplate item;

	@Inject(method = "<init>", at = @At("RETURN"))
	private void hh$capCount(ItemStackTemplate template, CallbackInfo ci) {
		if (this.item.count() > HH$CODEC_MAX_COUNT) {
			this.item = this.item.withCount(HH$CODEC_MAX_COUNT);
		}
	}
}
