package dev.g1ee.hearthandheritage.client.mixin.timefreeze;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(Particle.class)
public interface ParticleAccessor {
	@Accessor("level")
	ClientLevel hearthAndHeritage$level();

	@Accessor("x")
	double hearthAndHeritage$x();

	@Accessor("y")
	double hearthAndHeritage$y();

	@Accessor("z")
	double hearthAndHeritage$z();

	@Accessor("x")
	void hearthAndHeritage$setX(double x);

	@Accessor("xo")
	double hearthAndHeritage$oldX();

	@Accessor("xo")
	void hearthAndHeritage$setOldX(double x);

	@Accessor("y")
	void hearthAndHeritage$setY(double y);

	@Accessor("yo")
	double hearthAndHeritage$oldY();

	@Accessor("yo")
	void hearthAndHeritage$setOldY(double y);

	@Accessor("z")
	void hearthAndHeritage$setZ(double z);

	@Accessor("zo")
	double hearthAndHeritage$oldZ();

	@Accessor("zo")
	void hearthAndHeritage$setOldZ(double z);
}
