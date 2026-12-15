package dev.g1ee.hearthandheritage.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.g1ee.hearthandheritage.heritage.artifice.Artifice;
import dev.g1ee.hearthandheritage.heritage.artifice.ArtificeServer;
import dev.g1ee.hearthandheritage.heritage.artifice.ArtificeThrown;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.item.ArrowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.jspecify.annotations.Nullable;

import java.util.UUID;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Any AbstractArrow (arrow, vanilla trident, another mod's thrown weapon) launched by an Artifice
 * action:
 * <ul>
 * <li>The Artifice item itself thrown (trident): it was paid for by the vanilla hotbar item, so it
 * shows that item (synced display stack) and picking it up, or its Loyalty return, gives that
 * vanilla item back. Hits, Loyalty, Channeling, Impaling still come from the Artifice item (its
 * pickup/weapon stack). The Artifice item never leaves its slot.</li>
 * <li>A bow/crossbow firing a vanilla item that is not an arrow: shown as that item; pickup gives it
 * back (vanilla: the pickup stack is the item fired).</li>
 * </ul>
 * Arrows saved by older versions with an Artifice slot/owner still return to the vault
 * ({@link ArtificeServer#returnThrown}).
 */
@Mixin(AbstractArrow.class)
abstract class AbstractArrowMixin implements ArtificeThrown {
	@Unique
	private static final EntityDataAccessor<ItemStack> HH$DISPLAY = SynchedEntityData.defineId(AbstractArrow.class, EntityDataSerializers.ITEM_STACK);

	@Unique
	private int hh$slot = -1;
	@Unique
	private @Nullable UUID hh$owner;
	/** The vanilla item that paid for this thrown Artifice weapon; what pickup gives. */
	@Unique
	private @Nullable ItemStack hh$paid;

	@Shadow
	protected abstract ItemStack getPickupItemStackOrigin();

	@Override
	public int hh$vaultSlot() {
		return this.hh$slot;
	}

	@Override
	public @Nullable UUID hh$vaultOwner() {
		return this.hh$owner;
	}

	@Override
	public boolean hh$returnsToOwner() {
		AbstractArrow self = (AbstractArrow) (Object) this;
		return self.level() instanceof ServerLevel level && EnchantmentHelper.getTridentReturnToOwnerAcceleration(level, getPickupItemStackOrigin(), self) > 0;
	}

	@Override
	public ItemStack hh$displayItem() {
		return ((AbstractArrow) (Object) this).getEntityData().get(HH$DISPLAY);
	}

	@Unique
	private void hh$setDisplay(ItemStack display) {
		((AbstractArrow) (Object) this).getEntityData().set(HH$DISPLAY, display.isEmpty() ? ItemStack.EMPTY : display.copyWithCount(1));
	}

	@Inject(method = "defineSynchedData", at = @At("TAIL"))
	private void hh$defineDisplay(SynchedEntityData.Builder entityData, CallbackInfo ci) {
		entityData.define(HH$DISPLAY, ItemStack.EMPTY);
	}

	@Inject(method = "<init>(Lnet/minecraft/world/entity/EntityType;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemStack;)V", at = @At("TAIL"))
	private void hh$artificeLaunch(EntityType<?> type, LivingEntity owner, Level level, ItemStack pickup, @Nullable ItemStack weapon, CallbackInfo ci) {
		if (level.isClientSide() || !(owner instanceof Player player) || !Artifice.inArtificeAction(player)) {
			return;
		}
		ItemStack shown = Artifice.thrownWeaponShown(player, pickup);
		if (shown != null) {
			// the Artifice item itself: paid (survival) or merely shown (creative, nothing paid)
			if (!player.hasInfiniteMaterials()) {
				this.hh$paid = shown.copyWithCount(1);
			}
			this.hh$setDisplay(shown);
		} else if (!pickup.isEmpty() && !(pickup.getItem() instanceof ArrowItem)) {
			this.hh$setDisplay(pickup);
		}
	}

	@Inject(method = "getPickupItem", at = @At("HEAD"), cancellable = true)
	private void hh$pickupPaid(CallbackInfoReturnable<ItemStack> cir) {
		if (this.hh$paid != null) {
			cir.setReturnValue(this.hh$paid.copy());
		}
	}

	/*
	 * Intentional skip: a thrown Artifice item (legacy save data) goes back into its vault slot
	 * instead of the inventory. Only that case skips Inventory.add; every other pickup calls through.
	 */
	@WrapOperation(method = "tryPickup", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Inventory;add(Lnet/minecraft/world/item/ItemStack;)Z"))
	private boolean hh$pickupToVault(Inventory inventory, ItemStack stack, Operation<Boolean> original, Player player) {
		if (this.hh$slot >= 0 && this.hh$paid == null && player instanceof ServerPlayer serverPlayer
				&& ArtificeServer.returnThrown(serverPlayer, this.hh$owner, this.hh$slot, stack, hh$returnsToOwner())) {
			return true;
		}
		return original.call(inventory, stack);
	}

	@Inject(method = "addAdditionalSaveData", at = @At("TAIL"))
	private void hh$save(ValueOutput output, CallbackInfo ci) {
		if (this.hh$slot >= 0 && this.hh$owner != null) {
			output.putInt("hearth_and_heritage:artifice_slot", this.hh$slot);
			output.store("hearth_and_heritage:artifice_owner", UUIDUtil.CODEC, this.hh$owner);
		}
		if (this.hh$paid != null) {
			output.store("hearth_and_heritage:paid_item", ItemStack.CODEC, this.hh$paid);
		}
		ItemStack display = this.hh$displayItem();
		if (!display.isEmpty()) {
			output.store("hearth_and_heritage:display_item", ItemStack.CODEC, display);
		}
	}

	@Inject(method = "readAdditionalSaveData", at = @At("TAIL"))
	private void hh$load(ValueInput input, CallbackInfo ci) {
		this.hh$owner = input.read("hearth_and_heritage:artifice_owner", UUIDUtil.CODEC).orElse(null);
		this.hh$slot = this.hh$owner == null ? -1 : input.getIntOr("hearth_and_heritage:artifice_slot", -1);
		this.hh$paid = input.read("hearth_and_heritage:paid_item", ItemStack.CODEC).orElse(null);
		this.hh$setDisplay(input.read("hearth_and_heritage:display_item", ItemStack.CODEC).orElse(ItemStack.EMPTY));
	}
}
