package dev.g1ee.hearthandheritage.test;

import dev.g1ee.hearthandheritage.ability.Abilities;
import dev.g1ee.hearthandheritage.ability.AwakeningAbility;
import dev.g1ee.hearthandheritage.ability.AwakeningSkill;
import dev.g1ee.hearthandheritage.ability.InstantAbility;
import dev.g1ee.hearthandheritage.ability.StackingAbility;
import dev.g1ee.hearthandheritage.ability.input.InputBinding;
import dev.g1ee.hearthandheritage.ability.input.InputButton;
import dev.g1ee.hearthandheritage.ability.input.InputConditions;
import dev.g1ee.hearthandheritage.ability.input.SkillUse;
import dev.g1ee.hearthandheritage.heritage.Heritage;
import dev.g1ee.hearthandheritage.heritage.Heritages;
import dev.g1ee.hearthandheritage.kindling.Artifact;
import dev.g1ee.hearthandheritage.kindling.ArtifactPassive;
import dev.g1ee.hearthandheritage.kindling.Artifacts;
import net.fabricmc.api.ModInitializer;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;

/**
 * Test-only heritages and abilities, one of each kind, that record what fired so the GameTests can
 * check it. They exist only in the GameTest mod, never in the real one.
 */
public final class TestContent implements ModInitializer {
	public static final String NS = "hearth_and_heritage_gametest";
	public static final int INSTANT_COOLDOWN = 10;
	public static final int STACK_DURATION = 10;
	public static final int AWAKENING_COOLDOWN = 15;
	public static final int CHARGE_MIN = 5;
	public static final int CHARGE_MAX = 20;
	public static final int HOLD_INTERVAL = 4;

	/** Everything that fired, per player, as "name" or "name:heldTicks". */
	private static final Map<ServerPlayer, List<String>> LOG = new WeakHashMap<>();
	private static final Map<ServerPlayer, Integer> STACKS_SEEN = new WeakHashMap<>();

	public static Heritage instantHeritage;
	public static Heritage stackingHeritage;
	public static Heritage awakeningHeritage;
	public static AwakeningAbility awakening;

	/** Artifacts: attack logs "name", use logs "name:use" on its own cooldown, and a passive logs start and stop. */
	public static final int ARTIFACT_COOLDOWN = 10;
	public static Artifact shard;
	public static Artifact heart;
	public static Artifact star;

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(NS, path);
	}

	public static synchronized List<String> log(ServerPlayer player) {
		return LOG.computeIfAbsent(player, p -> new ArrayList<>());
	}

	private static void record(ServerPlayer player, String entry) {
		log(player).add(entry);
	}

	public static int stacksSeen(ServerPlayer player) {
		return STACKS_SEEN.getOrDefault(player, 0);
	}

	private static java.util.function.Consumer<SkillUse> logs(String name) {
		return use -> record(use.player(), name);
	}

	private static Artifact artifact(String name, Item item) {
		return Artifacts.register(Artifact.of(id(name), item, List.of(
				InputBinding.on(InputButton.ATTACK).tap(logs(name)),
				InputBinding.on(InputButton.USE).cooldown(id(name + "_use"), ARTIFACT_COOLDOWN).tap(logs(name + ":use"))
		), List.of(new ArtifactPassive() {
			@Override
			public void start(ServerPlayer player) {
				record(player, name + ":start");
			}

			@Override
			public void stop(ServerPlayer player) {
				record(player, name + ":stop");
			}
		}), 1.0));
	}

	@Override
	public void onInitialize() {
		shard = artifact("shard", Items.ECHO_SHARD);
		heart = artifact("heart", Items.HEART_OF_THE_SEA);
		star = artifact("star", Items.NETHER_STAR);
		Abilities.register(id("instant"), new InstantAbility(INSTANT_COOLDOWN, player -> {
			record(player, "instant");
			return true;
		}));
		Abilities.register(id("stacking"), new StackingAbility(0, 3, STACK_DURATION, StackingAbility.Decay.ONE_AT_A_TIME) {
			@Override
			public void onStacksChanged(ServerPlayer player, int oldStacks, int newStacks) {
				STACKS_SEEN.put(player, newStacks);
			}
		});
		awakening = Abilities.register(id("awakening"), new AwakeningAbility(AWAKENING_COOLDOWN, 0, List.of(
				new AwakeningSkill(id("strike"), () -> new ItemStack(Items.IRON_SWORD), 0, List.of(
						InputBinding.on(InputButton.ATTACK).tap(logs("strike")),
						InputBinding.on(InputButton.ATTACK).when(InputConditions.SNEAKING).tap(logs("sneak_strike")),
						InputBinding.on(InputButton.ATTACK).when(InputConditions.JUMP_HELD).tap(logs("jump_strike")),
						InputBinding.on(InputButton.ATTACK).when(InputConditions.SNEAKING, InputConditions.JUMP_HELD).tap(logs("sneak_jump_strike")))),
				new AwakeningSkill(id("beam"), () -> new ItemStack(Items.BLAZE_ROD), 0, List.of(
						InputBinding.on(InputButton.USE).charge(CHARGE_MIN, CHARGE_MAX,
								use -> record(use.player(), "beam:" + use.heldTicks())))),
				new AwakeningSkill(id("flurry"), () -> new ItemStack(Items.FEATHER), 0, List.of(
						InputBinding.on(InputButton.USE).hold(HOLD_INTERVAL, 0, logs("flurry"))))
		)) {
			@Override
			public void onEnter(ServerPlayer player) {
				record(player, "enter");
			}

			@Override
			public void onExit(ServerPlayer player) {
				record(player, "exit");
			}
		});
		instantHeritage = Heritages.register(new Heritage(id("instant"), false, Optional.of(id("instant"))));
		stackingHeritage = Heritages.register(new Heritage(id("stacking"), false, Optional.of(id("stacking"))));
		awakeningHeritage = Heritages.register(new Heritage(id("awakening"), false, Optional.of(id("awakening"))));
	}
}
