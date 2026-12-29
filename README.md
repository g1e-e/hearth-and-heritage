# Hearth & Heritage

A Fabric mod for Minecraft 26.1.2. Every player carries a **heritage**: a lineage with a tier and,
eventually, its own ability on the ability key.

- **Mod ID:** `hearth_and_heritage`
- **Loader:** Fabric (Loader 0.20.1, Fabric API 0.155.5+26.1.2)
- **Java:** 25

## What is in it

- **Heritages.** Each player holds at most one, shown on the heritage panel in the inventory. **Kindling** is
  g1ee_'s own (see below), and others only get it when an admin grants it. Everyone else rolls from the basic pool on first join. **Ember** is
  the only heritage in it so far, so everyone else is an Ember. Heritages can be switched with a command (see Commands).
- **Abilities.** One ability key (G by default). A heritage's ability is one of:
  - **Instant**: the key runs it once, then it cools down.
  - **Held**: it runs for as long as the key is held; a tap runs it for a moment.
  - **Stacking**: the key adds a stack of a buff, up to a maximum; stacks decay over time.
  - **Awakening**: the key toggles it. While awakened a vertical hotbar on the right edge shows one
    slot per skill, the scroll wheel or number keys pick the slot, and clicks combined with movement (crouching,
    midair, holding jump and so on) fire the selected skill. Skills can fire on tap, repeat while
    held, or charge and fire on release. A click that the selected skill has no binding for still
    does its normal thing.

### Ember

- **Fire Breath.** Hold the ability key to breathe a stream of fire. With only the spark it reaches 3 blocks, does
  half a heart twice a second and lights nothing. It does not work under water.
- **Eating fuel.** Hold right click to eat anything a furnace can burn, other mods' fuel included. A block is placed as
  usual when looking at one, and eaten when looking away. An item with a right click of its own keeps it (a bow
  with arrows shoots); a fishing rod or wooden spear is eaten while crouching.
- **Flame gauge.** On the right side of the screen. It shows a spark, or how much longer the fuel burns. Each item burns as
  long as in a furnace, and more of them add up without a limit. Breathing fire uses it up twice as fast. Dying puts it out.
- **Ignited** (while there is fuel):
  - Hunger and saturation stay full.
  - Mining is 20% faster, hits do 3 more damage (1.5 hearts) and jumps are about half a block higher. These are
    attributes, not potion effects.
  - The breath reaches 6 blocks, does a heart twice a second and sets what it hits on fire.
  - It lights every block that flint and steel or a fire charge can light, also from other mods. Breathing through a portal frame is
    enough. It leaves no loose fire behind.
  - Furnaces, smokers, blast furnaces and Create's blaze burners burn for as long as the Ember still does at that moment.
    This does not cost the Ember fuel.
- **Soul Ember.** Staying ignited in a soul sand valley for 2 minutes and 40 seconds in one go evolves an Ember. Leaving the
  biome, running out of fuel or dying starts it over; the gauge turns blue from the bottom as it goes. A Soul Ember
  stays one, also after dying or a while as another heritage.
  - Fuel lasts twice as long, including what was still burning.
  - Fire Breath does twice the damage: a heart twice a second with the spark, two while ignited. Hits do 6 more
    damage (3 hearts) while ignited.
  - The flame and the gauge are blue.

### Kindling and The Hearth

- **Artifact slot.** A Kindling equips one artifact in a slot above the offhand slot in the
  inventory. It works like any other slot, holds one item, and drops on death (unless `keepInventory` is on).
- **Awakening.** The ability key activates the artifact. The side hotbar then shows the artifact, and
  its abilities fire with clicks. It never goes in the player's hand.
- **Attunement.** Using an artifact's abilities attunes the player to it, by default over 25 hours of
  use. Each use counts for the next 10 seconds; standing around awakened counts for nothing.
- **The Hearth.** Attuning to an artifact evolves the Kindling. They keep the attuned artifact's power
  without the item, in a side hotbar slot drawn apart from the rest, and can equip three others. While
  awakened, the number keys and scrolling pick the equipped slots, and the swap-offhand key selects
  and deselects the attuned one. The attuned artifact's passives always work; an equipped artifact's only while awakened with its slot selected.
- **Resetting.** "Reset attunement" on the heritage panel gives up the attunement (after asking) and makes them
  a Kindling again. Progress on other artifacts is kept, and does not grow while they are The Hearth.

### Artifacts

