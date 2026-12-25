package dev.g1ee.hearthandheritage.client.flight;

import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntList;
import it.unimi.dsi.fastutil.longs.Long2LongMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.BlockModelLighter;
import net.minecraft.client.renderer.block.BlockQuadOutput;
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.renderer.block.FluidRenderer;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.ARGB;
import net.minecraft.world.level.CardinalLighting;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;

import java.util.EnumMap;
import java.util.Map;

/**
 * All blocks of a flight, the way they look in their new places. The shader moves each on its own, so this is
 * made once, on another thread, and not every frame.
 */
final class FlyingBlockMesh implements AutoCloseable {
	/**
	 * For each corner of a block, its middle, and 256 times (512 and how many times the offset it moved) plus
	 * the light where it came from.
	 */
	private static final VertexFormatElement BLOCK = VertexFormatElement.register(freeId(), 0, VertexFormatElement.Type.FLOAT, false, 4);
	/** The color among the blocks it flies with. The other one is for between its new neighbours. */
	private static final VertexFormatElement FLYING_COLOR = VertexFormatElement.register(freeId(), 0, VertexFormatElement.Type.UBYTE, true, 4);
	static final VertexFormat FORMAT = VertexFormat.builder()
			.add("Position", VertexFormatElement.POSITION)
			.add("Color", VertexFormatElement.COLOR)
			.add("UV0", VertexFormatElement.UV0)
			.add("UV2", VertexFormatElement.UV2)
			.add("Block", BLOCK)
			.add("FlyingColor", FLYING_COLOR)
			.build();
	/** With more blocks than this, those with others all around them are left out. */
	private static final int ALL = 8000;

	final Map<ChunkSectionLayer, Layer> layers = new EnumMap<>(ChunkSectionLayer.class);

	private FlyingBlockMesh() {
	}

	private static int freeId() {
		for (int id = VertexFormatElement.MAX_COUNT - 1; id >= 0; id--) {
			if (VertexFormatElement.byId(id) == null) {
				return id;
			}
		}
		throw new IllegalStateException("No vertex format element left");
	}

	static final class Layer implements VertexConsumer {
		final ByteBufferBuilder buffer = new ByteBufferBuilder(1 << 16);
		int vertices;
		private float baseX;
		private float baseY;
		private float baseZ;
		private float middleX;
		private float middleY;
		private float middleZ;
		private float way;
		private long vertex;

		@Override
		public VertexConsumer addVertex(float x, float y, float z) {
			vertex = buffer.reserve(FORMAT.getVertexSize());
			vertices++;
			MemoryUtil.memPutFloat(vertex, baseX + x);
			MemoryUtil.memPutFloat(vertex + 4, baseY + y);
			MemoryUtil.memPutFloat(vertex + 8, baseZ + z);
			long block = vertex + FORMAT.getOffset(BLOCK);
			MemoryUtil.memPutFloat(block, middleX);
			MemoryUtil.memPutFloat(block + 4, middleY);
			MemoryUtil.memPutFloat(block + 8, middleZ);
			MemoryUtil.memPutFloat(block + 12, way);
			return this;
		}

		private static void put(long at, int argb) {
			MemoryUtil.memPutByte(at, (byte) (argb >> 16));
			MemoryUtil.memPutByte(at + 1, (byte) (argb >> 8));
			MemoryUtil.memPutByte(at + 2, (byte) argb);
			MemoryUtil.memPutByte(at + 3, (byte) (argb >> 24));
		}

		@Override
		public VertexConsumer setColor(int r, int g, int b, int a) {
			return setColor(ARGB.color(a, r, g, b));
		}

		@Override
		public VertexConsumer setColor(int argb) {
			put(vertex + FORMAT.getOffset(VertexFormatElement.COLOR), argb);
			put(vertex + FORMAT.getOffset(FLYING_COLOR), argb);
			return this;
		}

		@Override
		public VertexConsumer setUv(float u, float v) {
			long uv = vertex + FORMAT.getOffset(VertexFormatElement.UV0);
			MemoryUtil.memPutFloat(uv, u);
			MemoryUtil.memPutFloat(uv + 4, v);
			return this;
		}

		@Override
		public VertexConsumer setUv2(int u, int v) {
			long uv = vertex + FORMAT.getOffset(VertexFormatElement.UV2);
			MemoryUtil.memPutShort(uv, (short) u);
			MemoryUtil.memPutShort(uv + 2, (short) v);
			return this;
		}

		@Override
		public VertexConsumer setUv1(int u, int v) {
			return this;
		}

		@Override
		public VertexConsumer setNormal(float x, float y, float z) {
			return this;
		}

		@Override
		public VertexConsumer setLineWidth(float width) {
			return this;
		}
	}

