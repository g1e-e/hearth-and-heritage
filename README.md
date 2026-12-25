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
  - **Grab** (hold left click). Controls a center of gravity that drags the blocks around it to itself and carries
    them along as one mass, resting on whatever you look at.
  - It goes where you look, up to 80 blocks away. The ray starts at your first-person camera, also with another
    pose or scale, and only lands on what you could bump into, so it goes through open trapdoors and the gaps of
    slabs and stairs. It also goes through every block this grab has moved, and treats ground it has just dug up as
    still being there, so the center does not sink into its own hole.
  - Look at nothing, or at something further away, and it moves away from you at 20 blocks per second, up to 80.
  - Crouch and it comes towards you at 20 blocks per second, whatever you look at.
  - It holds at most 6 blocks times the radius squared: 24 at radius 2, 384 at 8, 1536 at 16 and 6144 at 32. Past
    that the blocks it has had the longest fall off and settle on the ground. Held still, it stops picking up once
    it is full.
  - Let go and the held blocks stay where they are.
  - Scroll while holding to change the radius, from 2 to 32 blocks. It starts at 8.
  - Terrain moving faster than 10 blocks per second hurts and throws whatever it hits. Slower, it only pushes.
  - You see the blocks fly from the ground to their new place, which trails up to about half a second behind.
    Past 6000 in the air at once, further ones just appear.
  - No blocks are created or lost.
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
    "maxRange": 80.0,
    "pushSpeed": 20.0,
    "pullSpeed": 20.0,
    "followSpeed": 160.0,
    "maxPullRadius": 32.0,
    "blocksPerRadiusSquared": 6.0,
    "safeSpeed": 10.0,
    "damagePerSpeed": 0.25,
    "maxDamage": 40.0,
    "blocksPerTick": 1200
  }
}
```

Speeds are in blocks per second: `pushSpeed` for moving away, `pullSpeed` for coming closer while crouching, and
`followSpeed` for how fast it can follow your look. The most blocks it holds is `blocksPerRadiusSquared` times the
radius squared. It also stops where the simulation distance ends, so 80 blocks needs one of at least 6 chunks.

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