- **World Heart.** The most powerful one. Place a dragon egg on top of an active beacon, which turns the
  beam black, then have any lightning strike within 5 blocks of the egg. The egg becomes the World
  Heart; the beacon stays. While it is awakened and its slot is selected:
  - Hold right click: a cube appears right in front of you, follows where you look and grows, from 3 up to 48
    blocks wide. Time stands still inside: blocks, mobs, machines, animations, particles, sounds.
  - Let go: the cube stays there, frozen. A pale copy of it follows your view, and the scroll wheel pushes it
    away (up to 128 blocks) or pulls it closer. The copy only shows where things will end up.
  - Left click: everything in the two places trades places, both cubes go away and time goes on.
  - Letting go of right click within 5 ticks cancels. So does left clicking right away, since the copy starts on
    top of the cube. Holding right click again replaces the cube. A cube stays when you select something else.
  - Arrows, fireballs and other shots hang in the air inside, also ones that fly in from outside. They move along and
    fly on afterwards.
  - Everything keeps its contents and data. Every block moves, bedrock and portals too, so a hole can open into
    the void. A nether portal stays lit if its whole frame moves along.
  - It also freezes [Create Fly](https://modrinth.com/mod/create-fly)'s contraptions and trains and Sable's physics
    structures. One that is wholly inside (with its bearing, or its track) moves as it is and runs on over there. A
    physics structure that is only partly inside is cut: the piece in the cube arrives as a physics structure of its
    own. From a contraption or train, the swap takes just the blocks in the cube, turned to the closest right angle.
    A train's wheels come last. Both mods are optional.

  Its passive: hunger and saturation stay at their maximum, and you can still eat without being hungry.
  Right click always makes a cube while the World Heart is selected, so eating takes being attuned and not having it selected.

## Config

`config/hearth_and_heritage.json`, created on first start:

```json
{
  "attunementHours": 25.0
}
```

## Commands

These need admin permission, or cheats in singleplayer.

- `/hearth_and_heritage heritage <heritage> [players]` switches players to a heritage, yourself if you name nobody:
  `/hearth_and_heritage heritage ember`. It lasts through dying and rejoining. Only g1ee_ can
  change g1ee_'s heritage: not an admin, the console or a command block. g1ee_ needs no admin permission for that. Equipped artifacts go back to the inventory; attunement
  and an Ember's fuel wait until the player switches back.
- `/hearth_and_heritage reload` re-reads the config.

## Adding content

```java
// An ability (register on both sides, during mod initialization):
Abilities.register(id("dash"), new InstantAbility(40, player -> { /* ... */ return true; }));

// One that runs while the key is held extends HeldAbility: start, tick and stop. See FireBreath.

// A heritage that uses it:
Heritages.registerBasic(new Heritage(id("windborn"), Optional.of(id("dash"))));
```

Awakening skills declare their inputs from shared pieces:

```java
new AwakeningSkill(id("slam"), () -> new ItemStack(Items.MACE), 60, List.of(
        InputBinding.on(InputButton.ATTACK).when(InputConditions.MIDAIR, InputConditions.SNEAKING).tap(use -> slam(use.player())),
        InputBinding.on(InputButton.USE).charge(10, 60, use -> shockwave(use.player(), use.chargeFraction()))));
```

An artifact for Kindling is an item, its abilities (each can have its own cooldown), its passives and
how long it takes to attune compared to the configured time:

```java
Artifacts.register(Artifact.of(id("some_artifact"), Items.SOME_ITEM, List.of(
        InputBinding.on(InputButton.ATTACK).cooldown(id("some_artifact/first"), 20).tap(use -> first(use.player())),
        InputBinding.on(InputButton.USE).when(InputConditions.SNEAKING).tap(use -> second(use.player()))),
        List.of(somePassive), 1.0));
```

New conditions are added once in `InputConditions` and reused by every skill. See
`src/gametest/.../TestContent.java` for one working example of each ability kind.

## Building and testing

```sh
./gradlew build          # mod jar in build/libs
./gradlew runGameTest        # server GameTests (heritages, abilities, awakenings, inputs)
./gradlew runClientGameTest  # real client: ability key, awakening hotbar, clicks, inventory panel (takes screenshots)
./gradlew runClient          # dev client
```

CI runs all of them on every push and keeps the client screenshots as a build artifact.

Every merge to `main` also puts a jar on the [releases page](https://github.com/g1e-e/hearth-and-heritage/releases),
numbered with the version in `gradle.properties` plus a build number. Raise that version by hand for a bigger update.

`./gradlew runClientGameTest -PwithCreate` adds Create Fly and the tests for its contraptions and trains.
`-PsableJar=<path to a Sable jar>` does the same for Sable. CI does not run that one: there is no official Sable for this
Minecraft version, so it was tested with an unofficial port. Only `compat/` and the `mixin/create/` and `mixin/sable/`
packages refer to these mods.

## License

All Rights Reserved.