	/**
	 * @param moves where each block came from, by its new place
	 * @param light the light each block was in
	 */
	static FlyingBlockMesh build(ClientLevel level, Flight flight, Long2LongMap moves, LightBefore light) {
		Minecraft minecraft = Minecraft.getInstance();
		FlyingBlockMesh mesh = new FlyingBlockMesh();
		BlockStateModelSet models = minecraft.getModelManager().getBlockStateModelSet();
		boolean cutoutLeaves = minecraft.options.cutoutLeaves().get();
		// Every side of a block can be seen on the way, also those that will be up against another one.
		ModelBlockRenderer blocks = new ModelBlockRenderer(minecraft.options.ambientOcclusion().get(), false, minecraft.getBlockColors());
		FluidRenderer fluids = new FluidRenderer(minecraft.getModelManager().getFluidStateModelSet());
		Together together = new Together(level, moves);
		boolean all = moves.size() <= ALL;
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		BlockPos.MutableBlockPos next = new BlockPos.MutableBlockPos();
		// One corner after the other, for all blocks.
		IntList flyingColors = new IntArrayList();
		int[] corner = {0};
		double far = Math.max(1.0E-3, flight.offset.distSqr(BlockPos.ZERO));
		BlockModelLighter.enableCaching();
		try {
			for (long to : moves.keySet()) {
				pos.set(to);
				BlockState state = level.getBlockState(pos);
				if (state.getRenderShape() == RenderShape.MODEL && (all || !isBuried(level, moves, pos, next))) {
					blocks.tesselateBlock((x, y, z, quad, instance) -> {
						for (int i = 0; i < 4; i++) {
							flyingColors.add(instance.getColor(i));
						}
					}, 0, 0, 0, together, pos, state, models.get(state), state.getSeed(pos));
				}
			}
			BlockModelLighter.clearCache();
			BlockModelLighter.enableCaching();
			for (Long2LongMap.Entry move : moves.long2LongEntrySet()) {
				pos.set(move.getLongKey());
				BlockState state = level.getBlockState(pos);
				if (state.isAir() || !all && isBuried(level, moves, pos, next)) {
					continue;
				}
				BlockPos from = BlockPos.of(move.getLongValue());
				BlockPos step = pos.subtract(from);
				double times = (step.getX() * (double) flight.offset.getX() + step.getY() * (double) flight.offset.getY() + step.getZ() * (double) flight.offset.getZ()) / far;
				Block block = new Block((float) (pos.getX() - flight.origin.x), (float) (pos.getY() - flight.origin.y), (float) (pos.getZ() - flight.origin.z),
						(float) ((Math.round(times) + 512) * 256 + light.around(from)));
				FluidState fluid = state.getFluidState();
				if (!fluid.isEmpty()) {
					// Measured from the section by the renderer.
					fluids.tesselate(together, pos, layer -> mesh.layer(layer, block, block.x - (pos.getX() & 15), block.y - (pos.getY() & 15), block.z - (pos.getZ() & 15)), state, fluid);
				}
				if (state.getRenderShape() == RenderShape.MODEL) {
					boolean opaque = ModelBlockRenderer.forceOpaque(cutoutLeaves, state);
					BlockQuadOutput output = (x, y, z, quad, instance) -> {
						Layer layer = mesh.layer(opaque ? ChunkSectionLayer.SOLID : quad.materialInfo().layer(), block, block.x, block.y, block.z);
						layer.putBlockBakedQuad(x, y, z, quad, instance);
						for (int i = 0; i < 4; i++) {
							Layer.put(layer.vertex - (long) (3 - i) * FORMAT.getVertexSize() + FORMAT.getOffset(FLYING_COLOR), flyingColors.getInt(corner[0]++));
						}
					};
					blocks.tesselateBlock(output, 0, 0, 0, level, pos, state, models.get(state), state.getSeed(pos));
				}
			}
		} catch (Throwable t) {
			mesh.close();
			throw t;
		} finally {
			BlockModelLighter.clearCache();
		}
		return mesh;
	}

	private record Block(float x, float y, float z, float way) {
	}

	private Layer layer(ChunkSectionLayer which, Block block, float x, float y, float z) {
		Layer layer = layers.computeIfAbsent(which, key -> new Layer());
		layer.baseX = x;
		layer.baseY = y;
		layer.baseZ = z;
		layer.middleX = block.x + 0.5F;
		layer.middleY = block.y + 0.5F;
		layer.middleZ = block.z + 0.5F;
		layer.way = block.way;
		return layer;
	}

	private static boolean isBuried(ClientLevel level, Long2LongMap moves, BlockPos pos, BlockPos.MutableBlockPos next) {
		for (Direction direction : Direction.values()) {
			next.setWithOffset(pos, direction);
			if (!moves.containsKey(next.asLong()) || !level.getBlockState(next).isSolidRender()) {
				return false;
			}
		}
		return true;
	}

	@Override
	public void close() {
		layers.values().forEach(layer -> layer.buffer.close());
		layers.clear();
	}

	/** Water shows no walls between its blocks, but it does where it is cut off from water that stays. */
	private record Together(ClientLevel level, Long2LongMap moves) implements BlockAndTintGetter {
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
			return level.getLightEngine();
		}

		@Override
		public @Nullable BlockEntity getBlockEntity(BlockPos pos) {
			return null;
		}

		@Override
		public BlockState getBlockState(BlockPos pos) {
			return moves.containsKey(pos.asLong()) ? level.getBlockState(pos) : Blocks.AIR.defaultBlockState();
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
