# Hearth & Heritage

A Fabric mod for Minecraft 26.1.2. Every player carries a **heritage**: a lineage with a tier and,
eventually, its own ability on the ability key.

- **Mod ID:** `hearth_and_heritage`
- **Loader:** Fabric (Loader 0.20.1, Fabric API 0.155.5+26.1.2)
- **Java:** 25

## What is in it

- **Heritages.** Each player holds at most one. Operators hold **Operator** (Ascended) and can pick
  any other heritage from the heritage panel in the inventory. **Artifice** is unique and goes to the
  players listed in the config. Everyone else rolls from the basic pool on first join, which is
  empty for now.
- **Abilities.** One ability key (G by default). A heritage's ability is one of:
  - **Instant**: the key runs it once, then it cools down.
  - **Stacking**: the key adds a stack of a buff, up to a maximum; stacks decay over time.
  - **Awakening**: the key toggles it. While awakened a vertical hotbar on the right edge shows one
    slot per skill, the scroll wheel picks the slot, and clicks combined with movement (crouching,
    midair, holding jump and so on) fire the selected skill. Skills can fire on tap, repeat while
    held, or charge and fire on release. A click that the selected skill has no binding for still
    does its normal thing.

No heritage has abilities yet; the system is ready for them.

## Config

`config/hearth_and_heritage.json`, created on first start:

```json
{
  "artificeOwners": ["0aee8800-bc21-4eea-81f5-f188daf537ef"]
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
