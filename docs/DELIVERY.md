# Modrinth, devices and optional server work

[Requirements](UNBOUND.md) · [Engineering checklist](PORT.md) · [Visual acceptance](PARITY.md)

Keep the first release small. The deliverable is one Mac Fabric mod for the pinned Unbound setup, launched from an ordinary Modrinth instance. The server remains independently playable. Nothing here authorises changes to player machines or a live world during development.

## D1 — Package, install and roll back (R07, R08, R14)

- [ ] Produce a versioned arm64 JAR, SHA-256 sums, compatibility manifest, change notice, upstream attribution, installation instructions and a Modrinth `.mrpack`. Keep third-party notices with the distribution. Confirm redistribution terms per dependency before including any files.
- [ ] Pin Minecraft, Fabric Loader and each compatible mod release. Include verified download hashes and client environment flags. Test fresh import in Modrinth on a clean account. Ensure the pack contains no Distant Horizons mod, data, settings, optional dependency or generation task.
- [ ] Reuse the user's locally generated patched folder and sidecar through a single import step. If absent, give the exact version links and guide local generation in the isolated Iris profile. Validate the result before activation. Do not bundle a modified pack, vanilla assets or a private instance. Never execute an arbitrary JAR found in a shader folder.
- [ ] Detect competing renderers before injection. Explain how to select the separate Iris profile if incompatible. Never silently move or delete a mod. Leave the current test profile, older Mac profile and Windows installation unchanged.
- [ ] Expose pack name, effective version, active backend, device, preset and last loading error in settings. Provide a diagnostics export that strips addresses, account names, paths, chat, coordinates and source text. Log why an effect is unavailable.
- [ ] Run three cold launches, three warm launches, a reload, a failed reload, an upgrade and a downgrade. Confirm checksums, selected options and new version on each. Verify local play without the HP and online play with it. Check that the installer does not change account or server lists.
- [ ] Test rollback by closing the candidate and launching the untouched Iris reference with the same local settings and a disposable save. For a candidate update retain its last working JAR and config snapshot. Restore those together and invalidate only that build's caches. Do not restore the game world to roll back a renderer.
- [ ] Publish a compatibility table with actual test results, open defects and a rollback guide. Mark experimental builds clearly. Only call a build visually equivalent after [all relevant scenes](PARITY.md) pass.

Proven so far for this section, outside the Modrinth App:

- [x] One command builds the `.mrpack` from any commit: `scripts/build-modrinth-pack.sh <commit> <output folder>`. The same commit gives the same bytes. A third argument, `performance`, builds a second pack with that preset and its own profile name. A pack holds our jar and default settings only; everything else is a pinned official download, checked by size, SHA-1 and SHA-512.
- [x] An unpacked pack starts, builds the shader pack itself and loads it. If the shader pack is missing, the game says so and keeps running.
- [x] Video settings and shader files stay the same through a restart, upgrade, downgrade, both jars present, removal and reinstall. Removal drops only Metality's three key bindings from `options.txt`.
- [x] The [five-minute check](SECOND-PLAYER.md) writes a results file with no personal data.

