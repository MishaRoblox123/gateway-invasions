# Gateway Invasions

A [NeoForge 1.21.1](https://neoforged.net/) addon for [Gateways to Eternity](https://www.curseforge.com/minecraft/mc-mods/gateways-to-eternity)
(by Shadows_of_Fire) that periodically opens Gateway portals near players, driven entirely by a TOML config.

## How it works

1. **Day counting** – `InvasionScheduler` counts full in-game days each online player experiences.
   After `daysBetweenPortals` (default 3) days, a portal is scheduled for that player.
2. **Player merging** – `PlayerClusterer` groups all online players with single-link clustering:
   players within `mergePortalRadius` (default 100) blocks of each other share **one** portal,
   opened roughly at the group centroid. Counters of the whole group are reset.
3. **Safe placement** – `PortalPlacer` tries up to 25 random spots `portalDistanceMin..portalDistanceMax`
   (default 20..40) from the group centroid: the portal rests on the first block with collision
   (slabs, stairs, carpets and snow layers count as valid ground; grass, flowers and fluids are
   skipped), no fluids, 3 blocks of vertical clearance, inside the world border. If no safe spot
   exists, the portal opens **in the air** 3 blocks above the terrain at the centroid, standing on
   a temporary 8x8 dirt platform that evaporates when the portal ends.
4. **Warnings & opening** – chat warning `warningMinutes` (default 5) before opening, a reminder one
   minute before, then `GatewaySpawner` opens the portal exactly like GTE's own Gate Pearl:
   `GatewayRegistry` → `DynamicHolder<Gateway>` → `createEntity()` → spacing/collision checks →
   `addFreshEntity()` + `onGateCreated()`.
5. **Difficulty tiers** – every player also has a never-reset *total survived days* counter.
   It selects the difficulty tier of the portal (the highest tier of the group wins):
   - **Tier 1** (days 1–33): zombie, skeleton, spider, zombie villager → gateways `dynamic_tier1` / `invasion_basic`
   - **Tier 2** (days 34–66): witch, creeper, zombie (no pillagers) → gateways `dynamic_tier2` / `invasion_normal`
   - **Tier 3** (days 67+): enderman, ravager, endermite → gateways `dynamic_tier3` / `invasion_elite`

   All mob pools and thresholds are configurable; all mobs are vanilla Overworld spawns and all
   gateways are `gateways:normal` (an Endless Gateway can never be selected).
6. **End of invasions** – at `difficulty.endDay` (default 99) total survived days portals stop
   opening for that player entirely, with a warning `endWarningDays` (default 5) days earlier.
7. **Waves & rewards** – each generated gateway has `waves.count` waves; every wave mixes two
   weighted-random mob types from the tier's pool. Wave mobs keep their vanilla HP (the
   `hpMultiplier` config is currently ignored). Armor is applied by the mod code: the helmet
   is the only guaranteed piece, other slots roll chances per tier (tier 1: leather 60 % /
   chain 40 % of ~35 % rolls; tier 2: chain 45 % / iron 45 % / diamond 10 % of ~40 % rolls;
   tier 3 keeps its gear set plus a 10 % chance of one diamond piece). Zombies spawn unarmed
   (10 % chance of a shovel or, half of those, a tier sword), and every wave mob glows for
   the whole invasion, falls damage-free and always knows where the players are.
   Completion rewards are rolled from the `rewards` slots.
8. **Rift Stabilizer** – a craftable block (nether star in the center, a netherite ingot on top, 7 diamonds around it; functional blocks tab)
   that globally prevents new portals from generating: level I seals tier-1 rifts, level II tiers 1-2,
   level III all tiers. Right-click with a diamond block upgrades I to II, a netherite block upgrades
   II to III (wrong items are not consumed). The level is stored in the block entity NBT, survives
   restarts and is removed when the block is broken. The spawner-like block glows red and constantly
   emits rising red dust particles (more at higher levels); upgrades play a flash, a particle ring and
   the beacon activation sound. Blocked generation prints "The Rift Stabilizer sealed a tier N rift!"
   to the portal's players and everyone nearby.
