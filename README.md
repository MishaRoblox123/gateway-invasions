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
   (default 20..40) from the group centroid: solid surface, no fluids, 3 blocks of vertical clearance,
   inside the world border.
4. **Warnings & opening** – chat warning `warningMinutes` (default 5) before opening, a reminder one
   minute before, then `GatewaySpawner` opens the portal exactly like GTE's own Gate Pearl:
   `GatewayRegistry` → `DynamicHolder<Gateway>` → `createEntity()` → spacing/collision checks →
   `addFreshEntity()` + `onGateCreated()`.
5. **Waves & rewards** – the portal uses a weighted-random Gateway definition from `pool.gateways`:
   - `gatewayinvasions:dynamic` – generated from the config waves/rewards (written as a world datapack,
     applied on `/reload` or restart),
   - `gatewayinvasions:invasion_basic` / `gatewayinvasions:invasion_elite` – shipped defaults,
   - any third-party Gateway id (`<gateway_id>;<weight>`).
6. **UX** – boss bar with wave progress (GTE's own, toggled via `enableBossBar`), opening sound/particles
   (`GateEvent.Opened`), completion/failure chat (`GateEvent.Completed` / `GateEvent.Failed`), a vertical
   particle marker above open portals and coordinate chat reminders while nobody is nearby.

All state (day counters, scheduled portals, open portal markers) is stored in world `SavedData` and
survives server restarts.

## Commands (permission level 2)

- `/gatewayinvasions status` – day counters and scheduled portals,
- `/gatewayinvasions spawn` – open a portal right now (testing).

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
| `ux.warningMinutes` | `5` | Lead time of the chat warning |
| `ux.markerIntervalSeconds` | `30` | Marker particle interval |
| `ux.markerReminderMinutes` | `5` | Chat reminder interval while nobody is near |
| `ux.enableBossBar` | `true` | Boss bar with wave progress |
| `ux.enableParticles` / `enableSound` / `enableChat` | `true` | FX toggles |
| `waves.count` | `4` | Number of waves in the dynamic gateway |
| `waves.maxWaveTime` / `setupTime` | `900` / `100` | Wave timers (ticks) |
| `waves.size` | `1` | Portal size (0 SMALL, 1 MEDIUM, 2 LARGE) |
| `waves.slotN.mobId` / `count` / `equipmentLevel` / `weight` / `hpMultiplier` | see file | Wave entries; each wave picks one entry weighted by `weight` (0 = disabled). `equipmentLevel`: 0 none, 1 leather, 2 iron, 3 diamond, 4 netherite (GTE gear sets) |
| `rewards.count` + `rewards.slotN.itemId` / `chance` / `minCount` / `maxCount` | see file | Completion rewards rolled per gateway generation |
| `pool.gateways` | list | Weighted Gateway selection pool (`<gateway_id>;<weight>`) |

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
- The HP multiplier uses GTE's `gateways:attribute` wave modifier with
  `add_multiplied_total` on `minecraft:generic.max_health`; the gear levels map onto GTE gear sets
  (`gateways:leather/iron/diamond/netherite`). If you use a different GTE build, verify these ids
  against its `schema/` folder.
