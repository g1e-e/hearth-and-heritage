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
  Heart; the beacon stays. It can be equipped, but has no abilities yet.

## Config

`config/hearth_and_heritage.json`, created on first start:

```json
{
  "artificeOwners": ["0aee8800-bc21-4eea-81f5-f188daf537ef"],
  "attunementHours": 25.0
}
```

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

## License

All Rights Reserved.
