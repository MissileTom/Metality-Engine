# Complementary Unbound on Apple Silicon

**Target** — Launch Minecraft Java 26.4.1 from Modrinth and see the same world, light, shadows, water and sky as the pinned Iris setup. Use native Metal on the Mac. Joining a server must be optional. A visibly wrong frame blocks release even if every shader compiles.

**Status** — Experimental Fabric 26.4.1 port based on [upstream d90e19d](https://github.com/xushiexpresso15/Metality-Engine/commit/d90e19de4c076ed0127b7de63bd256b55c1c5dde). The native client runs the Overworld river fixture. Visual acceptance remains open. See [progress](#progress) and the [effect comparison procedure](PARITY.md#isolating-an-effect).

| Start here | Use it for |
| --- | --- |
| [Engineering sequence](PORT.md) | Reproducible baseline, port, compiler fix, runtime, debugging and tests |
| [Visual acceptance](PARITY.md) | Scene recipes, image and motion comparison, release blockers and evidence form |
| [Delivery and optimisation](DELIVERY.md) | Modrinth, device selection, performance, Neo, rollback and optional server experiments |

## Progress

Checked on 29 December 2026 against build `f4591cd`. 176 Java tests pass and 3 skip because optional shader packs are absent. 5 of 5 native tests and the ABI v2 check pass. "Partial" means there is evidence for part of the requirement. No visual case is accepted yet, so the checklists stay open.

| ID | State | Evidence or gap |
| --- | --- | --- |
| R01 | Partial | Runs on Fabric 26.4.1, Java 25 and Metal 4 on an M3 Pro. A Metal capture is still needed. |
| R02 | Partial | The patched pack builds itself on first start and loads with its four overrides. Relaunch keeps them. |
| R03 | Partial | Compiler tests pass. A full gameplay state sweep remains. |
| R04 | Partial | 34 passes load at Normal with no failures. Per-dimension pass manifests remain. |
| R05 | Open | About 90 stills of one long evening scene, a mob line-up, rain, storm and all three dimensions look the same as Iris by eye. Most were filmed once. Known differences are listed below. |
| R06 | Partial | Every companion mod switches on and off like on Iris, one run each. Only a sky from a resource pack differs, listed below. |
| R07 | Partial | The pack installs from an empty folder, restarts, upgrades and goes back. Existing profiles stay byte for byte the same. The import inside the Modrinth App itself is untested. |
| R08 | Partial | Runs offline without a custom server or launcher. |
| R09 | Open | Two packs, Normal and Performance, are chosen by hand. |
| R10 | Partial | An earlier build averaged about 60 FPS against 44 for Iris on one matched route with VSync on. `f4591cd` alone, at 2560x1440 with 12 chunks, VSync off and Low Power Mode on: town 70 FPS on Normal and 80 on Performance, under water 52 and 61, with no frame over 50 ms. Neo hardware is untested. |
| R11 | Open | Two test clients, one on each pack, pass on a private server. No session with real accounts yet. |
| R12 | Open | Not evaluated. |
| R13 | Open | Deferred until local acceptance. |
| R14 | Partial | A missing shader pack, a missing texture and a broken shader program are reported, and the game keeps running. The last good shaders stay on screen until the file is put back. |

### Fixed since `9d9cb0da`

Each was seen in the game beside Iris, in one to three runs.

- Mobs, other players and your own body now cast sun shadows.
- Enchanted items, block breaking cracks, block outlines and item icons draw correctly.
- Hurt mobs flash red and creepers flash white.
- Leaves and plants keep their full shape, and the thin gap round some floor blocks is gone.
- Dirt paths, farmland and slabs beside taller blocks are as bright as on Iris.
- Glass, ice and water no longer flash brown.
- Water has the right brightness beside higher blocks and inside stairs, slabs and chests.
- The corners of the screen no longer darken at night, and Minecraft's blue picture is gone under water. The pack asks for both.
- Every block state has the pack's own number, as on Iris: 37,839 of 37,840 match, and the last is air. Lit lamps, furnaces, candles, glow berries and tall plants now look right.
- Turning no longer removes shadows. Blocks out of view still shade the ground you can see. Before, only the blocks on screen were drawn into the shadow map.
- View bobbing and the tilt when hurt move the land, chests, mobs and lighting together. Before, the lighting tilted alone and the picture warped.
- Leads are whole. End crystals have their white core. Darkness has the right strength.
- Shaders for the Nether and the End are now compiled in the background before the first visit. Quitting takes under a second.

Two test clients joined a private server together, saw and hit each other, shared a chest, used a Nether portal, left and rejoined. Neither crashed and each kept its own settings.

The same two clients then ran for 25 minutes on `f4591cd` with four trips between dimensions: no crash, no failed pass and no slowdown. Memory is not leaking: on a 24 minute flight over new ground everything outside the Java heap stayed level, and the whole game used 4.7 GB against 5.1 GB for Iris on the same flight.

### Known differences and defects

1. Joining the first world freezes the game for about 5 to 10 seconds while the shaders load. The first trip ever to the End froze for about 7 seconds while macOS built its pipelines. Later trips take about 0.1 seconds.
2. The End portal and End gateway draw as flat pink with no stars.
3. Clear glass lacks the faint milky film that Iris gives it.
4. Held metal items lack a sky reflection.
5. Leads and fishing lines cast no shadow.
6. Entering the Nether shows a blue sky for about 0.2 seconds.
7. Dyed text on wall signs is a slightly darker red.
8. Stars sit in different positions.
9. Coloured lighting, which is off by default, is not supported.
10. After all terrain is rebuilt, such as when shaders are switched off, a distant piece of sea floor can be missing until the player walks about ten blocks. Plain Minecraft without this mod does the same, in 5 of 6 rebuilds. It has not been seen with shaders on, in one view and 8 rebuilds.
11. A sky from a resource pack shows only with shaders off. Iris mixes it into the shader sky.
12. The Aggressive preset is only 7 to 8% faster than Performance.

### Next

Play with two real accounts, import the pack in the Modrinth App, measure a real MacBook Neo, then close V01 to V12 with repeated runs.

## Scope and decisions

One pack, one patched version, one set of settings. The original Iris render is the authority. Use Finn's compiler work, scenes and effect coverage as engineering references. Do not stack two lighting pipelines, reproduce a different artistic preset, or substitute a built-in shader when a pass fails. Support for unrelated packs, a replacement launcher, a Windows renderer and a server rewrite are outside this project.

| ID | Requirement | Proof required |
| --- | --- | --- |
| R01 | Fabric 26.4.1 and Java 25, Apple Silicon, native Metal | P1 launch log, device and Metal capture |
| R02 | Load the exact locally patched Unbound pack and persisted settings | P0 hashes and P3 resolved options match |
| R03 | Reproduce Finn's Boolean failure and handle real input values | P2 compiler and gameplay state tests |
| R04 | Every required stage executes with correct inputs and outputs | P3 pass manifest and P4 frame captures |
| R05 | Full visual equivalence including motion and lighting in every dimension | V01–V12 and explicit review |
| R06 | Retain the Mac's actual client features and default distances | P5 mod isolation and V11 |
| R07 | Normal Modrinth launch, simple install and reversibility | D1 clean import, upgrade and rollback |
| R08 | Distant Horizons only for far land the server or player already has, no PC changes, no mandatory custom server or launcher | D1 package inspection and offline test |
| R09 | Auto device choice, manual override, safe unknown-device default | D2 selection tests |
| R10 | M3 Pro first, then Neo with measured limits and repeatable performance | D3 matched runs and real hardware evidence |
| R11 | Play the existing world on native 26.4.1 Pumpkin over Tailscale | P5 authenticated session and V12 |
| R12 | Evaluate Pure Metal improvements after correctness | D3 isolated A/B results |
| R13 | Optional server cache and Quadro work only after local success | D4 go/no-go evidence |
| R14 | No invisible failures, lost settings, leaked data or unsafe updates | P3 diagnostics, V10 failures and D1 release checks |

## Reference inputs

Use dedicated clones of the test profile. Keep the working profile, its existing Finn selection, the old Iris instance and the gaming PC untouched. The test profile had Finn Metal selected at inspection. **Select the patched pack explicitly in the Iris reference clone** and prove it actually ran before recording any images.

| Input | Baseline to reproduce |
| --- | --- |
| Game | Java Edition 26.4.1, protocol 779, Fabric Loader 0.20.1, Fabric API 0.170.1+26.4.1, ARM64 JDK 25 |
| Reference renderer | Iris 1.12.5+mc26.4.1 and Sodium 0.9.4+mc26.4 |
| Shader source | [Complementary Unbound r5.10.1](https://modrinth.com/shader/complementary-unbound/version/6R8q1g3h) with Euphoria Patcher 1.11.8 for r5.10.1 |
| Shader selection | `ComplementaryUnbound_r5.10.1 + EuphoriaPatches_1.11.8`, including its adjacent options file |
| Client settings | Render 12 chunks, simulation 12, entity distance scale 1.0, gamma 0.5, FOV option 1.0, mipmaps 4. Record actual resolution, display scale and all remaining video options for each capture. |
| Other client mods to verify | Skyboxify 3.6.2, Particle Rain 4.0.5, FullBright 1.0.0, YACL 3.9.12 and the exact enabled resource packs. Record toggle states. |
| Older reference | Unbound r5.9.3 + Euphoria 1.10.5 used the same four visual overrides. Keep that install as a historical comparison only. |

### Local identity check

SHA-256 fingerprints from the inspected installation. Keep executable files, packs, worlds, profiles and player data outside Git. Resolve any mismatch by comparing file manifests and versions before accepting a replacement baseline.

```text
1e0f191d15966f70f5369217a61230b2d6b13975921503ff6dd1cd9f7d2759c4  Unbound archive
5915364b03cd92b891e71ecf85c74cdab5b93a4d8794729841ed2c3a7313338c  Euphoria patcher JAR
7eb1e13fa694cc573ce5df5259ed1490606353fbf3e866d4dec5cbfe5e093b8b  patched folder manifest (1024 files)
```

For the folder hash, skip every hidden path component. Sort regular files by relative POSIX path in Unicode code point order. For each, append its lowercase SHA-256 hex digest, two ASCII spaces, relative path and LF. Hash the concatenated UTF-8 bytes. A timestamp in an options file can change, so compare parsed key/value pairs separately. The two version markers below belong to the patcher.

Without Iris installed, the patcher writes one line differently: the `POPULAR` profile in `shaders.properties` gets `COLORED_LIGHTING=0` instead of `192`. The other 1,023 files are identical, and the default settings do not use that profile. A folder built by the Metality pack has the manifest hash `e531376d063c501ed6df52b0f32570f7c9fd083eb774b27fbb85a95b5fd332e9`.

The imported settings are:

```properties
AAA_THIS_IS_A_EUPHORIA_PATCHES_SETTINGS_FILE=true
AAB_FOR_EUPHORIA_PATCHES_VERSION_1_11_8=true
AURORA_PATTERN_WARP=1
MOON_GLARE_AMOUNT=14
SUN_MOON_HORIZON=false
SUN_MOON_STYLE_DEFINE=2
```

- [ ] Capture a machine-readable inventory for both profiles with versions, digests, effective defaults, overrides, device and game settings. Exclude personal paths and identifiers.
- [ ] Confirm the four visual options survive import, relaunch and reload. Verify the final preprocessed branches as well as the saved values.
- [ ] Preserve the original defaults for unspecified keys. In particular, do not copy a reflection downgrade or EXTREME preset from another experiment.
- [ ] Attach a passing evidence record for every R ID before claiming support. R12 and R13 permit a documented decision to skip an optimisation. They never permit a missing local rendering feature.

## Order of work

Start with P0 and reproduce the small compiler regression independently of the game port. Finish P1–P5 on M3 Pro and close every visual check before comparative FPS work. Re-run the same checks after each optimisation. Package for Modrinth, validate on a real Neo and treat remote caching as a separate opt-in experiment.

A checklist item stays open if it was skipped, has only a compilation result, or lacks a reproducible observation. Keep private captures outside this public repository. Link only sanitised results or an evidence identifier.
