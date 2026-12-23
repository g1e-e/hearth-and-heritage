package dev.g1ee.hearthandheritage.client.mixin;

import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The artifact slots follow the heritage panel around, so their position is not fixed. */
@Mixin(Slot.class)
public interface SlotAccessor {
	@Mutable
	@Accessor("x")
	void hearthAndHeritage$setX(int x);

	@Mutable
	@Accessor("y")
	void hearthAndHeritage$setY(int y);
}
