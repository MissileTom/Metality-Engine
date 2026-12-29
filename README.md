![Metality Engine](assets/banner.png)

# Metality Engine

A native Metal shader engine for Minecraft on Apple Silicon Macs. This fork runs **Minecraft 26.4.1 (Fabric)** with **Complementary Unbound r5.10.1 and Euphoria Patches 1.11.8**, and draws Distant Horizons' far land. It is a fork of [Metality Engine](https://github.com/xushiexpresso15/Metality-Engine), which supports 26.3 and its own Meteor shaders.

## Requirements

- An Apple Silicon Mac with macOS 15 or newer
- The [Modrinth App](https://modrinth.com/app). It installs Fabric and Java for you
- No Iris or Sodium in the same profile. This mod replaces both

## The two setups

| Setup | For | Settings |
| --- | --- | --- |
| Full | M3 Pro or better | [`packaging/modrinth/defaults`](packaging/modrinth/defaults) |
| Performance | MacBook Neo, or more frames on any Mac | The full setup plus [`packaging/modrinth/presets/performance`](packaging/modrinth/presets/performance) |

The mods and exact versions in both are in [`packaging/modrinth/files.tsv`](packaging/modrinth/files.tsv).

## Install

Build a pack, then import it in Modrinth with **Create new instance**, **Upload a modpack**:

```sh
scripts/build-modrinth-pack.sh HEAD out               # full
scripts/build-modrinth-pack.sh HEAD out performance   # performance
```

[Install, check and go back](docs/PLAY.md) has every step. More: [what works and known problems](docs/UNBOUND.md) · [MacBook Neo](docs/MACBOOK-NEO.md) · [port checklist](docs/PORT.md) · [visual tests](docs/PARITY.md)

---

## Key Features

- **Native Apple Metal Rendering**: Runs directly on Metal instead of OpenGL for faster frame times and better battery life.
- **Built-in Connected Glass**: Seamless connected glass blocks and glass panes — works both with and without shaders, including custom resource packs.
- **MetalFX Upscaling**: Higher frame rates on Retina displays with clean image quality.
- **Shader Pack Support**: Complementary Unbound is the pack this fork tests. Upstream also supports [Meteor Shader](https://github.com/xushiexpresso15/Meteor-shader) (`Meteor Dusk` & `Meteor Zenith`) and compatible Iris/Aperture shader packs.

---

## Building from Source

Requires macOS `arm64`, Xcode Command Line Tools, `cmake >= 3.25`, `gradle`, and JDK 25:

```bash
gradle :core:buildNativeMetalCore :mod:build
```

The built mod JAR will be in `mod/build/libs/`.
See [CHANGELOG.md](CHANGELOG.md) for release notes and [docs/VERSIONING.md](docs/VERSIONING.md) for versioning rules.

---

## License

[Apache-2.0](LICENSE)
