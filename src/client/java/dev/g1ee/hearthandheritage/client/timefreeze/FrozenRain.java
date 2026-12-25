package dev.g1ee.hearthandheritage.client.timefreeze;

import dev.g1ee.hearthandheritage.timefreeze.FreezeBox;
import net.minecraft.client.renderer.WeatherEffectRenderer.ColumnInstance;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Rain and snow are drawn as tall strips that scroll downwards. A strip through a box is cut, and the part inside stops scrolling. */
public final class FrozenRain {
	/** How far a strip had scrolled when time stopped, no matter where it starts and ends. */
	private record Scroll(float u, float v) {
	}

	private final Map<Long, Scroll> stopped = new HashMap<>();

	public void cut(List<ColumnInstance> columns) {
		List<ClientFreeze.Shown> boxes = ClientFreeze.shown();
		if (boxes.isEmpty()) {
			stopped.clear();
			return;
		}
		Map<Long, Scroll> before = Map.copyOf(stopped);
		stopped.clear();
		List<ColumnInstance> pieces = new ArrayList<>(columns.size());
		for (ColumnInstance column : columns) {
			int bottom = column.bottomY();
			for (ClientFreeze.Shown shown : boxes) {
				int[] inside = inside(shown.box(), column.x() + 0.5, column.z() + 0.5);
				int from = Math.max(bottom, inside[0]);
				int to = Math.min(column.topY(), inside[1]);
				if (from >= to) {
					continue;
				}
				long key = ChunkPos.pack(column.x(), column.z());
				Scroll scroll = before.getOrDefault(key, new Scroll(column.uOffset(), column.vOffset() + (column.bottomY() + column.topY()) * 0.25F));
				stopped.put(key, scroll);
				if (bottom < from) {
					pieces.add(piece(column, bottom, from, column.uOffset(), column.vOffset() + (column.bottomY() + column.topY()) * 0.25F));
				}
				pieces.add(piece(column, from, to, scroll.u, scroll.v));
				bottom = to;
			}
			if (bottom < column.topY()) {
				pieces.add(bottom == column.bottomY() ? column : piece(column, bottom, column.topY(), column.uOffset(),
						column.vOffset() + (column.bottomY() + column.topY()) * 0.25F));
			}
		}
		columns.clear();
		columns.addAll(pieces);
	}

	/** The strip's texture runs from its own bottom and top, so a piece needs another offset to look the same. */
	private static ColumnInstance piece(ColumnInstance column, int bottom, int top, float u, float v) {
		return new ColumnInstance(column.x(), column.z(), bottom, top, u, v - (bottom + top) * 0.25F, column.lightCoords());
	}

	/** From which to which height a vertical line is inside a box. */
	private static int[] inside(FreezeBox box, double x, double z) {
		double from = Double.NEGATIVE_INFINITY;
		double to = Double.POSITIVE_INFINITY;
		Vec3 start = new Vec3(x, 0, z).subtract(box.center());
		for (Vec3 axis : new Vec3[]{box.forward(), box.right(), box.up()}) {
			double at = start.dot(axis);
			if (Math.abs(axis.y) < 1.0E-6) {
				if (Math.abs(at) > box.half()) {
					return new int[]{0, 0};
				}
				continue;
			}
			double one = (-box.half() - at) / axis.y;
			double other = (box.half() - at) / axis.y;
			from = Math.max(from, Math.min(one, other));
			to = Math.min(to, Math.max(one, other));
		}
		return new int[]{Mth.floor(from), Mth.ceil(to)};
	}
}
