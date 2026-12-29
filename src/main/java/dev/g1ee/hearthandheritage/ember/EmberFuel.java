package dev.g1ee.hearthandheritage.ember;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

/**
 * What an Ember has to burn, saved with the player.
 *
 * @param ticks how long it still burns
 * @param full  how much there was after the last thing they ate
 */
record EmberFuel(int ticks, int full) {
	static final EmberFuel NONE = new EmberFuel(0, 0);
	static final Codec<EmberFuel> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			Codec.INT.fieldOf("ticks").forGetter(EmberFuel::ticks),
			Codec.INT.fieldOf("full").forGetter(EmberFuel::full)
	).apply(instance, EmberFuel::new));

	EmberFuel plus(int added) {
		int sum = (int) Math.min(Integer.MAX_VALUE, (long) ticks + added);
		return new EmberFuel(sum, sum);
	}

	/** The same fuel lasting that many times as long. */
	EmberFuel times(int factor) {
		return new EmberFuel((int) Math.min(Integer.MAX_VALUE, (long) ticks * factor), (int) Math.min(Integer.MAX_VALUE, (long) full * factor));
	}

	EmberFuel burn(int burned) {
		return burned >= ticks ? NONE : new EmberFuel(ticks - burned, full);
	}
}
