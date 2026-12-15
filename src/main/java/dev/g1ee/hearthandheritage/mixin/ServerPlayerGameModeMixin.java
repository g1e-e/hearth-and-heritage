package dev.g1ee.hearthandheritage.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.g1ee.hearthandheritage.heritage.artifice.Artifice;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;

import java.util.function.Consumer;

/** Server mining, item use and use-on-block with the Artifice stack. See {@link Artifice}. */
@Mixin(ServerPlayerGameMode.class)
abstract class ServerPlayerGameModeMixin {
	@Shadow
	@Final
	protected ServerPlayer player;

	// --- Artifice item effects (recovery compass): left click never mines -----------------------

	@Inject(method = "handleBlockBreakAction", at = @At("HEAD"), cancellable = true)
	private void hh$effectNoMining(BlockPos pos, ServerboundPlayerActionPacket.Action action, Direction direction, int maxY, int sequence, CallbackInfo ci) {
		if (Artifice.itemEffectActive(this.player)) {
			// Keep the client's view of the block in sync and acknowledge the action.
			this.player.connection.send(new ClientboundBlockUpdatePacket(this.player.level(), pos));
			this.player.connection.ackBlockChangesUpTo(sequence);
			ci.cancel();
		}
	}

	// --- mining -------------------------------------------------------------------------------

	@WrapMethod(method = "destroyBlock")
	private boolean hh$destroyBlock(BlockPos pos, Operation<Boolean> original) {
		Artifice.Frame frame = Artifice.openFrame(this.player, InteractionHand.MAIN_HAND);
		try {
			return original.call(pos);
		} finally {
			Artifice.closeFrame(frame);
		}
	}

	@WrapOperation(method = "destroyBlock", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;getMainHandItem()Lnet/minecraft/world/item/ItemStack;"))
	private ItemStack hh$destroyTool(ServerPlayer self, Operation<ItemStack> original) {
		// Call-through: always run the original (and any other mod's hooks on this call), then substitute.
		ItemStack real = original.call(self);
		Artifice.Frame frame = Artifice.frame(self);
		return frame != null ? Artifice.current(frame) : real;
	}

	@WrapOperation(method = "handleBlockBreakAction", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/enchantment/EnchantmentHelper;onHitBlock(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/entity/EquipmentSlot;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/level/block/state/BlockState;Ljava/util/function/Consumer;)V"))
	private void hh$hitBlockEnchantments(ServerLevel level, ItemStack stack, LivingEntity user, Entity cause, EquipmentSlot slot, Vec3 at, BlockState state, Consumer<Item> onBreak, Operation<Void> original) {
		Artifice.Frame frame = slot == EquipmentSlot.MAINHAND ? Artifice.openFrame(this.player, InteractionHand.MAIN_HAND) : null;
		try {
			original.call(level, frame != null ? Artifice.current(frame) : stack, user, cause, slot, at, state, onBreak);
		} finally {
			Artifice.closeFrame(frame);
		}
	}

	// --- use item (right click in air) --------------------------------------------------------

	@WrapMethod(method = "useItem")
	private InteractionResult hh$useItem(ServerPlayer player, Level level, ItemStack stack, InteractionHand hand, Operation<InteractionResult> original) {
		Artifice.Frame frame = Artifice.shouldSubstitute(player, hand, stack) ? Artifice.openFrame(player, hand) : null;
		if (frame == null) {
			return original.call(player, level, stack, hand);
		}
		Artifice.gateConsumingUse(frame);
		try {
			return original.call(player, level, Artifice.current(frame), hand);
		} finally {
			Artifice.closeFrame(frame);
		}
	}

	@WrapOperation(method = "useItem", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;use(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/InteractionResult;"))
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

	@WrapOperation(method = {"useItem", "useItemOn"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;getItemInHand(Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/item/ItemStack;"))
	private ItemStack hh$useHand(ServerPlayer self, InteractionHand hand, Operation<ItemStack> original) {
		// Call-through: always run the original (and any other mod's hooks on this call), then substitute.
		ItemStack real = original.call(self, hand);
		Artifice.Frame frame = hand == InteractionHand.MAIN_HAND ? Artifice.frame(self) : null;
		return frame != null ? Artifice.current(frame) : real;
	}

	/*
	 * Intentional skip (chain-safe): while an Artifice frame owns the main hand, the result of the
	 * use is recorded into the frame instead of being written to the vanilla hand, which is the whole
	 * point of the frame. Outside a frame (and for the off hand) the original write always runs.
	 */
	@WrapOperation(method = "useItem", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;setItemInHand(Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/item/ItemStack;)V"))
	private void hh$useSet(ServerPlayer self, InteractionHand hand, ItemStack stack, Operation<Void> original) {
		Artifice.Frame frame = hand == InteractionHand.MAIN_HAND ? Artifice.frame(self) : null;
		if (frame != null && Artifice.capture(frame, stack)) {
			// recorded as the frame result
		} else {
			original.call(self, hand, stack);
		}
	}

	// --- use item on block --------------------------------------------------------------------

	@WrapMethod(method = "useItemOn")
	private InteractionResult hh$useItemOn(ServerPlayer player, Level level, ItemStack stack, InteractionHand hand, BlockHitResult hit, Operation<InteractionResult> original) {
		Artifice.Frame frame = Artifice.shouldSubstitute(player, hand, stack) ? Artifice.openFrame(player, hand) : null;
		if (frame == null) {
			return original.call(player, level, stack, hand, hit);
		}
		Artifice.gateConsumingUse(frame);
		try {
			return original.call(player, level, Artifice.current(frame), hand, hit);
		} finally {
			Artifice.closeFrame(frame);
		}
	}

	@WrapOperation(method = "useItemOn", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;getMainHandItem()Lnet/minecraft/world/item/ItemStack;"))
	private ItemStack hh$useOnMainHand(ServerPlayer self, Operation<ItemStack> original) {
		// Call-through: always run the original (and any other mod's hooks on this call), then substitute.
		ItemStack real = original.call(self);
		Artifice.Frame frame = Artifice.frame(self);
		return frame != null ? Artifice.current(frame) : real;
	}

	@WrapOperation(method = "useItemOn", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/state/BlockState;useItemOn(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/phys/BlockHitResult;)Lnet/minecraft/world/InteractionResult;"))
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

	@WrapOperation(method = "useItemOn", at = @At(value = "NEW", target = "(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/phys/BlockHitResult;)Lnet/minecraft/world/item/context/UseOnContext;"))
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

	@WrapOperation(method = "useItemOn", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;useOn(Lnet/minecraft/world/item/context/UseOnContext;)Lnet/minecraft/world/InteractionResult;"))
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
}
