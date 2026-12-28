# Port and shader implementation checklist

[Target and pins](UNBOUND.md) · [Visual tests](PARITY.md) · [Shipping](DELIVERY.md)

Keep the fix in the engine. Leave the user's patched shader files byte-for-byte intact. Keep changes small enough to bisect. Separate the game port, the Boolean fix, runtime inputs, passes and optimisation work. Each change starts with a failing fixture or capture and ends with the matching green result.

## P0 — Establish the truth set (R02, R05)

- [ ] Make three isolated profiles with independent configs, logs, saves and caches. A runs the pinned Iris stack. B runs an unmodified 26.3 Metality build on a disposable local world for reproductions. C runs the fork on 26.4.1. Never load a 26.4.1 save in B.
- [ ] Confirm the local archive, patcher, patched folder and six option entries against [the target](UNBOUND.md). If regeneration is needed, do it in A. Record the actual selected pack and take a shaders-off control to detect hidden fallback.
- [ ] Record A's normal preset, macro values, resolved defaults, loader versions, active resource packs, fullbright state, colour profile and render settings. Save screenshots and input traces for V01–V11. Use repeatable test worlds and identical private copies in A and C.
- [ ] Derive an expected list of programs, variants, textures, draw buffers and enabled effects for each dimension from the reference. Capture active conditions and pack source locations locally. No archived third-party code in fixtures.
- [ ] Record baseline failures. If Iris cannot render a requested effect on the Mac, label it unverified and isolate the cause before choosing an additional reference. Never bless a broken Iris capture as correct.

**Exit** — An independent run can reconstruct A and identify which effects should appear in each scene.

## P1 — Bring up 26.4.1 (R01)

- [ ] Build the unchanged upstream commit first. Record macOS, Apple Silicon GPU family, Xcode/Metal toolchain, CMake, Gradle, JVM and native library architecture. Check the configured JDK path on the build machine.
- [ ] Pin the target game, loader and Fabric API in [gradle.properties](../gradle.properties). Verify Loom compatibility, mod metadata, dependency ranges, packaging, mixin configuration and generated resource versions together. Reject the wrong game version at launch.
- [ ] Compare the 26.3 and 26.4.1 rendering interfaces. Inventory each injection point with old and new descriptors, call timing, expected match count and a test that exercises it. Fail on a missing required hook. Avoid a wholesale package rename just to hide `mc263`.
- [ ] Adapt [the backend](../mod/src/main/java/dev/metality/mc263/renderpearl/MetalRenderPearlBackend.java), device, command encoder, render passes, surfaces, texture lifetimes, resize and presentation. Validate framebuffer orientation, depth convention, viewport, sampler formats and Retina scaling.
- [ ] Bring up the title screen and a local world with pack effects disabled. Verify world, HUD, inventory, text, particles, windowed/fullscreen transitions and quitting. Record the actual Metal device and an Xcode GPU capture proving native draw calls.
- [ ] Validate a minimal original diagnostic shader with known colours, depth ramp and moving triangle before loading Unbound. Compare the attachment readbacks numerically. Check for invalid resource use with Metal validation enabled.

**Exit** — C runs on the M3 Pro without Iris, Sodium, Finn Metal, Pure Metal or a second graphics backend. Native pipeline creation and display are proven independently of pack compilation.

## P2 — Reproduce and fix the Boolean conversion (R03)

