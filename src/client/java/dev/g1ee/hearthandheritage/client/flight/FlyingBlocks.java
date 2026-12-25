package dev.g1ee.hearthandheritage.client.flight;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.buffers.Std140SizeCalculator;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.g1ee.hearthandheritage.HearthAndHeritage;
import dev.g1ee.hearthandheritage.client.timefreeze.FrozenTextures;
import dev.g1ee.hearthandheritage.timefreeze.FreezeBox;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayerGroup;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryStack;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.OptionalInt;

/** Draws a {@link FlyingBlockMesh}. */
public final class FlyingBlocks {
	private static final int UNIFORM_SIZE = new Std140SizeCalculator().putVec4().putVec4().putVec4().putVec4().putVec4().putVec4().get();

	private static final Map<ChunkSectionLayer, RenderPipeline> PIPELINES = new EnumMap<>(Map.of(
			ChunkSectionLayer.SOLID, pipeline("solid").build(),
			ChunkSectionLayer.CUTOUT, pipeline("cutout").withShaderDefine("ALPHA_CUTOUT", 0.5F).build(),
			ChunkSectionLayer.TRANSLUCENT, pipeline("translucent")
					.withColorTargetState(RenderPipelines.TRANSLUCENT_TERRAIN.getColorTargetState()).withShaderDefine("ALPHA_CUTOUT", 0.01F).build()));

	private record Part(GpuBuffer vertices, int indices, List<FlyingBlockMesh.Part> parts) {
	}

	private static final Map<ChunkSectionLayer, Part> PARTS = new EnumMap<>(ChunkSectionLayer.class);
	private static @Nullable GpuBuffer uniform;

	private FlyingBlocks() {
	}

	private static RenderPipeline.Builder pipeline(String layer) {
		return RenderPipeline.builder(RenderPipelines.BLOCK_SNIPPET)
				.withLocation(HearthAndHeritage.id("pipeline/flying_" + layer + "_blocks"))
				.withVertexShader(HearthAndHeritage.id("core/flying_blocks"))
				.withFragmentShader(HearthAndHeritage.id("core/frozen_terrain"))
				.withShaderDefine("FLYING")
				.withSampler("FrozenSampler")
				.withUniform("Flight", UniformType.UNIFORM_BUFFER)
				.withVertexFormat(FlyingBlockMesh.FORMAT, VertexFormat.Mode.QUADS);
	}

	/** Replaces what is drawn. */
	static void upload(FlyingBlockMesh mesh) {
		clear();
		mesh.layers.forEach((which, layer) -> {
			try (ByteBufferBuilder.Result bytes = layer.buffer.build()) {
				if (bytes != null) {
					PARTS.put(which, new Part(RenderSystem.getDevice().createBuffer(() -> "Flying blocks", GpuBuffer.USAGE_VERTEX, bytes.byteBuffer()), layer.vertices / 4 * 6, layer.parts));
				}
			}
		});
		mesh.close();
	}

	static void clear() {
		PARTS.values().forEach(part -> part.vertices.close());
		PARTS.clear();
	}

	/** Where everything is this frame, for the shaders. */
	static void place(@Nullable Flight flight) {
		Camera camera = Minecraft.getInstance().gameRenderer.getMainCamera();
		if (uniform == null) {
			uniform = RenderSystem.getDevice().createBuffer(() -> "Flight", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, UNIFORM_SIZE);
		}
		try (MemoryStack stack = MemoryStack.stackPush()) {
			Std140Builder data = Std140Builder.onStack(stack, UNIFORM_SIZE);
			if (flight == null) {
				for (int i = 0; i < 6; i++) {
					data.putVec4(0, 0, 0, 0);
				}
			} else {
				FreezeBox box = flight.box;
				put(data, flight.origin.subtract(camera.position()), flight.time);
				put(data, new Vec3(flight.offset.getX(), flight.offset.getY(), flight.offset.getZ()), 1);
				put(data, box.center().subtract(flight.origin), box.half());
				put(data, box.forward(), 0);
				put(data, box.right(), 0);
				var level = Minecraft.getInstance().level;
				data.putVec4(level == null ? 0 : 16 * level.getBrightness(LightLayer.BLOCK, camera.blockPosition()),
						level == null ? 0 : 16 * level.getBrightness(LightLayer.SKY, camera.blockPosition()), 0, 0);
			}
			RenderSystem.getDevice().createCommandEncoder().writeToBuffer(uniform.slice(), data.get());
		}
	}

	private static void put(Std140Builder data, Vec3 vector, double w) {
		data.putVec4((float) vector.x, (float) vector.y, (float) vector.z, (float) w);
	}

	/** The uniform block "Flight". */
	public static GpuBuffer uniform() {
		if (uniform == null) {
			place(null);
		}
		return uniform;
	}

	/** Right after the game has drawn the same layers of the terrain. */
	public static void draw(ChunkSectionLayerGroup group, GpuSampler sampler) {
		int most = PARTS.values().stream().mapToInt(Part::indices).max().orElse(0);
		if (most == 0 || uniform == null) {
			return;
		}
		Minecraft minecraft = Minecraft.getInstance();
		RenderSystem.AutoStorageIndexBuffer order = RenderSystem.getSequentialBuffer(VertexFormat.Mode.QUADS);
		GpuBuffer indices = order.getBuffer(most);
		Matrix4f view = minecraft.gameRenderer.getMainCamera().getViewRotationMatrix(new Matrix4f());
		GpuBufferSlice transforms = RenderSystem.getDynamicUniforms().writeTransform(view, new Vector4f(1, 1, 1, 1), new Vector3f(), new Matrix4f());
		RenderTarget target = group.outputTarget();
		try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(() -> "Flying blocks", target.getColorTextureView(), OptionalInt.empty(),
				target.getDepthTextureView(), OptionalDouble.empty())) {
			RenderSystem.bindDefaultUniforms(pass);
			pass.setIndexBuffer(indices, order.type());
			for (ChunkSectionLayer layer : group.layers()) {
				Part part = PARTS.get(layer);
				if (part == null) {
					continue;
				}
				pass.setPipeline(PIPELINES.get(layer));
				pass.setUniform("DynamicTransforms", transforms);
				pass.setUniform("Flight", uniform);
				pass.bindTexture("FrozenSampler", FrozenTextures.frozen(minecraft.getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS).getTextureView()), sampler);
				pass.bindTexture("Sampler2", minecraft.gameRenderer.lightmap(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
				pass.setVertexBuffer(0, part.vertices);
				if (layer != ChunkSectionLayer.TRANSLUCENT) {
					pass.drawIndexed(0, 0, part.indices, 1);
					continue;
				}
				// Unlike the others, it would look darker if the terrain still shows it, too.
				for (FlyingBlockMesh.Part some : part.parts) {
					if (!ClientFlight.isStillInTerrain(some.from(), some.to())) {
						pass.drawIndexed(0, some.start() / 4 * 6, some.count() / 4 * 6, 1);
					}
				}
			}
		}
	}
}
