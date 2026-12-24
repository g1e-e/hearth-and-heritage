# Hearth & Heritage

A Fabric mod for Minecraft 26.1.2. Every player carries a **heritage**: a lineage with a tier and,
eventually, its own ability on the ability key.

- **Mod ID:** `hearth_and_heritage`
- **Loader:** Fabric (Loader 0.20.1, Fabric API 0.155.5+26.1.2)
- **Java:** 25

## What is in it

- **Heritages.** Each player holds at most one. Operators hold **Operator** (Ascended) and can pick
  any other heritage from the heritage panel in the inventory. **Artifice** is unique and goes to the
  players listed in the config. **Kindling** is unique and only ever g1ee_'s (see below). Everyone else rolls from the basic pool on first join, which is
  empty for now.
- **Abilities.** One ability key (G by default). A heritage's ability is one of:
  - **Instant**: the key runs it once, then it cools down.
  - **Stacking**: the key adds a stack of a buff, up to a maximum; stacks decay over time.
  - **Awakening**: the key toggles it. While awakened a vertical hotbar on the right edge shows one
    slot per skill, the scroll wheel or number keys pick the slot, and clicks combined with movement (crouching,
    midair, holding jump and so on) fire the selected skill. Skills can fire on tap, repeat while
    held, or charge and fire on release. A click that the selected skill has no binding for still
    does its normal thing.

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
  Heart; the beacon stays.
  - **Grab** (hold left click). Puts a center of gravity on the ground you look at, up to 64 blocks away, which
    then follows your aim. Wherever it goes, it drags the blocks around it to itself, and what gathers along its
    path is the new terrain. It also moves outward by itself, exponentially faster: under a block in the first second, about 3 after two, 20 after three, and 128 blocks from you,
    where it stops, after four. Let go to leave the terrain as it is.
  - Scroll while holding to change how far it pulls, from 2 to 32 blocks. It starts at 8.
  - Terrain moving faster than 10 blocks per second hurts and throws whatever it hits. Slower, it only pushes.
  - Kept slow, it piles up a hill. Dragged along the ground it keeps finding more, and leaves a wall. Shot out
    through the air it lives off what it gathered, and draws that out into a spike that ends in a point.
  - You see the blocks fly from the ground to their new place, which trails up to about half a second behind.
    Past 6000 in the air at once, further ones just appear.
  - Every block comes from the ground it passes; none are created or lost. Terrain from earlier grabs stays where
    it is, unless that terrain is what you grab.
  - Everything moves except bedrock (and the inside of portals): builds, trees, chests and all. The block tag
    `hearth_and_heritage:world_heart_immovable` lists what stays. The patch right under your own feet is left alone.
  - Blocks keep their contents, data and state: chest and furnace items, sign text, a cauldron's water level.
    Torches, signs, anvils and the like are put on the outside of the new terrain when you let go. Whatever finds
    no place there drops as an item, and so do doors, beds and tall flowers.
  - Sand, gravel and concrete powder are pressed into sandstone, andesite and concrete so they hold.
  - With [Create Fly](https://modrinth.com/mod/create-fly) it also pulls blocks off moving contraptions and
    trains, with what is in them. What it leaves behind keeps moving. Tanks and vaults come off whole. A train's
    wheels come last, once nothing else is left of the train. Curved tracks drop as items, and a carriage halfway
    through a portal is left alone.
  - With Sable it also pulls blocks off physics structures. There is no official Sable for this Minecraft
    version; this was tested with an unofficial port of Sable 2.0.6.

## Config

`config/hearth_and_heritage.json`, created on first start:

```json
{
  "artificeOwners": ["0aee8800-bc21-4eea-81f5-f188daf537ef"],
  "attunementHours": 25.0,
  "worldHeartGrab": {
    "reach": 128.0,
    "launchSeconds": 4.0,
    "acceleration": 1.865,
    "grabRange": 64.0,
    "maxPullRadius": 32.0,
    "safeSpeed": 10.0,
    "damagePerSpeed": 0.25,
    "maxDamage": 40.0,
    "blocksPerTick": 1200
  }
}
```

The grab moves out by `a * (e^(acceleration * t) - 1)` blocks in `t` seconds, reaching `reach` at
`launchSeconds`. A higher `acceleration` means a slower start and a more sudden launch. It also stops where the
simulation distance ends, so 128 blocks needs a simulation distance of at least 9 chunks.

Reload it in game with `/hearth_and_heritage reload` (admin permission).

## Adding content

```java
// An ability (register on both sides, during mod initialization):
Abilities.register(id("dash"), new InstantAbility(40, player -> { /* ... */ return true; }));

// A heritage that uses it:
Heritages.registerBasic(new Heritage(id("windborn"), false, Optional.of(id("dash"))));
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

For something that runs from press to release, bind a `HeldAction` with `.channel(...)`; the scroll wheel goes to
it while it is held. The World Heart's grab (`worldheart/GrabServer`) is one.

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

`./gradlew runClientGameTest -PwithCreate` runs the client tests with Create Fly installed, and adds the ones for
its contraptions and trains. `-PsableJar=<path to a Sable jar>` does the same for Sable, which CI does not run. Create Fly and Sable are optional: only `compat/` and the `mixin/create/` packages refer to them.

## License

All Rights Reserved.
