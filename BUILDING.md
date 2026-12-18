# Building from a release tag

Use the tag that matches the version you want. The root [build.py](build.py) compiles both loader layers from Java sources, regenerates the Iris method template and embeds the runtime JAR in the outer library. It performs no network requests and requires no previous Companion release.

## 1. Prepare the toolchain

- Use JDK 25 with `javac` on PATH. The reference build uses javac 25.0.2.
- Use Python 3.11 or newer. The reference archives use CPython 3.14.3 and zlib 1.2.12. Other compiler and compression implementations can produce different bytes even for the same source.
- Keep the original line endings and file contents. The included Git attributes preserve these bytes.

## 2. Supply libraries

The [library inventory](build-support/libraries.json) lists the 79 compile inputs in classpath order with their exact filenames and SHA-256 digests. Obtain them from your own matching Minecraft 26.1.2 installation, NeoForge 26.1.2.130 installation and ReForging 0.85.0 mod set. Include the **patched client** and the **universal NeoForge** JARs. A dedicated server installation alone lacks the client APIs used by the rendering hooks.

Place the libraries under `libraries/` or pass one or more `--libs DIRECTORY` arguments. The script searches these directories recursively and uses only entries matching the locked name and digest. Supply extracted libraries under the listed names or provide these containers for their embedded dependencies.

| Container | Embedded compile input |
| --- | --- |
| NeoForge universal | MixinExtras |
| Embers Questing | LDLib2 |
| Forgified Fabric API | Fabric resource loader v1 |
| Dynamic Nutrition | NeoForge 26.x implementation |


Missing or mismatched files stop the build with a list of the expected filenames. The script never writes to the input directories. Keep third-party binaries outside version control.

## 3. Build and verify

Run these commands from the repository root.

```sh
python3 -B -m unittest -v
python3 build.py sources
python3 build.py release --libs libraries
python3 build.py verify
```

- `sources` creates the exact distribution source ZIP in `build/sources/` using the [archive list](build-support/sources.json). It needs only Python.
- `release` writes both distribution archives and `SHA256SUMS` to `build/release/` after both digests match the tag. Use `--javac PATH` to select a compiler.
- `verify` checks the two files and checksum list against the [tag checksums](SHA256SUMS). To check downloaded GitHub release assets, run `python3 build.py verify --output DIRECTORY` with all three assets together.
- `dev` compiles local edits without enforcing the published archive digests. Its output goes to `build/dev/`. Use a separate test profile for local work.

The original components used different Java debug settings. The build first compiles each layer, then recompiles the listed subsets with their original line and variable tables. The [build plan](build-support/release.json) also records inner processors whose original builds omitted those tables.

## Archive history

The plain-text README, revision notes, original manifests and `BUILD-*` directories are preserved to reproduce the published source ZIP byte for byte. Historical build scripts describe incremental stages and may refer to a previous release or a developer workspace. Use the root script for a full build. Historical candidate notices describe the component at the time it was authored. See the [tagged releases](https://github.com/LatroX-dev/LatroX-ReForging-Compatibility/releases) and CurseForge for publication status.
