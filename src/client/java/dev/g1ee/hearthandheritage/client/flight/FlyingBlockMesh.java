package dev.g1ee.hearthandheritage.client.flight;

import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntList;
import it.unimi.dsi.fastutil.longs.AbstractLong2LongMap;
import it.unimi.dsi.fastutil.longs.Long2LongMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.BlockModelLighter;
import net.minecraft.client.renderer.block.BlockQuadOutput;
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.renderer.block.FluidRenderer;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.util.ARGB;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.CardinalLighting;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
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
	/**
	 * How far off the middle of its place it was, compared to now, like flowers are. And whether it is a side that
	 * cannot be seen while the block has its neighbour, like between two panes of glass, or only belongs to one half
	 * of the way: grass is turned one way in its old place and another way in the new one.
	 */
	private static final VertexFormatElement BEFORE = VertexFormatElement.register(freeId(), 0, VertexFormatElement.Type.BYTE, true, 4);
	private static final int BETWEEN = 1;
	private static final int FIRST_HALF = 2;
	private static final int SECOND_HALF = 4;
	static final VertexFormat FORMAT = VertexFormat.builder()
			.add("Position", VertexFormatElement.POSITION)
			.add("Color", VertexFormatElement.COLOR)
			.add("UV0", VertexFormatElement.UV0)
			.add("UV2", VertexFormatElement.UV2)
			.add("Block", BLOCK)
			.add("FlyingColor", FLYING_COLOR)
			.add("Before", BEFORE)
			.build();
	/** With more blocks than this, those with others all around them are left out. */
	private static final int ALL = 8000;

	final Map<ChunkSectionLayer, Layer> layers = new EnumMap<>(ChunkSectionLayer.class);

	private long fromSection;
	private long toSection;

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

	/** The vertices of blocks that went from one section of the terrain to another. */
	record Part(long from, long to, int start, int count) {
	}

	static final class Layer implements VertexConsumer {
		final List<Part> parts = new ArrayList<>();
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
		private long from;
		private long to;
		private int partStart;

		private void beginPart(long from, long to) {
			if (this.from != from || this.to != to) {
				endPart();
				this.from = from;
				this.to = to;
			}
		}

		private void endPart() {
			if (vertices > partStart) {
				parts.add(new Part(from, to, partStart, vertices - partStart));
				partStart = vertices;
			}
		}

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
			MemoryUtil.memPutInt(vertex + FORMAT.getOffset(BEFORE), 0);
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
			// Glass is drawn section by section, see FlyingBlocks.
			List<Long2LongMap.Entry> order = new ArrayList<>();
			moves.long2LongEntrySet().forEach(move -> order.add(new AbstractLong2LongMap.BasicEntry(move.getLongKey(), move.getLongValue())));
			order.sort(Comparator.<Long2LongMap.Entry>comparingLong(move -> SectionPos.blockToSection(move.getLongValue())).thenComparingLong(move -> SectionPos.blockToSection(move.getLongKey())));
			for (Long2LongMap.Entry move : order) {
				pos.set(move.getLongKey());
				BlockState state = level.getBlockState(pos);
				if (state.getRenderShape() == RenderShape.MODEL && (all || !isBuried(level, moves, pos, next))) {
					BlockStateModel model = models.get(state);
					BlockQuadOutput output = (x, y, z, quad, instance) -> {
						for (int i = 0; i < 4; i++) {
							flyingColors.add(instance.getColor(i));
						}
					};
					long before = state.getSeed(BlockPos.of(move.getLongValue()));
					if (!looksTheSame(model, before, state.getSeed(pos))) {
						blocks.tesselateBlock(output, 0, 0, 0, together, pos, state, model, before);
					}
					blocks.tesselateBlock(output, 0, 0, 0, together, pos, state, model, state.getSeed(pos));
				}
			}
			BlockModelLighter.clearCache();
			BlockModelLighter.enableCaching();
			int[] half = {0};
			for (Long2LongMap.Entry move : order) {
				pos.set(move.getLongKey());
				BlockState state = level.getBlockState(pos);
				if (state.isAir() || !all && isBuried(level, moves, pos, next)) {
					continue;
				}
				BlockPos from = BlockPos.of(move.getLongValue());
				mesh.fromSection = SectionPos.asLong(from);
				mesh.toSection = SectionPos.asLong(pos);
				BlockPos step = pos.subtract(from);
				double times = (step.getX() * (double) flight.offset.getX() + step.getY() * (double) flight.offset.getY() + step.getZ() * (double) flight.offset.getZ()) / far;
				Placed block = new Placed((float) (pos.getX() - flight.origin.x), (float) (pos.getY() - flight.origin.y), (float) (pos.getZ() - flight.origin.z),
						(float) ((Math.round(times) + 512) * 256 + light.around(from)));
				FluidState fluid = state.getFluidState();
				if (!fluid.isEmpty()) {
					// Measured from the section by the renderer.
					fluids.tesselate(together, pos, layer -> mesh.layer(layer, block, block.x - (pos.getX() & 15), block.y - (pos.getY() & 15), block.z - (pos.getZ() & 15)), state, fluid);
				}
				if (state.getRenderShape() == RenderShape.MODEL) {
					boolean opaque = ModelBlockRenderer.forceOpaque(cutoutLeaves, state);
					Vec3 before = state.getOffset(from).subtract(state.getOffset(pos));
					int hiddenSides = state.canOcclude() ? 0 : hiddenSides(level, moves, state, pos, from, next);
					BlockQuadOutput output = (x, y, z, quad, instance) -> {
						boolean hidden = (hiddenSides & 1 << quad.direction().ordinal()) != 0 && isOutside(quad);
						Layer layer = mesh.layer(opaque ? ChunkSectionLayer.SOLID : quad.materialInfo().layer(), block, block.x, block.y, block.z);
						layer.putBlockBakedQuad(x, y, z, quad, instance);
						for (int i = 0; i < 4; i++) {
							long vertex = layer.vertex - (long) (3 - i) * FORMAT.getVertexSize();
							Layer.put(vertex + FORMAT.getOffset(FLYING_COLOR), flyingColors.getInt(corner[0]++));
							long at = vertex + FORMAT.getOffset(BEFORE);
							MemoryUtil.memPutByte(at, (byte) Math.round(127 * before.x));
							MemoryUtil.memPutByte(at + 1, (byte) Math.round(127 * before.y));
							MemoryUtil.memPutByte(at + 2, (byte) Math.round(127 * before.z));
							MemoryUtil.memPutByte(at + 3, (byte) (half[0] | (hidden ? BETWEEN : 0)));
						}
					};
					BlockStateModel model = models.get(state);
					long seed = state.getSeed(from);
					if (!looksTheSame(model, seed, state.getSeed(pos))) {
						half[0] = FIRST_HALF;
						blocks.tesselateBlock(output, 0, 0, 0, level, pos, state, model, seed);
						half[0] = SECOND_HALF;
					}
					blocks.tesselateBlock(output, 0, 0, 0, level, pos, state, model, state.getSeed(pos));
					half[0] = 0;
				}
			}
		} catch (Throwable t) {
			mesh.close();
			throw t;
		} finally {
			BlockModelLighter.clearCache();
		}
		mesh.layers.values().forEach(Layer::endPart);
		return mesh;
	}

	private static boolean looksTheSame(BlockStateModel model, long seed, long other) {
		if (seed == other) {
			return true;
		}
		List<BlockStateModelPart> parts = new ArrayList<>();
		List<BlockStateModelPart> others = new ArrayList<>();
		model.collectParts(RandomSource.createThreadLocalInstance(seed), parts);
		model.collectParts(RandomSource.createThreadLocalInstance(other), others);
		return parts.equals(others);
	}

	private record Placed(float x, float y, float z, float way) {
	}

	private Layer layer(ChunkSectionLayer which, Placed block, float x, float y, float z) {
		Layer layer = layers.computeIfAbsent(which, key -> new Layer());
		layer.beginPart(fromSection, toSection);
		layer.baseX = x;
		layer.baseY = y;
		layer.baseZ = z;
		layer.middleX = block.x + 0.5F;
		layer.middleY = block.y + 0.5F;
		layer.middleZ = block.z + 0.5F;
		layer.way = block.way;
		return layer;
	}

	/** The sides, one bit each, on which its neighbour in its old place covered it. */
	private static int hiddenSides(ClientLevel level, Long2LongMap moves, BlockState state, BlockPos pos, BlockPos from, BlockPos.MutableBlockPos next) {
		int hidden = 0;
		for (Direction direction : Direction.values()) {
			long neighbour = from.relative(direction).asLong();
			next.setWithOffset(pos, direction);
			// Either it has come along, or it is still there.
			if (!moves.containsKey(next.asLong()) || moves.get(next.asLong()) != neighbour) {
				if (moves.containsKey(neighbour)) {
					continue;
				}
				next.set(neighbour);
			}
			if (!Block.shouldRenderFace(state, level.getBlockState(next), direction)) {
				hidden |= 1 << direction.ordinal();
			}
		}
		return hidden;
	}

	/** Whether it lies on the side of the block that it faces. */
	private static boolean isOutside(BakedQuad quad) {
		Direction direction = quad.direction();
		float side = direction.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1 : 0;
		for (int i = 0; i < BakedQuad.VERTEX_COUNT; i++) {
			if (Math.abs(quad.position(i).get(direction.getAxis().ordinal()) - side) > 1.0E-4F) {
				return false;
			}
		}
		return true;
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