[Finn's experiment](https://github.com/finngi/complimentarymetals/blob/811fe31164e2972ba3f173d036fb02760ea01e4d/docs/metality-mac.md) used **Reimagined r5.9.3 + Euphoria 1.10.5**, on an M5 Pro. With a local correction, 35 variants compiled, yet the daytime sky lacked clouds and the scene was too dark. Treat those counts as historical evidence only. Neither the pack, the hardware nor the settings match this target.

- [ ] Add a minimal original case to [LegacyIrisGlslPipelineTest](../core/src/test/java/dev/metality/shader/legacy/LegacyIrisGlslPipelineTest.java). Declare a Boolean custom uniform sourced from a float slot, then consume it as a Boolean in vertex and fragment stages. Reproduce a Boolean/integer comparison error before changing conversion.
- [ ] Trace [customUniformMacro](../core/src/main/java/dev/metality/shader/legacy/IrisUniformLayout.java) into [LegacyGlslPreprocessor](../core/src/main/java/dev/metality/shader/legacy/LegacyGlslPreprocessor.java). Return an already typed Boolean unchanged for Boolean destinations. Keep numeric-to-Boolean comparisons type-correct and preserve numeric and vector conversions.
- [ ] Cover true, false, zero, nonzero, nested conditions, negation and mixed declarations. Verify generated sources, Shaderc compilation, SPIR-V to Metal translation, Metal pipeline creation and a pixel change in a controlled draw.
- [ ] Test `isOnGround` separately from the source value `is_on_ground`. In [IrisExpressionEvaluator](../core/src/main/java/dev/metality/shader/legacy/IrisExpressionEvaluator.java) and [the game bridge](../mod/src/main/java/dev/metality/mc263/shader/Mc263IrisBridge.java), trace standing → jump → fall → land, plus water and elytra. Check the first changed frame against A.
- [ ] Inventory every referenced variable, function and version macro. Check [the preprocessor evaluator](../core/src/main/java/dev/metality/shader/legacy/IrisGlslPreprocessorEvaluator.java) for fixed values affecting branches. Match reference semantics, report unsupported operations by name and stop acceptance on a silent default.

**Exit** — Both compile-time and live-state regressions pass. A successful offline compilation alone cannot close P2.

## P3 — Load exactly one patched configuration (R02, R04, R14)

- [ ] Trace [pack selection](../core/src/main/java/dev/metality/shader/UnifiedShaderPackManager.java) → [legacy loader](../core/src/main/java/dev/metality/shader/legacy/LegacyIrisPackLoader.java) → [runtime](../core/src/main/java/dev/metality/shader/legacy/LegacyIrisRuntimePack.java). Prove the selected folder routes to legacy execution. Distinguish base ZIP, patched output and adjacent settings.
- [ ] Resolve dimension overrides, nested includes, option types, conditional programs, resource pack precedence, material IDs, noise textures, custom uniforms and expressions. Compare the effective option manifest to A. Check that no extra filmic or lighting pass is applied.
- [ ] For every variant record dimension, input digest, stage, defines, shader log, pipeline ID, read/write attachments, formats, clear state, sampler, blending and execution count. Explain every intentionally inactive variant with its condition.
- [ ] Compare expected → compiled → linked → bound → executed counts by scene. A pass that needs a specific object gets a fixture containing it. Zero unexplained omissions, zero unbound required resources and zero implicit fallback draws.
- [ ] Key caches by engine build, GPU capability, compiler, pack content, effective options, render format and pass dependencies. Verify both cold start and a cache hit, then mutate one input at a time in disposable fixtures. Reject corrupt entries.
- [ ] Missing pack, incompatible version, invalid option or failed pipeline must show an actionable message. Keep the last known good state on reload. On first launch offer an explicitly labelled safe mode. Never label a vanilla frame as active Unbound.

## P4 — Match the rendered image (R04, R05)

Compare A and C at the first divergent pass. Save named attachments, draw order and relevant uniforms for the same frame. Extend [LegacyIrisMetalExecutionTest](../mod/src/test/java/dev/metality/mc263/LegacyIrisMetalExecutionTest.java) with deterministic cases.

- [ ] Validate current/previous and inverse matrices, camera-relative origin, depth range, Y orientation, jitter, frame times, rain, wetness, exposure, celestial angles, biome and player status. Test negative and distant chunk coordinates.
- [ ] Verify shadow caster lists, cutout alpha, sampling, bias and moving sun. Check terrain, entities, items, hands, animated materials, transparent surfaces and emissives in geometry buffers.
- [ ] Compare sun/sky radiance, cloud coverage, fog, volumetric light, indirect light and ambient occlusion before tone mapping. Reproduce the dark river regression. Inspect sky uniforms, cloud branches, linear/sRGB decoding and exposure independently before attributing a cause.
- [ ] Validate water surface and underwater transitions, normals, absorption, refraction, screen-space or world-space reflection paths as selected by A. Check depth copies and translucent ordering at each boundary.
- [ ] Track deferred, composite and final passes in order. Verify buffer swaps, mip generation, history invalidation, temporal filtering, bloom, grading, alpha and one final display transfer. Keep UI compositing separate.
- [ ] Compare all [visual cases](PARITY.md). Fix each reproducible mismatch at its first cause and retain a reduced regression test. Never compensate for missing light with a global brightness offset.

## P5 — Integrate the real profile (R06, R11)

- [ ] Add the pinned companion mods one at a time to C. Check sky replacement, extra rain geometry, fullbright toggle, settings UI and resource reload. Record conflicts and resolve them before declaring the full profile compatible.
- [ ] Run local single player first. Then authenticate to the existing 26.4.1 Pumpkin world privately over Tailscale. Use the ordinary game protocol with no translator. Confirm inventory, terrain, chunk streaming, portals and reconnect with an authorised player.
- [ ] Compare the same route using A. Record server tick problems, missing chunks, entity or rocket simulation failures separately from rendering errors. Keep server state unchanged during comparisons except ordinary gameplay. Use disposable worlds for commands and forced weather.
- [ ] Verify clean logs after disconnect, reconnect, renderer shutdown and a second launch. Record known differences with reproduction steps and owner. A visible defect keeps release blocked.

## Build contract

Follow [AGENTS.md](../AGENTS.md), [ABI v2](SHADER_ABI.md) and [versioning](VERSIONING.md). Keep `api/` and its version frozen. Preserve existing intrinsic names, capability queries and buffer contracts. Use internal adapters for layout changes. Keep any ABI additions backwards compatible and honour the existing pack rules.

```sh
gradle :core:buildNativeMetalCore :mod:build
./scripts/verify_abi_contract.sh
ctest --test-dir native/build --output-on-failure
gradle :core:test :mod:test :mod:jar
git status --short api
```

Use Gradle's packaged native artifact. Never drop a dylib into source resources. Save commands, exit codes, test counts and artifact digests for the exact commit. A skipped native test, stale JAR or unexpected API diff blocks the build gate.
