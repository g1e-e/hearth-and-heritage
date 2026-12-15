package dev.g1ee.hearthandheritage.client.gui;

import org.jspecify.annotations.Nullable;

/** Implemented on InventoryScreen by mixin. */
public interface HeritagePanelHost {
	@Nullable HeritagePanel hearthAndHeritage$getPanel();

	@Nullable ArtificePanel hearthAndHeritage$getArtificePanel();

	/** Re-run inventory/panel layout, e.g. after the client learns Artifice was toggled on or off. */
	default void hearthAndHeritage$relayout() {
	}

	/** How far right the vanilla status-effect list must move so it is not covered by the panels. */
	default int hearthAndHeritage$effectsShift() {
		int shift = 0;
		HeritagePanel panel = hearthAndHeritage$getPanel();
		if (panel != null && panel.isVisible() && !panel.isOverlay()) {
			shift += HeritagePanel.WIDTH + HeritagePanel.GAP;
		}
		ArtificePanel artifice = hearthAndHeritage$getArtificePanel();
		if (artifice != null && artifice.isVisible() && !artifice.isOverlay()) {
			shift += ArtificePanel.WIDTH + HeritagePanel.GAP;
		}
		return shift;
	}
}
