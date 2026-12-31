package dev.g1ee.hearthandheritage.test;

import dev.g1ee.hearthandheritage.timefreeze.TimeFreeze;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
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
			server.runCommand("tp @a 0.5 -60 0.5 0 0");
			server.runCommand("fill -2 -60 5 2 -58 5 magma_block");
			server.runCommand("fill -2 -57 5 2 -57 5 netherrack");
			server.runCommand("fill -2 -56 5 2 -56 5 fire");
			server.runCommand("setblock 0 -60 4 water");
			server.runCommand("summon blaze 1.5 -60 3.5 {NoAI:1b,Silent:1b,HasVisualFire:1b}");
			server.runCommand("summon falling_block -1.5 -59 3.5 {BlockState:{Name:\"minecraft:magma_block\"},NoGravity:1b,Time:-30000}");
			world.getClientLevel().waitForChunksRender();
			ClientTimeGrabTest.giveWorldHeart(context, server);
			context.waitTicks(20);
			context.runOnClient(client -> {
				if (Iris.isPackInUseQuick() != shaders) {
					throw new AssertionError("the shaders are " + (shaders ? "off" : "on"));
				}
			});
			shot(context, name + "_before");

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

	/** Of what is on the screen. The usual way draws it again, which Sodium does not allow. */
	private static void shot(ClientGameTestContext context, String name) {
		context.runOnClient(client -> Screenshot.takeScreenshot(client.getMainRenderTarget(), image -> {
			try (image) {
				image.writeToFile(Files.createDirectories(client.gameDirectory.toPath().resolve("screenshots")).resolve(name + ".png"));
			} catch (IOException e) {
				throw new UncheckedIOException(e);
			}
		}));
		context.waitTick();
	}
}