Still open: the import inside the Modrinth App itself, a real account, and a real MacBook Neo. See [what is known about the Neo](MACBOOK-NEO.md) and [the players' steps](PLAY.md).

## D2 — Device detection and quality controls (R09)

| Device or choice | First-run policy | Verification |
| --- | --- | --- |
| M3 Pro | Start at native resolution with full effects. Establish the reference first. | Record the Metal device and compare V01–V12. |
| MacBook Neo | Start with validated memory, texture and history budgets selected from measurements on real hardware. Until measured, display experimental status. | Test unplugged and plugged in, including extended play. |
| Unknown supported Apple Silicon | Select conservative resource budgets based on reported capabilities and working-set advice. Leave the pinned appearance intact. | Simulate an unrecognised device name and missing hints. Verify manual selection still works. |
| Unsupported GPU, OS or missing Metal feature | Explain the exact missing capability before entering the world. Offer the original profile as recovery. | Exercise unsupported capability fixtures and check that settings survive. |
| Manual selection | Allow Auto, Quality, Balanced and Fast, with reset to Auto. Show the resolved choice and any quality trade-off. | Persist across launch, re-evaluate Auto on device change and preserve explicit overrides. |

- [ ] Detect Metal GPU family, feature support, unified memory, recommended working set when available, OS and drawable size. Select by capability first. Never infer a guaranteed performance level from a model string.
- [ ] Keep appearance independent from resource budgets. Start with batching, buffer reuse and caching. Do not change render or simulation distance, resolution, shader settings or shadow coverage behind the user's back.
- [ ] Keep full quality as the comparison point. Evaluate reduced internal resolution, MetalFX, sample counts or shorter history only as explicit experiments. Show the resulting scale and trade-offs. A mode with visible loss cannot be the automatic equivalent preset. Hold it out of the parity release.
- [ ] Validate switching modes during play, rescaling the window, memory pressure, display changes and a return to the original mode. Bound transient allocations when rebuilding pipelines. Preserve world and settings on failure.

## D3 — Measure only after the M3 Pro looks right (R10, R12)

- [ ] Freeze a visually accepted build. Keep the same game, output resolution, world, resource packs, route, FOV, frame cap, VSync, power mode, temperature starting condition and background load. Measure Iris and the fork. Treat [Pure Metal](https://github.com/imCinq/pure-metal) as a separate engineering comparison because its built-in effects differ.
- [ ] Use V01 static river, a fixed camera turn, a dense build, rain, chunk-loading flight and portal travel. Capture cold launch and first-use compilation separately. For warm runs allow 60 seconds to settle, then collect at least three 120-second runs per route, alternating build order. Report sample size, median and spread.
- [ ] Report frame time p50/p95/p99, 1% low FPS with calculation method, stalls over 50 ms, CPU submission, GPU time per pass, peak resident and Metal memory, memory pressure, swap, cache misses and compilation stalls. Separate server tick rate and route latency from client frame time.
- [ ] Run 30 minutes of mixed play on each target. Compare early and late frame times, thermal state, battery conditions, persistent memory growth and quality. Treat a 16.67 ms frame budget at 60 Hz as a planning target, never a promised result. Establish device-specific targets from measurements.
- [ ] Inspect [Pure Metal's shader design](https://github.com/imCinq/pure-metal/blob/main/docs/SHADERS.md) for useful ideas. Profile the slowest pass first. Evaluate pipeline caching, attachment lifetimes, avoiding redundant stores, batching and upscaling separately. Record the source revision and licence obligations for any reused implementation.
- [ ] Keep a change only if repeated gains exceed baseline run-to-run spread with no meaningful tail-latency, memory, stability or visual regression. Re-run affected visual cases immediately and the full matrix on the release candidate. Revert a losing experiment in a separate change.
- [ ] Approximate Neo constraints on the M3 Pro with reduced heap, GPU resource budgets and target drawable sizes. Record those limits. This cannot reproduce the Neo's GPU architecture, bandwidth, power or sustained thermals. Repeat on a real Neo before signing off.

## D4 — Optional server cache experiment (R11, R13)

**Entry condition** — A measured bottleneck remains after local optimisation, and a large enough part of it is reusable across frames or players. Document the expected time saved versus transfer, decoding, upload and invalidation costs. Skip this work if the profile shows a purely camera-dependent bottleneck.

- [ ] Establish the unmodified Pumpkin baseline with one and two players. Reuse normal chunk streaming and local caches first. Confirm identical gameplay without the experiment. Keep the server private on Tailscale with authentication enabled.
- [ ] Try one bounded product, such as static terrain occlusion hints for already delivered chunks. Compare client-only computation, HP CPU and Quadro P1000 compute under the same workload. Include disk, GPU transfers, network bytes, decode time, cache hit rate, tick impact and client frame time. Do not generate Distant Horizons data.
- [ ] Require explicit capability negotiation and a versioned optional channel or sidecar for custom data. Keep vanilla-compatible joins available. Bind any added listener only to the private interface. Authenticate requests, cap sizes, validate dimensions and prevent disclosure of unseen terrain.
- [ ] Key entries by opaque world ID, dimension, position, section or neighbourhood revision, algorithm, resource/material digest and relevant light state. Invalidate on block edits, lighting changes, neighbouring updates, pack changes, unload and world restore. Drop stale or out-of-order replies.
- [ ] Keep camera transforms, final shadows, reflections, dynamic lighting, per-pixel depth, history and final composition local. No frame waits for a network reply. Test cold cache, disconnect, packet delay, stale data, restart and a server with no extension. Recompute locally on every miss.
- [ ] Compare correctness against local-only rendering and run V01–V12 with the feature disabled, enabled and interrupted. Require a measurable gain after overhead, no stale light or geometry, and no server tick regression. Otherwise ship local-only and record the decision.

## Release checklist

- [ ] Link the exact commit, manifest, build results, ABI checks and installation/rollback evidence.
- [ ] Record R01–R14 outcomes per supported configuration. Close every visual failure. List untested devices as unverified.
- [ ] Obtain explicit acceptance of the M3 Pro image before optimisation and final acceptance on real Neo hardware before claiming Neo support.
- [ ] Verify the release from a clean Modrinth import. Re-enter the existing server, return to single player and restore the previous profile without editing the server.
