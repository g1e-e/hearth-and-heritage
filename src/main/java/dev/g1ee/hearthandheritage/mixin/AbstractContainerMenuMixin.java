package dev.g1ee.hearthandheritage.mixin;

import dev.g1ee.hearthandheritage.kindling.ArtifactSlot;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(AbstractContainerMenu.class)
abstract class AbstractContainerMenuMixin implements ArtifactSlot.MenuSlotAdder {
	@Shadow
	protected abstract Slot addSlot(Slot slot);

	@Override
	public Slot hearthAndHeritage$addSlot(Slot slot) {
		return this.addSlot(slot);
	}
}
