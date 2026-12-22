# ClusterLOD

Client-only block-entity render optimization mod for **Minecraft 1.21.1 / NeoForge 21.1.x**.
The mod does not send packets, modify server logic, or change block-entity data.

- **Working:** Gate (distance/screen-space/budget), Light cache, Atlas/report,
  `light/medium/high/ultra` profiles, Spark analyzer.
- **Not implemented yet:** mesh cache, animation LOD, item cache (config foundation only).
- **Compatibility:** Sodium 0.8.13 and RenderPulse 3.1.4. When RenderPulse is present,
  the light cache automatically yields to RenderPulse's `LightColorCache`; Gate still works.

## Results on the ATM10 instance

Test instance: `All the Mods 10 - ATM10-2` — Minecraft 1.21.1, NeoForge 21.1.268,
522 mods.

### Latest report — `ultra` profile

Measured config: `mode=ALL`, `D1=1`, `D2=1`, `budget=1`, `blacklist=[]`,
light cache `65536 / 24000t`.

| Metric | Value |
| --- | ---: |
| Frames | 972 |
| BE candidates | 939,626 |
| Skipped | 936,710 (**99.69%**) |
| Rendered | 2,916 (**3 BE/frame**) |
| Gated BER time | 13,655,900 ns (**0.014 ms/frame**) |
| Light cache | 0 hit / 0 miss |

Compared with the previous D2=32 report (`1.11 ms/frame`), gated BER time dropped
about **79x** to `0.014 ms/frame`. Light cache recorded 0 hit / 0 miss because nearly
all BEs were skipped before rendering.

**Top skipped types**

| Renderer | Seen | Skipped |
| --- | ---: | ---: |
| `CableBusTESR` | 199,260 | 199,260 |
| `RenderUniversalCable` | 91,368 | 91,368 |
| `FeederBlockEntityRenderer` | 58,320 | 58,320 |
| `SacrificialBowlRenderer` | 47,628 | 47,628 |
| `FakeBlockRenderer` | 43,740 | 43,740 |
| `RenderPressurizedTube` | 38,371 | 38,371 |
| `RenderMechanicalPipe` | 36,175 | 36,175 |
| `SkullBlockRenderer` | 34,992 | 34,992 |

**Remaining rendered types**

| Renderer | Seen | Rendered | Total time | p95 |
| --- | ---: | ---: | ---: | ---: |
| `ExperienceHolderBER` | 1,944 | 972 | 10.317 ms | 15.7 µs |
| `TFChestRenderer` | 8,748 | 972 | 2.250 ms | 3.5 µs |
| `RenderTileFusionCraftingCore` | 972 | 972 | 1.089 ms | 1.7 µs |

### Spark A/B

Disabled capture `q8Uo3MqMnh` vs enabled D2=32 `YMkrNdFZiC`
(note: entity count differs, 463 vs 462, so small deltas are noisy):

| Metric | Disabled | D2=32 | Delta |
| --- | ---: | ---: | ---: |
| `BlockEntityRenderDispatcher.setupAndRender` | 11,180 ms | 10,576 ms | **-604 ms (-5.40%)** |
| `SodiumWorldRenderer.renderGlobalBlockEntities` | 6,064 ms | 3,756 ms | **-2,308 ms (-38.06%)** |
| `SodiumWorldRenderer.renderBlockEntities` | 13,164 ms | 12,388 ms | -776 ms (-5.89%) |

D2=96 capture `5aRSHwahBW` vs D2=32 `YMkrNdFZiC`:

| Metric | D2=96 | D2=32 | Delta |
| --- | ---: | ---: | ---: |
| `BlockEntityRenderDispatcher.setupAndRender` | 10,828 ms | 10,576 ms | -252 ms (-2.33%) |
| `SodiumWorldRenderer.renderGlobalBlockEntities` | 5,720 ms | 3,756 ms | **-1,964 ms (-34.34%)** |
| `SodiumWorldRenderer.renderBlockEntities` | 12,804 ms | 12,388 ms | -416 ms (-3.25%) |
| Report BER time | 1.52 ms/frame | 1.11 ms/frame | -0.41 ms/frame |

ClusterLOD overhead in the D2=32 capture: `BlockEntityGate.evaluate` 44 ms inclusive
(16 ms self), `ConfigManager.resolvePolicy` 16 ms inclusive (8 ms self), wrapper self
80 ms out of the 30,000 ms render-thread total.

**User-measured result in the ATM10 scene:** about **2.5x FPS** after switching to `ultra`.

## Installation

Copy the jar into the instance's `mods` directory:

```text
build\libs\clusterlod-1.0.0.jar
```