9. **UX** – boss bar with wave progress (GTE's own, toggled via `enableBossBar`), opening sound/particles
   (`GateEvent.Opened`), completion/failure chat (`GateEvent.Completed` / `GateEvent.Failed`), a vertical
   particle marker above open portals and coordinate chat reminders while nobody is nearby.

All state (day counters, scheduled portals, open portal markers) is stored in world `SavedData` and
survives server restarts.

## Commands (permission level 2)

- `/gatewayinvasions status` – day counters and scheduled portals,
- `/gatewayinvasions spawn` – open portals for every online player right away (players within
  `mergePortalRadius` share one portal); the difficulty tier is rolled from play time.
- `/gatewayinvasions spawn basic|normal|hard` – same, with an explicit difficulty (tier 1/2/3).

## Building

```bash
gradle build
```

Requires JDK 21. The build resolves `dev.shadowsoffire:GatewaysToEternity:1.21.1-5.1.0` (and Placebo
transitively) from `https://maven.shadowsoffire.dev/releases`; a cursemaven fallback is included as a
comment in `build.gradle`.

## Configuration

`config/gatewayinvasions-server.toml` (server) and `config/gatewayinvasions-client.toml` (client).

### Server

| Key | Default | Description |
| --- | ------- | ----------- |
| `daysBetweenPortals` | `3` | In-game days per player between portals |
| `placement.portalDistanceMin/Max` | `20` / `40` | Portal distance from the player/group centroid |
| `placement.mergePortalRadius` | `100` | Players closer than this share one portal |
| `difficulty.tier1EndDay` / `tier2EndDay` | `33` / `66` | Day thresholds of the mob tiers |
| `difficulty.endDay` | `99` | Total survived day after which portals stop opening |
| `difficulty.endWarningDays` | `5` | Days before `endDay` of the "invasions ending" warning |
| `ux.warningMinutes` | `5` | Lead time of the chat warning |
| `ux.markerIntervalSeconds` | `30` | Marker particle interval |
| `ux.markerReminderMinutes` | `5` | Chat reminder interval while nobody is near |
| `ux.enableBossBar` | `true` | Boss bar with wave progress |
| `ux.enableParticles` / `enableSound` / `enableChat` | `true` | FX toggles |
| `waves.count` | `4` | Number of waves in each generated gateway |
| `waves.maxWaveTime` / `setupTime` | `900` / `100` | Wave timers (ticks) |
| `waves.size` | `1` | Portal size (0 SMALL, 1 MEDIUM, 2 LARGE) |
| `waves.tier1/2/3.slotN.mobId` / `count` / `equipmentLevel` / `weight` / `hpMultiplier` | see file | Wave entries per tier; each wave picks one entry weighted by `weight` (0 = disabled). `equipmentLevel`: 0 none, 1 leather, 2 iron, 3 diamond, 4 netherite (GTE gear sets) |
| `rewards.count` + `rewards.slotN.itemId` / `chance` / `minCount` / `maxCount` | see file | Completion rewards rolled per gateway generation |

### Client

- `proximityAlert` (true) + `proximityAlertRange` (48) – soft bell while a Gateway is nearby.

## Project structure

```
src/main/java/net/gatewayinvasions/
├── GatewayInvasions.java            # @Mod entry point, config + handler registration
├── client/PortalProximityAlert.java # client-side proximity alert
├── command/InvasionCommand.java     # /gatewayinvasions status|spawn
├── config/Config.java               # TOML config (client + server, wave/reward slots)
├── core/
│   ├── ActivePortal.java            # record: tracked open portal
│   ├── PendingPortal.java           # record: scheduled portal
│   ├── InvasionWorldData.java       # SavedData (days, pending, active) - survives restarts
│   ├── InvasionScheduler.java       # server ticks: days, grouping, warnings, opening
│   ├── PlayerClusterer.java         # single-link clustering by mergePortalRadius
│   ├── PortalPlacer.java            # safe-spot search (surface, fluids, clearance)
│   ├── GatewaySpawner.java          # spawns the portal via GTE's public API
│   ├── PortalMarker.java            # particle column + coordinate reminders
│   └── DynamicGatewayDatapack.java  # config -> generated gateway JSON (world datapack)
└── event/GateEventHandler.java      # GateEvent.Opened/Completed/Failed -> UX

src/main/resources/
├── META-INF/neoforge.mods.toml
├── assets/gatewayinvasions/lang/{en_us,ru_ru}.json
└── data/gatewayinvasions/gateways/{invasion_basic,invasion_elite}.json
```

## Notes

- The generated datapack is validated with `Gateway.CODEC` before being written; if config waves are
  invalid the addon falls back to the shipped `invasion_basic` definition.
- The dynamic gateway picks its mobs at generation time (server start / config reload); run
  `/reload` after editing the config to re-roll the wave composition immediately.
- The HP multiplier uses GTE's `gateways:attribute` wave modifier (constant mode:
  `attribute`/`operation`/`value` on `minecraft:generic.max_health`); the gear levels map onto the
  gear sets shipped by GTE 1.21.1 (`gateways:chain_with_bow`, `gold_with_axe`, `iron`,
  `iron_with_diamond`). If you use a different GTE build, verify these ids against its `schema/`
  and `data/gateways/gear_sets/` folders.
