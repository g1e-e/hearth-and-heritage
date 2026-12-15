package dev.g1ee.hearthandheritage.client.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.g1ee.hearthandheritage.heritage.artifice.Artifice;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Client-side prediction of use / use-on / block breaking with the Artifice stack. */
@Mixin(MultiPlayerGameMode.class)
abstract class MultiPlayerGameModeMixin {
	// --- use item (air) -----------------------------------------------------------------------

	@WrapMethod(method = "useItem")
	private InteractionResult hh$useItem(Player player, InteractionHand hand, Operation<InteractionResult> original) {
		Artifice.Frame frame = Artifice.openFrame(player, hand);
		Artifice.gateConsumingUse(frame);
		try {
			return original.call(player, hand);
		} finally {
			Artifice.closeFrame(frame);
		}
	}

	@WrapOperation(method = {"lambda$useItem$0", "lambda$useItem$1"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;getItemInHand(Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/item/ItemStack;"))
	private static ItemStack hh$useHand(Player player, InteractionHand hand, Operation<ItemStack> original) {
		// Call-through: always run the original (and any other mod's hooks on this call), then substitute.
		ItemStack real = original.call(player, hand);
		Artifice.Frame frame = hand == InteractionHand.MAIN_HAND ? Artifice.frame(player) : null;
		return frame != null ? Artifice.current(frame) : real;
	}

	@WrapOperation(method = "lambda$useItem$0", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;use(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/InteractionResult;"))
	private InteractionResult hh$scopeUse(ItemStack stack, Level level, Player player, InteractionHand hand, Operation<InteractionResult> original) {
		Artifice.Frame frame = hand == InteractionHand.MAIN_HAND ? Artifice.frame(player) : null;
		if (frame == null) {
			return original.call(stack, level, player, hand);
		}
		Artifice.enterScope(frame);
		try {
			return original.call(stack, level, player, hand);
		} finally {
			Artifice.exitScope(frame);
		}
	}

	/*
	 * Intentional skip (chain-safe): while an Artifice frame owns the main hand, the result of the
	 * use is recorded into the frame instead of being written to the vanilla hand, which is the whole
	 * point of the frame. Outside a frame (and for the off hand) the original write always runs.
	 */
	@WrapOperation(method = "lambda$useItem$0", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;setItemInHand(Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/item/ItemStack;)V"))
	private void hh$useSet(Player player, InteractionHand hand, ItemStack stack, Operation<Void> original) {
		Artifice.Frame frame = hand == InteractionHand.MAIN_HAND ? Artifice.frame(player) : null;
		if (frame != null && Artifice.capture(frame, stack)) {
			// recorded as the frame result
		} else {
			original.call(player, hand, stack);
		}
	}

	// --- use item on block --------------------------------------------------------------------

	@WrapMethod(method = "performUseItemOn")
	private InteractionResult hh$performUseItemOn(LocalPlayer player, InteractionHand hand, BlockHitResult hit, Operation<InteractionResult> original) {
		Artifice.Frame frame = Artifice.openFrame(player, hand);
		Artifice.gateConsumingUse(frame);
		try {
			return original.call(player, hand, hit);
		} finally {
			Artifice.closeFrame(frame);
		}
	}

	@WrapOperation(method = "performUseItemOn", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;getItemInHand(Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/item/ItemStack;"))
	private ItemStack hh$useOnHand(LocalPlayer player, InteractionHand hand, Operation<ItemStack> original) {
		// Call-through: always run the original (and any other mod's hooks on this call), then substitute.
		ItemStack real = original.call(player, hand);
		Artifice.Frame frame = hand == InteractionHand.MAIN_HAND ? Artifice.frame(player) : null;
		return frame != null ? Artifice.current(frame) : real;
	}

	@WrapOperation(method = "performUseItemOn", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;getMainHandItem()Lnet/minecraft/world/item/ItemStack;"))
	private ItemStack hh$useOnMainHand(LocalPlayer player, Operation<ItemStack> original) {
		// Call-through: always run the original (and any other mod's hooks on this call), then substitute.
		ItemStack real = original.call(player);
		Artifice.Frame frame = Artifice.frame(player);
		return frame != null ? Artifice.current(frame) : real;
	}

	@WrapOperation(method = "performUseItemOn", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/state/BlockState;useItemOn(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/phys/BlockHitResult;)Lnet/minecraft/world/InteractionResult;"))
	private InteractionResult hh$scopeBlockUseItemOn(BlockState state, ItemStack stack, Level level, Player player, InteractionHand hand, BlockHitResult hit, Operation<InteractionResult> original) {
		Artifice.Frame frame = hand == InteractionHand.MAIN_HAND ? Artifice.frame(player) : null;
		if (frame == null) {
			return original.call(state, stack, level, player, hand, hit);
		}
		Artifice.enterScope(frame);
		try {
			return original.call(state, stack, level, player, hand, hit);
		} finally {
			Artifice.exitScope(frame);
		}
	}

	@WrapOperation(method = "performUseItemOn", at = @At(value = "NEW", target = "(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/phys/BlockHitResult;)Lnet/minecraft/world/item/context/UseOnContext;"))
	private UseOnContext hh$scopeUseOnContext(Player player, InteractionHand hand, BlockHitResult hit, Operation<UseOnContext> original) {
		Artifice.Frame frame = hand == InteractionHand.MAIN_HAND ? Artifice.frame(player) : null;
		if (frame == null) {
			return original.call(player, hand, hit);
		}
		Artifice.enterScope(frame);
		try {
			return original.call(player, hand, hit);
		} finally {
			Artifice.exitScope(frame);
		}
	}

	@WrapOperation(method = "performUseItemOn", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;useOn(Lnet/minecraft/world/item/context/UseOnContext;)Lnet/minecraft/world/InteractionResult;"))
	private InteractionResult hh$scopeUseOn(ItemStack stack, UseOnContext context, Operation<InteractionResult> original) {
		Player user = context.getPlayer();
		Artifice.Frame frame = user != null && context.getHand() == InteractionHand.MAIN_HAND ? Artifice.frame(user) : null;
		if (frame == null) {
			return original.call(stack, context);
		}
		Artifice.enterScope(frame);
		try {
			return original.call(stack, context);
		} finally {
			Artifice.exitScope(frame);
		}
	}

	// --- block breaking -----------------------------------------------------------------------

	@WrapOperation(method = "destroyBlock", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;getMainHandItem()Lnet/minecraft/world/item/ItemStack;"))
	private ItemStack hh$destroyTool(LocalPlayer player, Operation<ItemStack> original) {
		// Call-through: always run the original (and any other mod's hooks on this call), then substitute.
		ItemStack real = original.call(player);
		ItemStack view = Artifice.view(player);
		return view != null ? view : real;
	}
}
