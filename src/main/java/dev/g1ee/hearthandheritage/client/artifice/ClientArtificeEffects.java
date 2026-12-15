package dev.g1ee.hearthandheritage.client.artifice;

import dev.g1ee.hearthandheritage.heritage.artifice.Artifice;
import dev.g1ee.hearthandheritage.network.ArtificeCameraPayload;
import dev.g1ee.hearthandheritage.network.ArtificeEffectPayload;
import dev.g1ee.hearthandheritage.network.CompassSelectionPayload;
import dev.g1ee.hearthandheritage.client.platform.ClientNet;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jspecify.annotations.Nullable;

/**
 * Client side of Artifice item effects (recovery compass): while one is active, left and right clicks
 * are sent to the server as effect intents instead of attacking, mining or using the item, and the
 * compass selection is highlighted (block outline, entity glow). Only the server decides anything.
 */
public final class ClientArtificeEffects {
	/** Outline colour for the selected block (opaque cyan) and its line width. */
	private static final int OUTLINE_ARGB = 0xFF55E8FF;
	private static final float OUTLINE_WIDTH = 3.0F;

	private static @Nullable GlobalPos selectedBlock;
	private static int selectedEntity = -1;
	/** Right click fires once per press, not every 4 ticks while held. */
	private static boolean useLatched;
	/** A line ability (creaking heart, beacon) is being held: send the look every tick. */
	private static boolean lineHeld;

	private ClientArtificeEffects() {
	}

	public static void init() {
		ClientNet.receiver(CompassSelectionPayload.TYPE, payload -> {
			selectedBlock = payload.block().orElse(null);
			selectedEntity = payload.entityId();
		});
		NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> {
			selectedBlock = null;
			selectedEntity = -1;
			useLatched = false;
			lineHeld = false;
		});
		NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post event) -> tick(Minecraft.getInstance()));
	}

	/** True while the local player's selected, toggled-on Artifice stack has an effect. */
	public static boolean active(Minecraft minecraft) {
		LocalPlayer player = minecraft.player;
		return player != null && !player.isSpectator() && Artifice.itemEffectActive(player);
	}

	/** Left click. Returns true when it was turned into an effect intent (vanilla must not run). */
	public static boolean attack(Minecraft minecraft) {
		if (!active(minecraft)) {
			return false;
		}
		LocalPlayer player = minecraft.player;
		ClientNet.send(new ArtificeEffectPayload(ArtificeEffectPayload.ATTACK, player.getYRot(), player.getXRot(), crosshair(minecraft)));
		player.swing(InteractionHand.MAIN_HAND);
		return true;
	}

	/** Right click. Returns true when vanilla must not run (sent, or latched while still held). */
	public static boolean use(Minecraft minecraft) {
		if (!active(minecraft)) {
			return false;
		}
		if (!useLatched) {
			useLatched = true;
			LocalPlayer player = minecraft.player;
			if (Artifice.cameraUse(player)) {
				// Real camera (the same eye and view the crosshair pick uses, so height mods are respected).
				lineHeld = true;
				ClientNet.send(new ArtificeCameraPayload(ArtificeCameraPayload.LINE_START, player.getEyePosition(1.0F), player.getViewVector(1.0F)));
				player.swing(InteractionHand.MAIN_HAND);
				return true;
			}
			ClientNet.send(new ArtificeEffectPayload(ArtificeEffectPayload.USE, player.getYRot(), player.getXRot(), crosshair(minecraft)));
			player.swing(InteractionHand.MAIN_HAND);
		}
		return true;
	}

	/** The client's own crosshair result, the same one vanilla uses for breaking, attacking and using. */
	private static ArtificeEffectPayload.ClientHit crosshair(Minecraft minecraft) {
		return ArtificeEffectPayload.ClientHit.of(minecraft.hitResult, minecraft.crosshairPickEntity);
	}

	public static boolean isSelectedEntity(Entity entity) {
		Minecraft minecraft = Minecraft.getInstance();
		return selectedEntity >= 0 && entity.getId() == selectedEntity && entity.level() == minecraft.level && active(minecraft);
	}

	private static void tick(Minecraft minecraft) {
		if (!minecraft.options.keyUse.isDown()) {
			useLatched = false;
		}
		if (lineHeld) {
			LocalPlayer player = minecraft.player;
			if (player == null || minecraft.getConnection() == null) {
				lineHeld = false;
			} else if (!minecraft.options.keyUse.isDown() || !active(minecraft) || !Artifice.cameraUse(player)) {
				lineHeld = false;
				ClientNet.send(new ArtificeCameraPayload(ArtificeCameraPayload.LINE_STOP, player.getEyePosition(1.0F), player.getViewVector(1.0F)));
			} else {
				ClientNet.send(new ArtificeCameraPayload(ArtificeCameraPayload.LINE_HOLD, player.getEyePosition(1.0F), player.getViewVector(1.0F)));
			}
		}
		GlobalPos block = selectedBlock;
		if (block == null || minecraft.level == null || !active(minecraft) || block.dimension() != minecraft.level.dimension()) {
			return;
		}
		try {
			for (BlockPos cell : Artifice.compassStructure(minecraft.level, block.pos())) {
				BlockState state = minecraft.level.getBlockState(cell);
				VoxelShape shape = state.getShape(minecraft.level, cell);
				AABB box = shape.isEmpty() ? new AABB(cell) : shape.bounds().move(cell);
				Gizmos.cuboid(box.inflate(0.004), GizmoStyle.stroke(OUTLINE_ARGB, OUTLINE_WIDTH)).setAlwaysOnTop();
			}
		} catch (IllegalStateException ignored) {
			// No gizmo collector this tick (not inside a client tick); try again next tick.
		}
	}
}
