package dev.g1ee.hearthandheritage.client.ember;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.data.AtlasIds;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;

/**
 * One puff of the fire an Ember breathes. It starts small, so that it does not cover the view of who breathes it,
 * and grows and cools from white to dark red on its way, or to dark blue for a Soul Ember.
 */
final class FirePuff extends SingleQuadParticle {
	/** What is left of its speed after each tick. */
	static final float FRICTION = 0.96F;
	private static final int SPRITES = 6;
	private static final Identifier[] FIRE = new Identifier[SPRITES];
	private static final Identifier[] SOUL_FIRE = new Identifier[SPRITES];

	static {
		for (int i = 0; i < SPRITES; i++) {
			FIRE[i] = HearthAndHeritage.id("fire_breath_" + i);
			SOUL_FIRE[i] = HearthAndHeritage.id("soul_fire_breath_" + i);
		}
	}

	private final TextureAtlas atlas;
	private final Identifier[] textures;
	private final float startSize;
	private final float endSize;

	/** @param endSize how wide it is at the end, in blocks */
	FirePuff(ClientLevel level, Vec3 at, Vec3 speed, int lifetime, float endSize, boolean soul, RandomSource random) {
		this(level, at, speed, lifetime, endSize, soul ? SOUL_FIRE : FIRE, random, Minecraft.getInstance().getAtlasManager().getAtlasOrThrow(AtlasIds.PARTICLES));
	}

	private FirePuff(ClientLevel level, Vec3 at, Vec3 speed, int lifetime, float endSize, Identifier[] textures, RandomSource random, TextureAtlas atlas) {
		super(level, at.x, at.y, at.z, atlas.getSprite(textures[0]));
		this.atlas = atlas;
		this.textures = textures;
		this.startSize = 0.02F;
		this.endSize = endSize / 2.0F;
		this.xd = speed.x;
		this.yd = speed.y;
		this.zd = speed.z;
		this.friction = FRICTION;
		this.gravity = -0.12F; // hot air rises
		this.hasPhysics = false; // it is aimed to end where something is in the way
		this.lifetime = lifetime;
		this.roll = this.oRoll = random.nextInt(4) * (float) (Math.PI / 2.0);
	}

	@Override
	public void tick() {
		super.tick();
		setSprite(atlas.getSprite(textures[Math.min(SPRITES - 1, age * SPRITES / (lifetime + 1))]));
	}

	@Override
	public float getQuadSize(float partialTick) {
		float grown = Math.min(1.0F, (age + partialTick) / lifetime);
		return startSize + (endSize - startSize) * grown;
	}

	@Override
	protected Layer getLayer() {
		return Layer.OPAQUE;
	}

	@Override
	public int getLightCoords(float partialTick) {
		return LightCoordsUtil.FULL_BRIGHT;
	}
}
