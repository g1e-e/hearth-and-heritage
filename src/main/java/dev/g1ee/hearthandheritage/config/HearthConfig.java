package dev.g1ee.hearthandheritage.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import dev.g1ee.hearthandheritage.HearthAndHeritage;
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

	private HearthConfig() {
	}

	/** The on-disk shape of the file. */
	private static final class Data {
		/** Player UUIDs that hold the unique Artifice heritage. */
		List<String> artificeOwners = new ArrayList<>(List.of(DEFAULT_ARTIFICE_OWNER));
	}

	public static Path path() {
		return FabricLoader.getInstance().getConfigDir().resolve(HearthAndHeritage.MOD_ID + ".json");
	}

	/** Reads the file, writing it with defaults if it does not exist. Keeps the previous values when it cannot be read. */
	public static synchronized void load() {
		Path path = path();
		Data data = new Data();
		try {
			if (Files.exists(path)) {
				try (Reader reader = Files.newBufferedReader(path)) {
					Data read = GSON.fromJson(reader, Data.class);
					if (read != null) {
						data = read;
					}
				}
			} else {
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

	/** Replaces the owner list in memory only (for GameTests). */
	public static void setArtificeOwnersForTest(Set<UUID> owners) {
		if (!FabricLoader.getInstance().isDevelopmentEnvironment()) {
			throw new IllegalStateException("Test hook used outside development");
		}
		artificeOwners = Set.copyOf(owners);
	}
}
