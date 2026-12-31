package dev.g1ee.hearthandheritage.test;

import com.mojang.blaze3d.platform.NativeImage;
import dev.g1ee.hearthandheritage.timefreeze.TimeFreeze;
import dev.g1ee.hearthandheritage.worldheart.TimeGrab;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.util.ARGB;
import net.minecraft.world.phys.Vec3;
import net.irisshaders.iris.Iris;
import net.minecraft.client.Screenshot;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/** The grab while Iris draws the world with a shader pack, which draws all of it once more for the shadows. */
final class ShadersGrabTest {
	private static final String PACK = "hearth_and_heritage_test";
	private static final String SCREEN = """
			#version 330 compatibility
			out vec2 at;
			void main() {
			    gl_Position = ftransform();
			    at = (gl_TextureMatrix[0] * gl_MultiTexCoord0).xy;
			}
			""";
	private static final Map<String, String> FILES = Map.of(
			"shadow.vsh", SCREEN,
			"shadow.fsh", """
					#version 330 compatibility
					uniform sampler2D gtexture;
					in vec2 at;
					layout(location = 0) out vec4 color;
					void main() {
					    color = texture(gtexture, at);
					}
					""",
			// Something that moves by itself, like the waves of most packs.
			"gbuffers_terrain.vsh", SCREEN,
			"gbuffers_terrain.fsh", """
					#version 330 compatibility
					uniform sampler2D gtexture;
					uniform float frameTimeCounter;
					in vec2 at;
					layout(location = 0) out vec4 color;
					void main() {
					    color = texture(gtexture, at);
					    if (color.a < 0.1) {
					        discard;
					    }
					    color.rgb *= 0.8 + 0.2 * sin(frameTimeCounter * 5.0);
					}
					""",
			"final.vsh", SCREEN,
			// The shadows, small in a corner, so that the pack needs them.
			"final.fsh", """
					#version 330 compatibility
					uniform sampler2D colortex0;
					uniform sampler2D shadowtex0;
					in vec2 at;
					layout(location = 0) out vec4 color;
					void main() {
					    color = max(at.x, at.y) < 0.2 ? vec4(texture(shadowtex0, at * 5.0).rrr, 1.0) : texture(colortex0, at);
					}
					""");

	private ShadersGrabTest() {
	}

	static void run(ClientGameTestContext context) {
		use(context, true);
		grab(context, "shaders_on", true);
		use(context, false);
		grab(context, "shaders_off", false);
	}

	private static void use(ClientGameTestContext context, boolean shaders) {
		context.runOnClient(client -> {
			try {
				Path pack = Files.createDirectories(Iris.getShaderpacksDirectory().resolve(PACK).resolve("shaders"));
				for (Map.Entry<String, String> file : FILES.entrySet()) {
					Files.writeString(pack.resolve(file.getKey()), file.getValue());
				}
				Iris.getIrisConfig().setShaderPackName(PACK);
				Iris.getIrisConfig().setShadersEnabled(shaders);
				Iris.getIrisConfig().save();
				Iris.reload();
			} catch (IOException e) {
				throw new UncheckedIOException(e);
			}
		});
	}

