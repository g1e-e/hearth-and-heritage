package dev.g1ee.hearthandheritage.client.timefreeze;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.buffers.Std140SizeCalculator;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.g1ee.hearthandheritage.HearthAndHeritage;
import dev.g1ee.hearthandheritage.timefreeze.FreezeBox;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryStack;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * Stops the animated textures of blocks (water, lava, fire, portals, modded ones) inside the boxes. All
 * blocks share one texture, whose animated parts change for the whole world at once. So a copy is made
 * when time stops, and the terrain shader takes its colors from the copy wherever it draws inside a box.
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

	private static final RenderPipeline COPY = RenderPipeline.builder()
			.withLocation(HearthAndHeritage.id("pipeline/copy_block_textures"))
			.withVertexShader("core/screenquad")
			.withFragmentShader("core/blit_screen")
			.withSampler("InSampler")
			.withDepthStencilState(Optional.empty())
			.withVertexFormat(DefaultVertexFormat.EMPTY, VertexFormat.Mode.TRIANGLES)
			.build();

	private static @Nullable GpuTexture source;
	private static @Nullable GpuTexture copy;
	private static @Nullable GpuTextureView copyView;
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

	/** Before a render pass starts. Copies the texture if time has just stopped, and drops the copy when it goes on. */
	public static void prepare(GpuTextureView atlas) {
		List<ClientFreeze.Shown> shown = ClientFreeze.shown();
		if (shown.isEmpty()) {
			close();
			return;
		}
		CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
		GpuTexture texture = atlas.texture();
		if (source != texture) {
			close();
			source = texture;
			copy = RenderSystem.getDevice().createTexture(() -> "Frozen block textures", GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING,
					texture.getFormat(), texture.getWidth(0), texture.getHeight(0), 1, texture.getMipLevels());
			copyView = RenderSystem.getDevice().createTextureView(copy);
			for (int level = 0; level < texture.getMipLevels(); level++) {
				copy(encoder, texture, copy, level);
			}
		}
		if (uniform == null) {
			uniform = RenderSystem.getDevice().createBuffer(() -> "Frozen boxes", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, UNIFORM_SIZE);
		}
		Vec3 camera = Minecraft.getInstance().gameRenderer.getMainCamera().position();
		try (MemoryStack stack = MemoryStack.stackPush()) {
			Std140Builder data = Std140Builder.onStack(stack, UNIFORM_SIZE);
			int count = Math.min(MAX_BOXES, shown.size());
			data.putIVec4(count, 0, 0, 0);
			for (int i = 0; i < MAX_BOXES; i++) {
				FreezeBox box = shown.get(Math.min(i, count - 1)).box();
				put(data, box.center().subtract(camera), box.half());
				put(data, box.forward(), 0);
				put(data, box.right(), 0);
			}
			encoder.writeToBuffer(uniform.slice(), data.get());
		}
	}

	/** Drawn over, because the game's own way to copy textures only handles the full-size level. */
	private static void copy(CommandEncoder encoder, GpuTexture from, GpuTexture to, int level) {
		try (GpuTextureView source = RenderSystem.getDevice().createTextureView(from, level, 1);
				GpuTextureView target = RenderSystem.getDevice().createTextureView(to, level, 1);
				RenderPass pass = encoder.createRenderPass(() -> "Copy block textures", target, OptionalInt.empty())) {
			pass.setPipeline(COPY);
			pass.bindTexture("InSampler", source, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
			pass.draw(0, 3);
		}
	}

	private static void put(Std140Builder data, Vec3 vector, double w) {
		data.putVec4((float) vector.x, (float) vector.y, (float) vector.z, (float) w);
	}

	/** The pipeline to draw a layer of terrain with. */
	public static void setPipeline(RenderPass pass, RenderPipeline pipeline, GpuSampler sampler) {
		RenderPipeline frozen = PIPELINES.get(pipeline);
		if (copyView == null || uniform == null || frozen == null) {
			pass.setPipeline(pipeline);
			return;
		}
		pass.setPipeline(frozen);
		pass.bindTexture("FrozenSampler", copyView, sampler);
		pass.setUniform("FrozenBoxes", uniform);
	}

	private static void close() {
		if (copy != null && copyView != null) {
			copyView.close();
			copy.close();
		}
		source = null;
		copy = null;
		copyView = null;
	}
}
