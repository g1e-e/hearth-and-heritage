package dev.g1ee.hearthandheritage.timefreeze;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.Vec3;

import java.util.function.UnaryOperator;

/**
 * The turn in steps of 90 degrees that is closest to how a moving structure is turned. Its blocks go back
 * on the grid with it, all together, so that they keep their places next to each other.
 *
 * @param east  where the structure's own east points
 * @param up    where its up points
 * @param south where its south points
 */
public record GridTurn(Direction east, Direction up, Direction south) {
	/** @param toWorld from places in the structure to places in the world */
	public static GridTurn closest(UnaryOperator<Vec3> toWorld) {
		Vec3 origin = toWorld.apply(Vec3.ZERO);
		Vec3 x = toWorld.apply(new Vec3(1, 0, 0)).subtract(origin);
		Vec3 y = toWorld.apply(new Vec3(0, 1, 0)).subtract(origin);
		Vec3 z = toWorld.apply(new Vec3(0, 0, 1)).subtract(origin);
		GridTurn best = null;
		double most = Double.NEGATIVE_INFINITY;
		for (Direction east : Direction.values()) {
			for (Direction up : Direction.values()) {
				if (up.getAxis() == east.getAxis()) {
					continue;
				}
				Vec3 third = east.getUnitVec3().cross(up.getUnitVec3());
				Direction south = Direction.getApproximateNearest(third);
				double match = x.dot(east.getUnitVec3()) + y.dot(up.getUnitVec3()) + z.dot(third);
				if (match > most + 1.0E-6) {
					most = match;
					best = new GridTurn(east, up, south);
				}
			}
		}
		return best;
	}

	public Vec3 apply(Vec3 vector) {
		return east.getUnitVec3().scale(vector.x).add(up.getUnitVec3().scale(vector.y)).add(south.getUnitVec3().scale(vector.z));
	}

	public Direction apply(Direction direction) {
		return switch (direction) {
			case EAST -> east;
			case WEST -> east.getOpposite();
			case UP -> up;
			case DOWN -> up.getOpposite();
			case SOUTH -> south;
			case NORTH -> south.getOpposite();
		};
	}

	/** Turns the block itself. Tipped over, only blocks that can face that way are turned. */
	public BlockState apply(BlockState state) {
		if (up == Direction.UP) {
			return state.rotate(switch (south) {
				case WEST -> Rotation.CLOCKWISE_90;
				case NORTH -> Rotation.CLOCKWISE_180;
				case EAST -> Rotation.COUNTERCLOCKWISE_90;
				default -> Rotation.NONE;
			});
		}
		for (Property<?> property : state.getProperties()) {
			if (property instanceof EnumProperty<?> choices && choices.getValueClass() == Direction.class) {
				state = with(state, choices, apply((Direction) state.getValue(property)));
			} else if (property instanceof EnumProperty<?> choices && choices.getValueClass() == Direction.Axis.class) {
				Direction along = Direction.get(Direction.AxisDirection.POSITIVE, (Direction.Axis) state.getValue(property));
				state = with(state, choices, apply(along).getAxis());
			}
		}
		return state;
	}

	@SuppressWarnings("unchecked")
	private static <T extends Enum<T> & net.minecraft.util.StringRepresentable> BlockState with(BlockState state, EnumProperty<T> property, Object value) {
		return property.getPossibleValues().contains(value) ? state.setValue(property, (T) value) : state;
	}
}