	private static void grab(ClientGameTestContext context, String name, boolean shaders) {
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			TestServerContext server = world.getServer();
			server.runCommand("gamemode creative @a");
			server.runCommand("time set 4000");
			server.runCommand("gamerule advance_time false");
			server.runCommand("gamerule fire_spread_radius_around_player 0");
			server.runCommand("tp @a 0.5 -60 0.5 0 0");
			server.runCommand("fill -2 -60 5 2 -58 5 magma_block");
			server.runCommand("fill -2 -57 5 2 -57 5 netherrack");
			server.runCommand("fill -2 -56 5 2 -56 5 fire");
			server.runCommand("setblock 0 -58 4 glass");
			server.runCommand("setblock 0 -58 6 glass");
			server.runCommand("setblock 0 -58 5 water");
			server.runCommand("summon blaze 1.5 -60 3.5 {NoAI:1b,Silent:1b,HasVisualFire:1b}");
			world.getClientLevel().waitForChunksRender();
			ClientTimeGrabTest.giveWorldHeart(context, server);
			context.waitTicks(20);
			context.runOnClient(client -> {
				if (Iris.isPackInUseQuick() != shaders) {
					throw new AssertionError("the shaders are " + (shaders ? "off" : "on"));
				}
			});
			context.runOnClient(client -> client.options.hideGui = true);
			int moving = changes(context, name + "_moving");
			ClientTimeGrabTest.hold(server, new Vec3(0.5, -58.0, 5.0), 3.0);
			// Until the pale cube has come to rest.
			context.waitTicks(30);
			int frozen = changes(context, name + "_frozen");
			if (moving == 0 || frozen > 0) {
				throw new AssertionError(name + ": " + moving + " pixels change, " + frozen + " in the cube");
			}
			int before = purple(context, name + "_moving_1");
			int after = purple(context, name + "_frozen_1");
			if (after - before < 10) {
				throw new AssertionError(name + ": the sides of the cube do not show, " + before + " became " + after);
			}
			server.runOnServer(s -> TimeGrab.cancel(s.getPlayerList().getPlayers().getFirst()));
			context.waitTicks(5);
			context.runOnClient(client -> client.options.hideGui = false);
			// Drawn with the shader of the terrain as well, but not by Sodium, so that one pulses on.
			server.runCommand("summon falling_block -1.5 -59 3.5 {BlockState:{Name:\"minecraft:magma_block\"},NoGravity:1b,Time:-30000}");

			context.getInput().holdMouse(GLFW.GLFW_MOUSE_BUTTON_RIGHT);
			context.waitTicks(20);
			shot(context, name + "_growing");
			context.getInput().releaseMouse(GLFW.GLFW_MOUSE_BUTTON_RIGHT);
			context.waitFor(client -> TimeFreeze.boxes(client.level).distance(client.player.getUUID()) > 0);
			server.runCommand("tp @a 0.5 -60 0.5 -40 -20");
			context.waitTicks(20);
			shot(context, name + "_aiming");
			context.getInput().pressMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
			context.waitFor(client -> TimeFreeze.boxes(client.level).isEmpty());
			context.waitTicks(10);
			shot(context, name + "_swapped");
		}
	}

	private static int changes(ClientGameTestContext context, String name) {
		Path first = shot(context, name + "_1");
		context.waitTicks(27);
		// The light of fire and magma flickers a little by itself.
		return ClientTimeGrabTest.differentPixels(first, shot(context, name + "_2"), 2);
	}

	/** How much more blue than green the netherrack is, which has as much of both unless a purple side is in front. */
	private static int purple(ClientGameTestContext context, String name) {
		Path file = context.computeOnClient(client -> client.gameDirectory.toPath().resolve("screenshots").resolve(name + ".png"));
		try (NativeImage image = NativeImage.read(Files.newInputStream(file))) {
			int sum = 0;
			for (int x = 0; x < 40; x++) {
				for (int y = 0; y < 30; y++) {
					int color = image.getPixel(image.getWidth() * 9 / 16 + x, image.getHeight() / 5 + y);
					sum += ARGB.blue(color) - ARGB.green(color);
				}
			}
			return sum / 1200;
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	/** Of what is on the screen. The usual way draws it again, which Sodium does not allow. */
	private static Path shot(ClientGameTestContext context, String name) {
		Path file = context.computeOnClient(client -> client.gameDirectory.toPath().resolve("screenshots").resolve(name + ".png"));
		context.runOnClient(client -> Screenshot.takeScreenshot(client.getMainRenderTarget(), image -> {
			try (image) {
				Files.createDirectories(file.getParent());
				image.writeToFile(file);
			} catch (IOException e) {
				throw new UncheckedIOException(e);
			}
		}));
		context.waitTick();
		return file;
	}
}
