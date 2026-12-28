# Visual acceptance for Unbound

[Requirements](UNBOUND.md) · [Implementation](PORT.md) · [Delivery](DELIVERY.md)

**Release rule** — The pinned Iris profile (A) and native Metal candidate (C) must look indistinguishable in both stills and motion under the same inputs. Require all applicable effects and explicit reviewer approval. A tolerable numeric score cannot waive a visible discrepancy. Keep every case open until evidence exists.

## Reproducible captures

- [ ] Use a disposable local fixture with reproducible seed or save digest, game version, dimension, camera XYZ, yaw, pitch, FOV, time, weather, biome, inventory, effects, block layout and resource packs. Record private locations only in local evidence. Pin exposure history, animation clock, replay inputs and random seeds where controllable.
- [ ] Use the same Mac, screen, SDR colour profile, output pixels, GUI scale, distances, native render scale, shader options and camera track. Disable external scaling, auto brightness, HDR and display colour adaptation for reference captures. Preserve the pack's own effects.
- [ ] Capture a control with shaders disabled, then three independent Iris runs. Repeat with C. Wait for required chunks, textures and exposure to settle. Record the warm-up interval. Also capture the first frame after every history reset.
- [ ] For each scene save lossless colour frames with UI hidden, a UI-on frame, a matched motion clip and relevant pass outputs. Record tick and frame markers. Align by scripted state. Never rescale or shift one image to make it pass.
- [ ] Use identical named regions for sky, foliage, water, skin, silhouettes, block edges, bright emissives and deep shadow where present. Compare sky coverage and shadow direction separately. A whole-screen average can hide missing fine detail.

## Case matrix

The recipes specify what to construct. Save the resulting coordinates, timings and camera path once in the private fixture manifest and replay them for every build. Check enabled features against A. A disabled effect must stay disabled. To test an optional feature, use a separate diagnostic copy and restore the pinned settings afterward.

| ID | Fixture and action | Examine at full size and in motion |
| --- | --- | --- |
| V01 | River between trees, clear noon at tick 6000. Frame sky, reeds, bank, water and a pale wall. Hold still, then pan 90°. | Daylight luminance, cloud shape and movement, foliage tint, bank shadow, moving ripples, reflection and exposure. Regress the dark, cloudless sky Finn observed. |
| V02 | Open horizon at ticks 0, 6000, 12000 and 18000. Repeat over a snow biome in conditions that show aurora in A. | Sun and moon shape and position, glare, horizon treatment, stars, aurora warp and colour transitions. Confirm all four saved overrides with controlled one-key comparisons. |
| V03 | Fence, tree, glass, stairs, moving mob and player on a flat wall and floor. Test low sun, noon and moving sun. | Contact shadows, cutouts, penumbra, bias, silhouette alignment, moving casters and cascade boundaries. Reject acne, disconnected shadows, light leaks and shimmer. |
| V04 | Walk from daylight into a cave with torches, lava, redstone lamps, ores and a held light. Switch light sources. | Ambient occlusion, block light, emissives, colour bleed where present, held-item light, fog, bloom and eye adaptation. Preserve dark detail without crushing blacks. |
| V05 | Shallow reef, deep water, submerged glass and a moving boat. Look along the surface, dive and emerge. Pan a reflected object off-screen. | Waves, Fresnel response, shoreline, transparency, depth, refraction, caustics where enabled, underwater colour, reflection boundaries and waterline transitions. |
| V06 | Same outdoor path in clear weather, rain, thunder, recovery and snow. Include canopy cover and a bright opening. | Volumetric clouds, haze, light shafts, wetness decay, lightning, sky brightness, rain occlusion, snow, particle depth and double rendering. |
| V07 | View an enchanted player, armour, dropped items, signs, beacon, stained glass, portal, animated blocks, glowing mob and particles. Switch hands, break a block and open inventory. | Material IDs, animated textures, normals, specular response, glint, alpha order, translucent entities, block damage, outlines, HUD and readable text. |
| V08 | Enter the Nether, view lava and biome fog. Visit the End, look at the sky, crystals and void. Return through a portal. | Correct dimension programs, fog colour, emission, sky rules, exposure and reset of temporal history. No persistent Overworld light or stale resources. |
| V09 | Stand, jump, sneak, sprint, swim, ride, use night vision and darkness, then fly across chunk boundaries. Stop and turn quickly. | State-dependent uniforms, eye height, near plane, motion trails, temporal stability, distant precision, waving foliage, block seams and newly arrived terrain. |
| V10 | Resize, change display scale, enter fullscreen, tab away and back, reload resources, switch worlds, respawn and relaunch. In a throwaway fixture remove a texture, then supply a broken program. | First valid frame, correct aspect, cache invalidation, stable history, explicit error and safe recovery. No white flashes, stale frame, black screen, silent downgrade or settings loss. |
| V11 | Repeat V01, V02, V06 and V07 with companion mods and the normal resource packs. Exercise each mod's toggle and restore its starting state. | Skybox precedence, shadows, weather, fullbright off/on, HUD, menu and persistent settings. Confirm no accidental second renderer or Distant Horizons. |
| V12 | On the private Pumpkin server visit a known build and water, load fresh chunks, use elytra and rockets, travel dimensions when safe, disconnect and rejoin. | Validate the same scene with A, record any server discrepancies, verify the real player's view, inventory and textures and confirm no dependence on remote rendering. |

