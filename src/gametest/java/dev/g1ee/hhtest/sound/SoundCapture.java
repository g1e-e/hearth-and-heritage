package dev.g1ee.hhtest.sound;

import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** GameTest-only record of {@code Level.playSound} calls. */
public final class SoundCapture {
	public record Played(@Nullable Entity except, Vec3 pos, SoundEvent sound, SoundSource source, float volume, float pitch) {
	}

	private static final List<Played> PLAYED = new ArrayList<>();

	private SoundCapture() {
	}

	public static void record(@Nullable Entity except, double x, double y, double z, SoundEvent sound, SoundSource source, float volume, float pitch) {
		PLAYED.add(new Played(except, new Vec3(x, y, z), sound, source, volume, pitch));
	}

	public static void reset() {
		PLAYED.clear();
	}

	public static List<Played> of(SoundEvent sound) {
		return PLAYED.stream().filter(p -> p.sound() == sound).toList();
	}
}
