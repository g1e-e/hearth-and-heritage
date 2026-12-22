package dev.g1ee.hearthandheritage.client.gui;

import org.jspecify.annotations.Nullable;

/** Implemented on InventoryScreen by mixin. */
public interface HeritagePanelHost {
	@Nullable HeritagePanel hearthAndHeritage$getPanel();

	/** Re-run the inventory and panel layout, e.g. after the awakening hotbar appears or disappears. */
	void hearthAndHeritage$relayout();

	/** How far right the vanilla status-effect list must move so the panel does not cover it. */
	default int hearthAndHeritage$effectsShift() {
		HeritagePanel panel = hearthAndHeritage$getPanel();
		return panel != null && panel.isVisible() && !panel.isOverlay() ? HeritagePanel.WIDTH + HeritagePanel.GAP : 0;
	}
}
