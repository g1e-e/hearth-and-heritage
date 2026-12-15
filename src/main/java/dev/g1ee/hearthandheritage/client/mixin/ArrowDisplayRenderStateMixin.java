package dev.g1ee.hearthandheritage.client.mixin;

import dev.g1ee.hearthandheritage.client.artifice.ArtificeProjectileDisplay;
import net.minecraft.client.renderer.entity.state.ArrowRenderState;
import net.minecraft.client.renderer.entity.state.ThrownTridentRenderState;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** Room for the Artifice display item on arrow and trident render states. */
@Mixin({ArrowRenderState.class, ThrownTridentRenderState.class})
abstract class ArrowDisplayRenderStateMixin implements ArtificeProjectileDisplay.State {
	@Unique
	private final ItemStackRenderState hh$display = new ItemStackRenderState();
	@Unique
	private boolean hh$has;

	@Override
	public ItemStackRenderState hh$displayItem() {
		return this.hh$display;
	}

	@Override
	public boolean hh$hasDisplay() {
		return this.hh$has;
	}

	@Override
	public void hh$setHasDisplay(boolean has) {
		this.hh$has = has;
	}
}
