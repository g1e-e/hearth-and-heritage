package dev.g1ee.hearthandheritage.client.gui;

import org.jspecify.annotations.Nullable;

/** Implemented on InventoryScreen by mixin. */
public interface HeritagePanelHost {
	@Nullable HeritagePanel hearthAndHeritage$getPanel();

	/** Re-run the inventory and panel layout, e.g. after the awakening hotbar appears or disappears. */
	void hearthAndHeritage$relayout();

	/** How far right the vanilla status-effect list must move so the panel and its tab do not cover it. */
	default int hearthAndHeritage$effectsShift() {
		HeritagePanel panel = hearthAndHeritage$getPanel();
		if (panel == null) {
			return 0;
		}
		int shift = HeritagePanel.TAB_WIDTH + HeritagePanel.GAP;
		return panel.isVisible() && !panel.isOverlay() ? shift + HeritagePanel.WIDTH + HeritagePanel.GAP : shift;
	}
}
