package dev.g1ee.hhtest.compass;

import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/** GameTest-only record of action-bar / overlay messages sent to a player. */
public final class OverlayCapture {
	private static final List<String> MESSAGES = new ArrayList<>();

	private OverlayCapture() {
	}

	public static void record(Component message) {
		MESSAGES.add(message.getString());
	}

	public static void reset() {
		MESSAGES.clear();
	}

	public static List<String> messages() {
		return List.copyOf(MESSAGES);
	}
}