The first run creates `config\clusterlod.json` automatically. No extra configuration
is required.

## Build & Release

```powershell
.\gradlew.bat build --console=plain
```

Jar: `build\libs\clusterlod-1.0.0.jar`

Push a `v*` tag to have GitHub Actions build and create a Release with the jar:

```powershell
git tag v1.0.0
git push origin v1.0.0
```

Workflow: `.github/workflows/release.yml`

## Quick start

### Profiles

```text
/clusterlod profile light
/clusterlod profile medium
/clusterlod profile high
/clusterlod profile ultra
```

| Profile | Gate | D1/D2 | Screen px | Budget | Blacklist | Light cache |
| --- | --- | --- | ---: | ---: | --- | --- |
| `light` | `WHITELIST` | 24 / 96 | 0 | 0 | vanilla | 16384 / 100t |
| `medium` | `WHITELIST` | 16 / 64 | 2 | 0 | vanilla | 32768 / 400t |
| `high` | `ALL` | 8 / 32 | 8 | 2 | vanilla | 32768 / 1200t |
| `ultra` | `ALL` | 1 / 1 | 0 | 1 | empty | 65536 / 24000t |

`/clusterlod profile` without arguments prints usage and the current gate.

### In-game commands

| Command | Description |
| --- | --- |
| `/clusterlod status` | Mod, gate, light cache, type/adapter counts |
| `/clusterlod report` | Atlas table: BE/frame, ms/frame, skip %, light hit %, avg/p95, histogram |
| `/clusterlod reset` | Reset Atlas and light-cache statistics |
| `/clusterlod reload` | Reload `config/clusterlod.json`, apply capacity, clear caches |
| `/clusterlod profile <light\|medium\|high\|ultra>` | Apply preset, save config, clear policy cache |
| `/clusterlod dump` | Write `config/clusterlod-report.json` with config + Atlas + light stats |

### Key config

`config/clusterlod.json`:

- `gate.mode`: `WHITELIST` or `ALL`.
- `gate.fullDistance` (D1): render full below this distance.
- `gate.skipDistance` (D2): skip above this distance.
- `gate.minScreenPixels`: skip BEs smaller than this screen-space threshold.
- `gate.defaultBudget`: cap rendered BEs per frame per type (`0` = unlimited).
- `gate.respectOffScreen`: protect off-screen BEs in `ALL` mode.
- `types[]`: per-type overrides with `enabled`, `gateMode`
  (`INHERIT`, `ALWAYS_FULL`, `FORCE_SKIP`, `GATE`), `fullDistance`, `skipDistance`, `budget`.
- `lightCache.enabled`, `capacity`, `ttlTicks`.
- `mesh`, `animation`, `item`: currently have no render effect.

## Benchmark

### Measure in the ATM10 instance

1. Select a profile and reset statistics:

```text
/clusterlod profile ultra
/clusterlod reset
```

2. Play for about 30 seconds in the test scene, then run:

```text
/clusterlod report
/clusterlod dump
```

3. Capture Spark while testing:

```text
/sparkc profiler --timeout 30
```

4. Compare two captures with the bundled script:

```powershell
node tools\spark-analyze.mjs q8Uo3MqMnh YMkrNdFZiC
node tools\spark-analyze.mjs 5aRSHwahBW YMkrNdFZiC
```

The script accepts spark codes, URLs, or `.sparkprofile` files, caches profiles in
`%TEMP%\clusterlod-spark`, and requires no `npm install`. Add `--out result.json`,
`--top 20`, or `--refresh` as needed.

### Synthetic benchmark

```powershell
.\gradlew.bat benchmark --console=plain
```

Results are written to `build\benchmark\clusterlod-benchmark.json`:

```text
ClusterLOD benchmark | gate=2.17 ns/op (461.0 Mops/s) | light hit=98.53% | cached=3.77 ns/op | uncached=7.73 ns/op | speedup=2.05x | synthetic skip=25.6%
Synthetic base (1123 BEs): full=21 lod=814 skip=288 | gate=4.64 ns/BE
```

Use the synthetic benchmark for micro-regression checks; the authoritative numbers
come from the report + Spark in the ATM10 instance.

## Known limitations

- No mesh cache, animation LOD, or item cache yet.
- `LOD` currently still renders full because `lodFallbackFull=true`; only `SKIP` skips rendering.
- Spark CPU profile is not a substitute for GPU/frame-time measurement; also check
  F3/GPU overlay when evaluating overall FPS.
- Scenes with many moving entities can skew A/B results; keep the same camera, view
  direction, and time, and repeat each run 3 times.
