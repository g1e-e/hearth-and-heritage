package dev.g1ee.hearthandheritage.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;
import dev.g1ee.hearthandheritage.HearthAndHeritage;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Server config, {@code config/hearth_and_heritage.json}. Created with defaults on first start and
 * re-read with {@code /hearth_and_heritage reload} (see {@code HeritageCommands}).
 */
public final class HearthConfig {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	private static final double DEFAULT_ATTUNEMENT_HOURS = 25.0;
	private static volatile double attunementHours = DEFAULT_ATTUNEMENT_HOURS;

	private HearthConfig() {
	}

	/** The on-disk shape of the file. */
	private static final class Data {
		/** Hours of real use a Kindling needs to attune to an artifact (before the artifact's own factor). */
		double attunementHours = DEFAULT_ATTUNEMENT_HOURS;
	}

	public static Path path() {
		return FabricLoader.getInstance().getConfigDir().resolve(HearthAndHeritage.MOD_ID + ".json");
	}

	/** Reads the file, writing it with defaults if it does not exist. Keeps the previous values when it cannot be read. */
	public static synchronized void load() {
		Path path = path();
		Data data = new Data();
		boolean write = false;
		try {
			if (Files.exists(path)) {
				try (Reader reader = Files.newBufferedReader(path)) {
					JsonElement json = GSON.fromJson(reader, JsonElement.class);
					Data read = GSON.fromJson(json, Data.class);
					if (read != null) {
						data = read;
						// A file from an older version: add the settings it is missing so they can be found.
						write = !json.getAsJsonObject().has("attunementHours");
					}
				}
			} else {
				write = true;
			}
			if (write) {
				Files.createDirectories(path.getParent());
				try (Writer writer = Files.newBufferedWriter(path)) {
					GSON.toJson(data, writer);
				}
			}
		} catch (IOException | JsonParseException e) {
			HearthAndHeritage.LOGGER.error("Could not read {}, keeping the previous settings", path, e);
			return;
		}
		if (data.attunementHours > 0.0) {
			attunementHours = data.attunementHours;
		} else {
			HearthAndHeritage.LOGGER.warn("Ignoring attunementHours {} in {}: it must be above 0", data.attunementHours, path);
			attunementHours = DEFAULT_ATTUNEMENT_HOURS;
		}
	}

	public static double attunementHours() {
		return attunementHours;
	}
}
