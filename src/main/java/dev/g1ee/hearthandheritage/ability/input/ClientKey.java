package dev.g1ee.hearthandheritage.ability.input;

/**
 * Key states only the client knows, sent with every input as a bit set. Everything the server can
 * see for itself (crouching, sprinting, on the ground, falling) is never taken from the client.
 * Add a constant here when a new condition needs another key.
 */
public enum ClientKey {
	JUMP;

	public int bit() {
		return 1 << ordinal();
	}

	public boolean in(int keys) {
		return (keys & bit()) != 0;
	}
}
