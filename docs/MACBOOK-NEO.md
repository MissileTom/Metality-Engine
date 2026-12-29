# MacBook Neo: what is known

Nothing here has run on a MacBook Neo. It lists what Apple publishes and what our code does with it. It makes no frame rate claim.

## The machine

| | MacBook Neo | Development Mac |
| --- | --- | --- |
| Chip | A18 Pro | M3 Pro |
| CPU cores | 6 (2 fast, 4 efficient) | 12 |
| GPU cores | 5 | 18 |
| Memory | 8 GB, no other option | 36 GB |
| Memory bandwidth | 60 GB/s | 150 GB/s |
| Screen | 2408 × 1506 | 3456 × 2234 |
| Metal GPU family | Apple9 | Apple9 |

Sources: [Neo specifications](https://www.apple.com/macbook-neo/specs/), [M3 Pro specifications](https://support.apple.com/en-us/117736), and Apple's [Metal feature set tables](https://developer.apple.com/metal/Metal-Feature-Set-Tables.pdf), dated 23 October 2026. The tables list "A18-series" and "M3-series" together under Apple9.

## Features the renderer needs

| Need | Apple9 | Where we check |
| --- | --- | --- |
| Unified memory and family Apple7 or later | Yes | `metality_context_create`. Without them the game starts on its normal renderer. |
| macOS 15 or later | Expected: the Neo went on sale in March 2026, after macOS 15 | `native/CMakeLists.txt` |
| 8 colour targets per pass, 16,384-pixel textures, 128 textures per stage | Yes, the same limits as M3 | Not checked |
| Texture atomics | Yes, from Apple6 | Not checked |
| Barycentric coordinates, mesh shaders | Yes, from Apple7 | Reported only |
| Argument buffers tier 2 | Yes | Reported only |
| Ray tracing | Yes | `raytracing_scene.mm`. Unbound does not need it. |
| MetalFX spatial and temporal | Yes | Used only when the render scale is below 100% |

No required feature is missing on paper.

## Code paths that would differ

**By chip: none.** No code looks at the chip name, core count or an A-series flag. Every capability test should give the same answer on both Macs, so the Neo should take the same path as the M3 Pro. The test below records those answers.

What differs is how much of each resource there is:

- **Memory is the main risk.** The renderer reads Apple's advised GPU memory limit and shows it in settings, but nothing reacts to it. Texture, history and shadow sizes come from the shader pack and window size. The advised limit on an 8 GB Neo is not published. The test records it beside the peak use.
- **Java memory shares the same 8 GB.** Leave the Modrinth App's memory setting at its default.
- **Image size.** The Neo's full screen has 47% of the pixels of the M3 Pro's.
- **Heat.** [The Neo has no fan](https://www.apple.com/newsroom/2026/03/say-hello-to-macbook-neo/). The "thermal adaptive scaling" setting has no effect with Unbound: it works only for packs in Metality's own format that ask for it. The renderer will not lower quality by itself.
- **Shader preparation** uses up to 4 worker threads on both Macs. The Neo has only 2 fast cores, so the first start may take longer.

## What to measure

The second player runs `/metality check` in the game. It takes five minutes and writes `metality-check.txt`. [The steps and what the file contains](SECOND-PLAYER.md#3-the-five-minute-test).

Look at these first: `gpuFamily` should be Apple9, `gpuMemoryPeakMiB` should stay below `gpuMemoryAdvisedMiB`, and `hottestThermalState` runs from 0 (normal) to 3 (critical).
