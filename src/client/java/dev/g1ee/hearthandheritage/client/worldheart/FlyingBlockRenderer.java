package dev.g1ee.hearthandheritage.client.worldheart;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.BlockModelRenderState;
import net.minecraft.client.renderer.block.BlockQuadOutput;
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.block.model.BlockDisplayContext;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.level.CardinalLighting;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.jspecify.annotations.Nullable;

import java.util.List;

/** Draws all {@link FlyingBlocks} at once, with the same models, tints and shading as blocks in the world. */
final class FlyingBlockRenderer {
	private static final BlockDisplayContext DISPLAY = BlockDisplayContext.create();
	/** A landed block is a touch smaller, so it does not flicker against the real one. */
	private static final float LANDED_SCALE = 0.998F;

	/** The time of this frame, in ticks. */
	private static double now;

	private FlyingBlockRenderer() {
	}

	static double now() {
		return now;
	}

	static void extract(LevelExtractionContext context) {
		now = FlyingBlocks.ticks() + context.deltaTracker().getGameTimeDeltaPartialTick(false);
	}

	static void submit(LevelRenderContext context) {
		Minecraft client = Minecraft.getInstance();
		ClientLevel level = client.level;
		if (level == null) {
			return;
		}
		Vec3 camera = context.levelState().cameraRenderState.pos;
		Frustum frustum = context.levelState().cameraRenderState.cullFrustum;
		List<FlyingBlock> blocks = FlyingBlocks.all();
		blocks.removeIf(block -> !frustum.isVisible(AABB.unitCubeFromLowerCorner(block.position(now)).inflate(0.5)));
		if (blocks.isEmpty()) {
			return;
		}
		SubmitNodeCollector collector = context.submitNodeCollector();
		PoseStack pose = context.poseStack();
		submit(collector, pose, RenderTypes.solidMovingBlock(), ChunkSectionLayer.SOLID, blocks, level, camera);
		submit(collector, pose, RenderTypes.cutoutMovingBlock(), ChunkSectionLayer.CUTOUT, blocks, level, camera);
		submit(collector, pose, RenderTypes.translucentMovingBlock(), ChunkSectionLayer.TRANSLUCENT, blocks, level, camera);
		for (FlyingBlock block : blocks) {
			if (block.state().hasBlockEntity()) {
				// Chests, signs and the like are not drawn from a block model.
				BlockModelRenderState model = new BlockModelRenderState();
				client.blockModelResolver.update(model, block.state(), DISPLAY);
				pose.pushPose();
				place(pose, block, camera);
				int light = LightCoordsUtil.pack(block.light(LightLayer.BLOCK), block.light(LightLayer.SKY));
				model.submit(pose, collector, light, OverlayTexture.NO_OVERLAY, 0);
				pose.popPose();
			}
		}
	}

	private static void place(PoseStack pose, FlyingBlock block, Vec3 camera) {
		Vec3 at = block.position(now);
		pose.translate(at.x - camera.x, at.y - camera.y, at.z - camera.z);
		pose.translate(0.5F, 0.5F, 0.5F);
		if (block.landedAt() >= 0) {
			pose.scale(LANDED_SCALE, LANDED_SCALE, LANDED_SCALE);
		} else {
			pose.scale(block.scale(), block.scale(), block.scale());
			pose.mulPose(new Quaternionf().rotationAxis(block.angle(now), block.axis()));
		}
		pose.translate(-0.5F, -0.5F, -0.5F);
	}

	private static void submit(SubmitNodeCollector collector, PoseStack pose, RenderType type, ChunkSectionLayer layer,
			List<FlyingBlock> blocks, ClientLevel level, Vec3 camera) {
		Minecraft client = Minecraft.getInstance();
		BlockStateModelSet models = client.getModelManager().getBlockStateModelSet();
		boolean cutoutLeaves = client.options.cutoutLeaves().get();
		collector.submitCustomGeometry(pose, type, (base, buffer) -> {
			ModelBlockRenderer renderer = new ModelBlockRenderer(false, false, client.getBlockColors());
			PoseStack stack = new PoseStack();
			stack.last().set(base);
			Surroundings around = new Surroundings(level);
			for (FlyingBlock block : blocks) {
				BlockState state = block.state();
				if (state.hasBlockEntity()) {
					continue;
				}
				around.block = block;
				BlockPos pos = BlockPos.containing(block.position(now));
				stack.pushPose();
				place(stack, block, camera);
				boolean opaque = ModelBlockRenderer.forceOpaque(cutoutLeaves, state);
				renderer.tesselateBlock(output(stack.last(), buffer, layer, opaque), 0.0F, 0.0F, 0.0F, around, pos, state, models.get(state), state.getSeed(BlockPos.ZERO));
				stack.popPose();
			}
		});
	}

	private static BlockQuadOutput output(PoseStack.Pose pose, VertexConsumer buffer, ChunkSectionLayer layer, boolean opaque) {
		return (x, y, z, quad, instance) -> {
			if ((opaque ? ChunkSectionLayer.SOLID : quad.materialInfo().layer()) == layer) {
				buffer.putBakedQuad(pose, quad, instance);
			}
		};
	}

	/** Nothing next to it, the light it is in, and the grass color of where it is. */
	private static final class Surroundings implements BlockAndTintGetter {
		private final ClientLevel level;
		private FlyingBlock block;

		Surroundings(ClientLevel level) {
			this.level = level;
		}

		@Override
		public CardinalLighting cardinalLighting() {
			return level.cardinalLighting();
		}

		@Override
		public int getBlockTint(BlockPos pos, ColorResolver color) {
			return level.getBlockTint(pos, color);
		}

		@Override
		public LevelLightEngine getLightEngine() {
			return LevelLightEngine.EMPTY;
		}

		@Override
		public int getBrightness(LightLayer layer, BlockPos pos) {
			return block.light(layer);
		}

		@Override
		public @Nullable BlockEntity getBlockEntity(BlockPos pos) {
			return null;
		}

		@Override
		public BlockState getBlockState(BlockPos pos) {
			return Blocks.AIR.defaultBlockState();
		}

		@Override
		public FluidState getFluidState(BlockPos pos) {
			return getBlockState(pos).getFluidState();
		}

		@Override
		public int getHeight() {
			return level.getHeight();
		}

		@Override
		public int getMinY() {
			return level.getMinY();
		}
	}
}
