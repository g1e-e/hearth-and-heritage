package dev.g1ee.hearthandheritage.client.timefreeze;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.buffers.Std140SizeCalculator;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.textures.GpuTextureView;
import dev.g1ee.hearthandheritage.HearthAndHeritage;
import dev.g1ee.hearthandheritage.timefreeze.FreezeBox;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryStack;

import java.nio.ByteBuffer;
import java.util.List;
import java.util.Map;

/**
 * Stops the animated textures of blocks (water, lava, fire, portals, modded ones) inside the boxes. All
 * blocks share one texture, whose animated parts change for the whole world at once. So the terrain shader
 * takes its colors from a copy that stands still (see {@link FrozenTextures}) wherever it draws inside a box.
 */
public final class FrozenTerrain {
	/** As in the shader. */
	private static final int MAX_BOXES = 8;
	private static final int UNIFORM_SIZE = boxes(new Std140SizeCalculator()).get();

	private static final Map<RenderPipeline, RenderPipeline> PIPELINES = Map.of(
			RenderPipelines.SOLID_TERRAIN, frozen("solid").build(),
			RenderPipelines.CUTOUT_TERRAIN, frozen("cutout").withShaderDefine("ALPHA_CUTOUT", 0.5F).build(),
			RenderPipelines.TRANSLUCENT_TERRAIN, frozen("translucent")
					.withColorTargetState(RenderPipelines.TRANSLUCENT_TERRAIN.getColorTargetState()).withShaderDefine("ALPHA_CUTOUT", 0.01F).build());

	private static @Nullable GpuTextureView atlasCopy;
	private static @Nullable GpuBuffer uniform;

	private FrozenTerrain() {
	}

	private static Std140SizeCalculator boxes(Std140SizeCalculator size) {
		size.putIVec4();
		for (int i = 0; i < 3 * MAX_BOXES; i++) {
			size.putVec4();
		}
		return size;
	}

	private static RenderPipeline.Builder frozen(String layer) {
		return RenderPipeline.builder(RenderPipelines.TERRAIN_SNIPPET)
				.withLocation(HearthAndHeritage.id("pipeline/frozen_" + layer + "_terrain"))
				.withVertexShader(HearthAndHeritage.id("core/frozen_terrain"))
				.withFragmentShader(HearthAndHeritage.id("core/frozen_terrain"))
				.withSampler("FrozenSampler")
				.withUniform("FrozenBoxes", UniformType.UNIFORM_BUFFER);
	}

	/** Before a render pass starts, because the texture cannot be copied during one. Without a texture when Iris draws shadows. */
	public static void prepare(@Nullable GpuTextureView atlas) {
		if (atlas == null) {
			return;
		}
		List<ClientFreeze.Shown> shown = ClientFreeze.shown();
		if (shown.isEmpty()) {
			if (atlasCopy != null) {
				atlasCopy = null;
				write(shown);
			}
			return;
		}
		atlasCopy = FrozenTextures.copyOf(atlas);
		write(shown);
	}

	/** The boxes for the shaders. */
	static GpuBuffer boxes() {
		if (uniform == null) {
			uniform = RenderSystem.getDevice().createBuffer(() -> "Frozen boxes", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, UNIFORM_SIZE);
			write(List.of());
		}
		return uniform;
	}

	private static void write(List<ClientFreeze.Shown> shown) {
		// The way the camera sees them, so that it also works for structures that have a transform of their own.
		Camera camera = Minecraft.getInstance().gameRenderer.getMainCamera();
		Matrix4f view = camera.getViewRotationMatrix(new Matrix4f());
		try (MemoryStack stack = MemoryStack.stackPush()) {
			Std140Builder data = Std140Builder.onStack(stack, UNIFORM_SIZE);
			int count = Math.min(MAX_BOXES, shown.size());
			data.putIVec4(count, 0, 0, 0);
			for (int i = 0; i < count; i++) {
				FreezeBox box = shown.get(i).box();
				put(data, view, box.center().subtract(camera.position()), box.half());
				put(data, view, box.forward(), 0);
				put(data, view, box.right(), 0);
			}
			ByteBuffer bytes = data.get();
			RenderSystem.getDevice().createCommandEncoder().writeToBuffer(boxes().slice(0, bytes.remaining()), bytes);
		}
	}

	private static void put(Std140Builder data, Matrix4f view, Vec3 vector, double w) {
		Vector3f seen = view.transformDirection(vector.toVector3f());
		data.putVec4(seen.x, seen.y, seen.z, (float) w);
	}

	/** The pipeline to draw a layer of terrain with. */
	public static void setPipeline(RenderPass pass, RenderPipeline pipeline, GpuSampler sampler) {
		RenderPipeline frozen = PIPELINES.get(pipeline);
		if (atlasCopy == null || frozen == null) {
			pass.setPipeline(pipeline);
			return;
		}
		pass.setPipeline(frozen);
		pass.bindTexture("FrozenSampler", atlasCopy, sampler);
		pass.setUniform("FrozenBoxes", boxes());
	}
}
