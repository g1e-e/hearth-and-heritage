package dev.g1ee.hearthandheritage.kindling;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import dev.g1ee.hearthandheritage.ability.Abilities;
import dev.g1ee.hearthandheritage.ability.AbilityServer;
import dev.g1ee.hearthandheritage.ability.AwakeningSkill;
import dev.g1ee.hearthandheritage.heritage.Heritage;
import dev.g1ee.hearthandheritage.heritage.HeritageServer;
import dev.g1ee.hearthandheritage.heritage.Heritages;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The Kindling heritage, g1ee_'s own. Others only hold it when it is granted by command. A Kindling equips one artifact and awakens to use its
 * power. Attuning to an artifact turns them into The Hearth: the attuned artifact's power is theirs
 * without the item, and they can equip three more.
 *
 * <p>This class holds the rules both sides share; {@link KindlingServer} changes things. The names
 * players see are only in the language file, so renaming the heritage does not touch saved data.
 */
public final class Kindling {
	/** g1ee_. A UUID, so a name change neither loses the heritage nor lets someone else claim it. */
	private static final UUID OWNER = UUID.fromString("0aee8800-bc21-4eea-81f5-f188daf537ef");
	private static final Set<UUID> TEST_OWNERS = ConcurrentHashMap.newKeySet();

	public static final Identifier ID = HearthAndHeritage.id("kindling");
	public static final KindlingAwakening AWAKENING = Abilities.register(ID, new KindlingAwakening());
	public static final Heritage HERITAGE = Heritages.register(new Heritage(ID, Optional.of(ID)));

	/** Side hotbar slot of the attuned artifact once there is one; the equipped artifacts follow it. */
	public static final int ATTUNED_SLOT = 0;

	static final AttachmentType<EquippedArtifacts> EQUIPPED = AttachmentRegistry.create(HearthAndHeritage.id("equipped_artifacts"),
			builder -> builder.persistent(EquippedArtifacts.CODEC).initializer(EquippedArtifacts::new).copyOnDeath());

	/** What the client knows about its own player; set by the client mod. */
	public interface ClientView {
		boolean isActive(Player player);

		Optional<Identifier> attuned();

		/** The selected side hotbar slot, or -1 while not awakened. */
		int selectedSlot();
	}

	private static @Nullable ClientView clientView;

	private Kindling() {
	}

	/** Loads the class, which registers the heritage and its awakening. */
	public static void init() {
		KindlingServer.init();
	}

	public static void setClientView(ClientView view) {
		clientView = view;
	}

	/** Whether Kindling is theirs from the start, and only they can change their heritage. */
	public static boolean isOwner(UUID player) {
		return OWNER.equals(player) || TEST_OWNERS.contains(player);
	}

	/** Lets a test player hold the heritage. */
	public static void addOwnerForTest(UUID player) {
		HearthAndHeritage.requireDevelopment();
		TEST_OWNERS.add(player);
	}

	/** Whether this is the player's heritage right now. */
	public static boolean isActive(Player player) {
		if (player instanceof ServerPlayer serverPlayer) {
			return HeritageServer.activeHeritage(serverPlayer) == HERITAGE;
		}
		return clientView != null && clientView.isActive(player);
	}

	public static Optional<Identifier> attuned(Player player) {
		if (player instanceof ServerPlayer serverPlayer) {
			return KindlingServer.attunement(serverPlayer).attuned();
		}
		return clientView == null ? Optional.empty() : clientView.attuned();
	}

	/** Whether the player has evolved into The Hearth. */
	public static boolean isHearth(Player player) {
		return attuned(player).isPresent();
	}

	public static Component displayName(boolean hearth) {
		return hearth ? Component.translatable("heritage.hearth_and_heritage.kindling.evolved") : HERITAGE.displayName();
	}

	public static EquippedArtifacts equipped(Player player) {
		return player.getAttachedOrCreate(EQUIPPED);
	}

	/** How many artifacts the player can equip: none without the heritage, one, or three as The Hearth. */
	public static int unlockedSlots(Player player) {
		if (!isActive(player)) {
			return 0;
		}
		return isHearth(player) ? EquippedArtifacts.SIZE : 1;
	}

	/** Whether this stack can go in that artifact slot. No artifact can be held twice, the attuned one included. */
	public static boolean canEquip(Player player, int slot, ItemStack stack) {
		Artifact artifact = Artifacts.of(stack);
		if (artifact == null || slot >= unlockedSlots(player) || attuned(player).filter(artifact.id()::equals).isPresent()) {
			return false;
		}
		EquippedArtifacts equipped = equipped(player);
		for (int i = 0; i < EquippedArtifacts.SIZE; i++) {
			if (i != slot && Artifacts.of(equipped.getItem(i)) == artifact) {
				return false;
			}
		}
		return true;
	}

	/** The artifact in each side hotbar slot: the attuned one first (The Hearth only), then the equipped ones. */
	public static List<Optional<Artifact>> hotbar(Player player) {
		List<Optional<Artifact>> slots = new ArrayList<>();
		Optional<Identifier> attuned = attuned(player);
		if (attuned.isPresent()) {
			slots.add(attuned.map(Artifacts::get));
		}
		EquippedArtifacts equipped = equipped(player);
		for (int i = 0; i < unlockedSlots(player); i++) {
			slots.add(Optional.ofNullable(Artifacts.of(equipped.getItem(i))));
		}
		return slots;
	}

	/** Side hotbar slot selected while awakened with this heritage, or -1. */
	private static int selectedSlot(Player player) {
		if (player instanceof ServerPlayer serverPlayer) {
			return AbilityServer.awakening(serverPlayer) == AWAKENING ? AbilityServer.selectedSlot(serverPlayer) : -1;
		}
		return clientView == null ? -1 : clientView.selectedSlot();
	}

	/** The artifacts whose passives work right now: the attuned one, and the selected one while awakened. */
	static Set<Artifact> passiveArtifacts(Player player) {
		Set<Artifact> artifacts = new LinkedHashSet<>();
		if (!player.isAlive() || player.isSpectator() || !isActive(player)) {
			return artifacts;
		}
		attuned(player).map(Artifacts::get).ifPresent(artifacts::add);
		int selected = selectedSlot(player);
		if (selected >= 0) {
			List<Optional<Artifact>> hotbar = hotbar(player);
			if (selected < hotbar.size()) {
				hotbar.get(selected).ifPresent(artifacts::add);
			}
		}
		return artifacts;
	}

	/** Whether a passive lets the player eat without being hungry. */
	public static boolean canAlwaysEat(Player player) {
		for (Artifact artifact : passiveArtifacts(player)) {
			if (artifact.passives().stream().anyMatch(ArtifactPassive::canAlwaysEat)) {
				return true;
			}
		}
		return false;
	}

	static List<Optional<AwakeningSkill>> skills(Player player) {
		return hotbar(player).stream().map(slot -> slot.map(Artifact::skill)).toList();
	}
}
