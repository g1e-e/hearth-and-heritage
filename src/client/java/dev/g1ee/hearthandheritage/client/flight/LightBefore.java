package dev.g1ee.hearthandheritage.client.flight;

import dev.g1ee.hearthandheritage.timefreeze.FreezeBox;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.phys.AABB;

/** How light it was around two places before a swap. */
final class LightBefore {
	private final ClientLevel level;
	private final Long2ObjectMap<DataLayer> block = new Long2ObjectOpenHashMap<>();
	private final Long2ObjectMap<DataLayer> sky = new Long2ObjectOpenHashMap<>();

	LightBefore(ClientLevel level, FreezeBox... boxes) {
		this.level = level;
		for (FreezeBox box : boxes) {
			AABB area = box.bounds().inflate(16);
			SectionPos.betweenClosedStream(SectionPos.blockToSectionCoord(Mth.floor(area.minX)), SectionPos.blockToSectionCoord(Mth.floor(area.minY)), SectionPos.blockToSectionCoord(Mth.floor(area.minZ)),
					SectionPos.blockToSectionCoord(Mth.floor(area.maxX)), SectionPos.blockToSectionCoord(Mth.floor(area.maxY)), SectionPos.blockToSectionCoord(Mth.floor(area.maxZ))).forEach(section -> {
				block.put(section.asLong(), copy(LightLayer.BLOCK, section));
				sky.put(section.asLong(), copy(LightLayer.SKY, section));
			});
		}
	}

	private DataLayer copy(LightLayer layer, SectionPos section) {
		DataLayer data = level.getLightEngine().getLayerListener(layer).getDataLayerData(section);
		// Where nothing is stored, it is the same everywhere.
		return data == null ? new DataLayer(level.getBrightness(layer, section.center())) : data.copy();
	}

	private int get(LightLayer layer, Long2ObjectMap<DataLayer> copies, BlockPos pos) {
		DataLayer data = copies.get(SectionPos.asLong(pos));
		return data == null ? level.getBrightness(layer, pos) : data.get(pos.getX() & 15, pos.getY() & 15, pos.getZ() & 15);
	}

	/** How light it was, or 0 if it is too far away to be known. */
	int at(LightLayer layer, BlockPos pos) {
		DataLayer data = (layer == LightLayer.BLOCK ? block : sky).get(SectionPos.asLong(pos));
		return data == null ? 0 : data.get(pos.getX() & 15, pos.getY() & 15, pos.getZ() & 15);
	}

	/** Block light times 16 plus sky light, the brightest around a block because it can be dark inside. */
	int around(BlockPos pos) {
		int brightestBlock = get(LightLayer.BLOCK, block, pos);
		int brightestSky = get(LightLayer.SKY, sky, pos);
		BlockPos.MutableBlockPos next = new BlockPos.MutableBlockPos();
		for (Direction direction : Direction.values()) {
			next.setWithOffset(pos, direction);
			brightestBlock = Math.max(brightestBlock, get(LightLayer.BLOCK, block, next));
			brightestSky = Math.max(brightestSky, get(LightLayer.SKY, sky, next));
		}
		return brightestBlock * 16 + brightestSky;
	}
}
