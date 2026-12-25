package dev.g1ee.hearthandheritage.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import dev.g1ee.hearthandheritage.HearthAndHeritage;
import dev.g1ee.hearthandheritage.worldheart.GrabSettings;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Server config, {@code config/hearth_and_heritage.json}. Created with defaults on first start and
 * re-read with {@code /hearth_and_heritage reload} (see {@code HeritageCommands}).
 */
public final class HearthConfig {
	/** The account that owned Artifice before it became configurable (g1ee_). */
	private static final String DEFAULT_ARTIFICE_OWNER = "0aee8800-bc21-4eea-81f5-f188daf537ef";
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	private static volatile Set<UUID> artificeOwners = Set.of(UUID.fromString(DEFAULT_ARTIFICE_OWNER));

	private static final double DEFAULT_ATTUNEMENT_HOURS = 25.0;
	private static volatile double attunementHours = DEFAULT_ATTUNEMENT_HOURS;

	private static volatile GrabSettings grab = new GrabSettings();

	private HearthConfig() {
	}

	/** The on-disk shape of the file. */
	private static final class Data {
		/** Player UUIDs that hold the unique Artifice heritage. */
		List<String> artificeOwners = new ArrayList<>(List.of(DEFAULT_ARTIFICE_OWNER));
		/** Hours of real use a Kindling needs to attune to an artifact (before the artifact's own factor). */
		double attunementHours = DEFAULT_ATTUNEMENT_HOURS;
		GrabSettings worldHeartGrab = new GrabSettings();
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
						write = !json.getAsJsonObject().has("attunementHours") || !json.getAsJsonObject().has("worldHeartGrab")
								|| json.getAsJsonObject().get("worldHeartGrab") instanceof JsonObject grab && !grab.has("pullSpeed");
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
		artificeOwners = parseOwners(data.artificeOwners);
		grab = checked(data.worldHeartGrab);
		if (data.attunementHours > 0.0) {
			attunementHours = data.attunementHours;
		} else {
			HearthAndHeritage.LOGGER.warn("Ignoring attunementHours {} in {}: it must be above 0", data.attunementHours, path);
			attunementHours = DEFAULT_ATTUNEMENT_HOURS;
		}
	}

	private static GrabSettings checked(GrabSettings settings) {
		String problem = settings == null ? "it is empty" : settings.problem();
		if (problem == null) {
			return settings;
		}
		HearthAndHeritage.LOGGER.warn("Ignoring worldHeartGrab in {}: {}", path(), problem);
		return new GrabSettings();
	}

	private static Set<UUID> parseOwners(List<String> values) {
		if (values == null) {
			return Set.of();
		}
		List<UUID> owners = new ArrayList<>();
		for (String value : values) {
			try {
				owners.add(UUID.fromString(value.trim()));
			} catch (IllegalArgumentException | NullPointerException e) {
				HearthAndHeritage.LOGGER.warn("Ignoring invalid Artifice owner UUID '{}' in {}", value, path());
			}
		}
		return Set.copyOf(owners);
	}

	public static Set<UUID> artificeOwners() {
		return artificeOwners;
	}

	public static double attunementHours() {
		return attunementHours;
	}

	public static GrabSettings grab() {
		return grab;
	}

	/** Replaces the owner list in memory only (for GameTests). */
	public static void setArtificeOwnersForTest(Set<UUID> owners) {
		if (!FabricLoader.getInstance().isDevelopmentEnvironment()) {
			throw new IllegalStateException("Test hook used outside development");
		}
		artificeOwners = Set.copyOf(owners);
	}
}
