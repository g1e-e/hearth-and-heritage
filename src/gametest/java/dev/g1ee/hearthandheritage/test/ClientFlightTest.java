package dev.g1ee.hearthandheritage.test;

import com.mojang.blaze3d.platform.NativeImage;
import dev.g1ee.hearthandheritage.HearthAndHeritage;
import dev.g1ee.hearthandheritage.client.flight.ClientFlight;
import dev.g1ee.hearthandheritage.worldheart.TimeGrab;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.util.ARGB;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;

/** After a swap everything flies over: nothing vanishes, nothing appears out of nowhere, and time waits for it. */
public class ClientFlightTest implements FabricClientGameTest {
	private static final BlockPos AWAY = new BlockPos(9, 3, 4);

	@Override
	public void runTest(ClientGameTestContext context) {
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			TestServerContext server = world.getServer();
			server.runCommand("gamemode creative @a");
			server.runCommand("gamerule spawn_mobs false");
			server.runCommand("gamerule advance_time false");
			server.runCommand("time set 6000");
			// High enough to see the roof with everything on it.
			server.runCommand("setblock 0 -53 -2 stone");
			server.runCommand("tp @a 0.5 -52 -1.5 20 22");
			// A little house with everything that is drawn in its own way.
			server.runCommand("fill -5 -60 6 -1 -57 10 oak_planks hollow");
			server.runCommand("fill -5 -56 6 -1 -56 10 grass_block");
			server.runCommand("fill -4 -59 6 -2 -58 6 glass");
			server.runCommand("setblock -3 -55 8 chest{Items:[{Slot:0b,id:\"minecraft:diamond\",count:5}]}");
			server.runCommand("setblock -4 -55 7 poppy");
			server.runCommand("setblock -2 -55 7 torch");
			server.runCommand("setblock -2 -55 9 oak_sign");
			server.runCommand("setblock -3 -59 8 glowstone");
			server.runCommand("fill -5 -60 4 -1 -60 5 blue_stained_glass");
			server.runCommand("summon pig -3.5 -55 9.5 {Silent:1b,NoAI:1b}");
			server.runCommand("summon minecart -4.5 -55 8.5");
			// Something for it to change places with.
			server.runCommand("fill 6 -58 11 7 -56 12 gold_block");
			world.getClientLevel().waitForChunksRender();
			ClientTimeGrabTest.giveWorldHeart(context, server);
			context.runOnClient(client -> client.options.hideGui = true);
			ClientTimeGrabTest.hold(server, new Vec3(-2.5, -56.5, 7.5), 4.4);
			context.waitTicks(20);
			// The outlines go at once, so they must not be in the picture.
			server.runOnServer(s -> TimeGrab.cancel(s.getPlayerList().getPlayers().getFirst()));
			context.waitTicks(3);
			Path before = picture(context, "flight_before");
			ClientTimeGrabTest.hold(server, new Vec3(-2.5, -56.5, 7.5), 4.4);
			context.waitTicks(2);
			server.runOnServer(s -> TimeGrab.swapForTest(s.getPlayerList().getPlayers().getFirst(), AWAY));
			context.waitFor(client -> ClientFlight.isActive());
			// Everything hangs in its old place until all is ready, and it must not show when what draws it changes.
			int start = 0;
			for (int i = 0; !context.computeOnClient(client -> ClientFlight.hasTakenOff()); i++) {
				Path hanging = picture(context, "flight_start_" + i);
				if (!context.computeOnClient(client -> ClientFlight.hasTakenOff())) {
					start = Math.max(start, changedPixels(before, hanging));
				}
			}
			boolean waited = true;
			for (int i = 1; context.computeOnClient(client -> ClientFlight.isActive()) && i < 80; i++) {
				if (i % 4 == 0) {
					picture(context, String.format("flight_%02d", i));
				}
				Vec3 pig = server.computeOnServer(s -> s.overworld().getEntities(EntityType.PIG, AABB.ofSize(new Vec3(0, -55, 10), 60, 40, 60), e -> true).getFirst().position());
				waited &= !server.computeOnServer(s -> TimeGrab.isFlyingForTest()) || pig.distanceTo(new Vec3(5.5, -52, 13.5)) < 0.1;
				context.waitTick();
			}
			Path landed = picture(context, "flight_landed");
			context.waitTicks(20);
			int end = ClientTimeGrabTest.differentPixels(landed, picture(context, "flight_after"));
			HearthAndHeritage.LOGGER.info("Structure flight: {} pixels change at the start, {} at the end, waited {}", start, end, waited);
			int diamonds = server.computeOnServer(s -> s.overworld().getBlockEntity(new BlockPos(-3, -55, 8).offset(AWAY)) instanceof net.minecraft.world.level.block.entity.ChestBlockEntity chest
					? chest.getItem(0).getCount() : -1);
			boolean gold = server.computeOnServer(s -> s.overworld().getBlockState(new BlockPos(6, -58, 11).subtract(AWAY)).is(Blocks.GOLD_BLOCK));
			// The flame of the torch, and the shadow of the minecart, which Create draws twice as long as it stands still.
			if (start > 250) {
				throw new AssertionError(start + " pixels change before anything takes off");
			}
			if (!waited || diamonds != 5 || !gold) {
				throw new AssertionError("waited " + waited + ", diamonds " + diamonds + ", gold " + gold);
			}
			context.runOnClient(client -> client.options.hideGui = false);
		}
	}

	/** How many pixels of the whole picture look different. The ground may get a little lighter where a shadow goes. */
	private static int changedPixels(Path first, Path second) {
		try (NativeImage one = NativeImage.read(Files.newInputStream(first)); NativeImage other = NativeImage.read(Files.newInputStream(second))) {
			int changed = 0;
			for (int x = 0; x < one.getWidth(); x++) {
				for (int y = 0; y < one.getHeight(); y++) {
					int a = one.getPixel(x, y);
					int b = other.getPixel(x, y);
					if (Math.abs(ARGB.red(a) - ARGB.red(b)) > 24 || Math.abs(ARGB.green(a) - ARGB.green(b)) > 24 || Math.abs(ARGB.blue(a) - ARGB.blue(b)) > 24) {
						changed++;
					}
				}
			}
			return changed;
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	/** Sodium can't draw the additional frame that the usual way to take a picture asks for. */
	private static Path picture(ClientGameTestContext context, String name) {
		if (!FabricLoader.getInstance().isModLoaded("sodium")) {
			return context.takeScreenshot(name);
		}
		context.waitTick();
		Path file = FabricLoader.getInstance().getGameDir().resolve("screenshots").resolve(name + ".png");
		AtomicBoolean done = new AtomicBoolean();
		context.runOnClient(client -> Screenshot.takeScreenshot(client.getMainRenderTarget(), image -> {
			try (image) {
				Files.createDirectories(file.getParent());
				image.writeToFile(file);
			} catch (IOException e) {
				throw new UncheckedIOException(e);
			}
			done.set(true);
		}));
		context.waitFor(client -> done.get());
		return file;
	}
}
