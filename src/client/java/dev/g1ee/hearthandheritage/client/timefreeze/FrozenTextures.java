package dev.g1ee.hearthandheritage.client.timefreeze;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import dev.g1ee.hearthandheritage.HearthAndHeritage;
import dev.g1ee.hearthandheritage.timefreeze.TimeFreeze;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Animated textures that stand still. The game draws the next picture of an animation over the last one in a
 * texture that everything shares, so whatever is frozen is drawn with a copy of that texture instead, made
 * when time stopped. Blocks of the world are up to {@link FrozenTerrain}; this is for all else, such as the
 * flames on a burning mob, falling blocks and items.
 */
public final class FrozenTextures {
	private static final RenderPipeline COPY = RenderPipeline.builder()
			.withLocation(HearthAndHeritage.id("pipeline/copy_animated_textures"))
			.withVertexShader("core/screenquad")
			.withFragmentShader("core/blit_screen")
			.withSampler("InSampler")
			.withDepthStencilState(Optional.empty())
			.withVertexFormat(DefaultVertexFormat.EMPTY, VertexFormat.Mode.TRIANGLES)
			.build();
	/** How far flames reach beyond the size of what burns, in relation to that size. */
	private static final double FLAMES = 1.4;

	private record Copy(GpuTexture texture, GpuTextureView view) {
	}

	private static final Map<GpuTexture, Copy> COPIES = new HashMap<>();
	/** The textures with animations in them. */
	private static final Set<GpuTexture> ANIMATED = new HashSet<>();
	/** Around every frozen entity that sticks out of the boxes. Measured from the camera, like everything drawn. */
	private static List<AABB> entities = List.of();
	/** Around all of those. */
	private static @Nullable AABB aroundEntities;
	private static Vec3 camera = Vec3.ZERO;
	private static boolean drawingLevel;
	private static boolean drawingFrozen;

	private FrozenTextures() {
	}

	/** Once it is known which boxes are drawn this frame. */
	static void beforeFrame(ClientLevel level) {
		COPIES.keySet().removeIf(texture -> {
			boolean gone = texture.isClosed() || ClientFreeze.shown().isEmpty();
			if (gone) {
				COPIES.get(texture).view.close();
				COPIES.get(texture).texture.close();
			}
			return gone;
		});
		ANIMATED.clear();
		entities = List.of();
		aroundEntities = null;
		if (ClientFreeze.shown().isEmpty()) {
			return;
		}
		Minecraft.getInstance().getAtlasManager().forEach((id, atlas) -> {
			ANIMATED.add(atlas.getTexture());
			copyOf(atlas.getTextureView());
		});
		camera = Minecraft.getInstance().gameRenderer.getMainCamera().position();
		entities = new ArrayList<>();
		for (Entity entity : level.entitiesForRendering()) {
			if (TimeFreeze.isFrozen(entity)) {
				double wider = entity.getBbWidth() * (FLAMES - 1);
				AABB flames = entity.getBoundingBox().inflate(wider, wider + 0.5, wider);
				if (ClientFreeze.shown().stream().noneMatch(shown -> shown.box().contains(flames))) {
					AABB seen = flames.move(camera.scale(-1));
					entities.add(seen);
					aroundEntities = aroundEntities == null ? seen : aroundEntities.minmax(seen);
				}
			}
		}
	}

	/** While the level is drawn, places are measured from the camera. */
	public static void drawingLevel(boolean drawing) {
		drawingLevel = drawing;
	}

	/** The copy of a texture from when time stopped. */
	static GpuTextureView copyOf(GpuTextureView view) {
		return COPIES.computeIfAbsent(view.texture(), FrozenTextures::copy).view;
	}

	/** The same, but only if there is one already, for when it cannot be made any more. */
	static @Nullable GpuTextureView existingCopy(GpuTextureView view) {
		Copy copy = COPIES.get(view.texture());
		return copy == null ? null : copy.view;
	}