## Comparison and decision

- [ ] Compare colour-managed PNGs in the same colour space. For stable areas report absolute linear RGB difference, luminance distribution, structural similarity and a false-colour difference image. Measure the same statistics on the three A/A pairs first. Record per-region median, 95th percentile and maximum error.
- [ ] Lock each region's repeatability envelope from A/A **before** reviewing C. For error measures use the largest A/A result plus one output quantisation step in the same measurement units. For SSIM use the lowest A/A score with a separately recorded quantisation allowance measured by a one-code-value perturbation. Use exact comparisons for deterministic IDs, options and discrete masks. If A itself is unstable, fix the fixture or apply the motion protocol below.
- [ ] For time-varying clouds, waves, particles and foliage, compare matched phase where possible. Otherwise use at least 10 seconds per clip and compare coverage, brightness ranges, motion direction, frame-to-frame changes and disocclusion trails against repeated A clips. Document each dynamic region. Do not mask it out of review.
- [ ] Review side by side, alternating A/C frames, at 100% crops and normal playback speed. Inspect transitions frame by frame. Check at least one cold start and one warm reload. Any unexplained outlier, new flicker, temporal smear, changed colour or missing detail is a failure. Reduce the case and rerun adjacent cases after a fix.
- [ ] Review every enabled pass and effect against P3. Check zero missing programs, invalid bindings, unsupported uniforms, uninitialised attachments, unexpected fallbacks, validation errors or unexplained warnings.
- [ ] Record manual approval for each case and final player approval in the actual world. A skipped case or unaudited override is pending. Repeat the matrix per device and quality mode before describing that combination as equivalent.

## Evidence form

Copy one record per case into a private run directory. Keep the result summary, build SHA and sanitised identifiers with the release. Do not publish private coordinates, user names, chat, addresses, raw saves or third-party shader sources.

```text
Case / build commit / artifact SHA-256 / date / reviewer:
Hardware / OS / JVM / resolution / render scale / mode:
Pack and settings digest / active mods / pass manifest:
Fixture digest / start tick / replay ID / warm-up:
Reference A1 A2 A3 / candidate C1 C2 C3 / control IDs:
Region names / A-A thresholds / A-C results / dynamic regions:
Still / motion / attachment / validation evidence IDs:
First divergent pass / reproduction / issue / retest:
Result (pending, blocked, fail, pass) / reviewer decision:
```

This matrix closes R02, R04, R05, R06, R11 and R14. Performance comparisons start only after visual acceptance of the full-quality M3 Pro build.