	private static Copy copy(GpuTexture texture) {
		GpuTexture copy = RenderSystem.getDevice().createTexture(() -> "Frozen " + texture.getLabel(), GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING,
				texture.getFormat(), texture.getWidth(0), texture.getHeight(0), 1, texture.getMipLevels());
		CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
		for (int level = 0; level < texture.getMipLevels(); level++) {
			// Drawn over, because the game's own way to copy textures only handles the full-size level.
			try (GpuTextureView source = RenderSystem.getDevice().createTextureView(texture, level, 1);
					GpuTextureView target = RenderSystem.getDevice().createTextureView(copy, level, 1);
					RenderPass pass = encoder.createRenderPass(() -> "Copy animated textures", target, OptionalInt.empty())) {
				pass.setPipeline(COPY);
				pass.bindTexture("InSampler", source, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
				pass.draw(0, 3);
			}
		}
		return new Copy(copy, RenderSystem.getDevice().createTextureView(copy));
	}

	/** The texture to draw with right now. */
	public static GpuTextureView replace(GpuTextureView view) {
		return drawingFrozen ? frozen(view) : view;
	}

	/** A copy from when time stopped, for a texture with animations in it. */
	static GpuTextureView frozen(GpuTextureView view) {
		return ANIMATED.contains(view.texture()) ? copyOf(view) : view;
	}

	/** Draws a mesh in up to two parts: what is frozen, and what is not. */
	public static void draw(MeshData mesh, Consumer<MeshData> draw) {
		if (ClientFreeze.shown().isEmpty() || drawingFrozen) {
			draw.accept(mesh);
			return;
		}
		if (!drawingLevel) {
			// The player's own hand, and the fire in front of their eyes.
			drawFrozen(mesh, ClientFreeze.isSelfFrozen(), draw);
			return;
		}
		MeshData.DrawState state = mesh.drawState();
		if (state.mode() != VertexFormat.Mode.QUADS || !state.format().contains(VertexFormatElement.POSITION)) {
			draw.accept(mesh);
			return;
		}
		int quads = state.vertexCount() / 4;
		boolean[] frozen = new boolean[quads];
		int count = 0;
		ByteBuffer vertices = mesh.vertexBuffer();
		int size = state.format().getVertexSize();
		int position = state.format().getOffset(VertexFormatElement.POSITION);
		for (int quad = 0; quad < quads; quad++) {
			int first = quad * 4 * size + position;
			int opposite = first + 2 * size;
			frozen[quad] = isFrozen((vertices.getFloat(first) + vertices.getFloat(opposite)) / 2.0, (vertices.getFloat(first + 4) + vertices.getFloat(opposite + 4)) / 2.0,
					(vertices.getFloat(first + 8) + vertices.getFloat(opposite + 8)) / 2.0);
			count += frozen[quad] ? 1 : 0;
		}
		if (count == 0 || count == quads) {
			drawFrozen(mesh, count > 0, draw);
			return;
		}
		try (mesh; ByteBufferBuilder going = ByteBufferBuilder.exactlySized((quads - count) * 4 * size); ByteBufferBuilder still = ByteBufferBuilder.exactlySized(count * 4 * size)) {
			drawFrozen(part(mesh, frozen, false, quads - count, going), false, draw);
			drawFrozen(part(mesh, frozen, true, count, still), true, draw);
		}
	}

	private static void drawFrozen(MeshData mesh, boolean frozen, Consumer<MeshData> draw) {
		drawingFrozen = frozen;
		try {
			draw.accept(mesh);
		} finally {
			drawingFrozen = false;
		}
	}

	/** Only the frozen quads of a mesh, or only the others, in the order they were to be drawn. */
	private static MeshData part(MeshData mesh, boolean[] frozen, boolean which, int count, ByteBufferBuilder builder) {
		MeshData.DrawState state = mesh.drawState();
		int bytes = 4 * state.format().getVertexSize();
		long from = MemoryUtil.memAddress(mesh.vertexBuffer());
		long to = builder.reserve(count * bytes);
		ByteBuffer order = mesh.indexBuffer();
		for (int i = 0; i < frozen.length; i++) {
			int quad = i;
			if (order != null) {
				quad = (state.indexType() == VertexFormat.IndexType.SHORT ? Short.toUnsignedInt(order.getShort(i * 6 * 2)) : order.getInt(i * 6 * 4)) / 4;
			}
			if (frozen[quad] == which) {
				MemoryUtil.memCopy(from + (long) quad * bytes, to, bytes);
				to += bytes;
			}
		}
		return new MeshData(builder.build(), new MeshData.DrawState(state.format(), count * 4, count * 6, state.mode(), VertexFormat.IndexType.least(count * 4)));
	}

	private static boolean isFrozen(double x, double y, double z) {
		for (ClientFreeze.Shown shown : ClientFreeze.shown()) {
			if (shown.box().contains(camera.x + x, camera.y + y, camera.z + z)) {
				return true;
			}
		}
		if (aroundEntities == null || !aroundEntities.contains(x, y, z)) {
			return false;
		}
		for (AABB entity : entities) {
			if (entity.contains(x, y, z)) {
				return true;
			}
		}
		return false;
	}
}
