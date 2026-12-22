# Building the Companion

This checkout and the versioned source ZIP reproduce Companion 1.0.34. For another version, check out its [release tag](https://github.com/LatroX-dev/LatroX-ReForging-Compatibility/tags) and use the instructions there. The root [build.py](../build.py) compiles both loader layers from Java sources, regenerates the Iris method template and embeds the runtime JAR in the outer library. It performs no network requests and requires no previous Companion release.

## 1. Prepare the toolchain

- Use JDK 25 with `javac` on PATH. The reference build uses javac 25.0.2.
- Use Python 3.11 or newer. The reference archives use CPython 3.14.3 and zlib 1.2.12. Other compiler and compression implementations can produce different bytes even for the same source.
- Keep the original line endings and file contents. The repository Git attributes preserve these bytes.

## 2. Supply libraries

The [library inventory](../build-support/libraries.json) lists the 79 compile inputs in classpath order with their exact filenames and SHA-256 digests. Obtain them from your own matching Minecraft 26.1.2 installation, NeoForge 26.1.2.130 installation and ReForging 0.85.0 mod set. Include the **patched client** and the **universal NeoForge** JARs. A dedicated server installation alone lacks the client APIs used by the rendering hooks.

Place the libraries under `libraries/` or pass one or more `--libs DIRECTORY` arguments. The script searches these directories recursively and uses only entries matching the locked name and digest. Supply extracted libraries under the listed names or provide these containers for their embedded dependencies.

| Container | Embedded compile input |
| --- | --- |
| NeoForge universal | MixinExtras |
| Embers Questing | LDLib2 |
| Forgified Fabric API | Fabric resource loader v1 |
| Dynamic Nutrition | NeoForge 26.x implementation |

Missing or mismatched files stop the build with a list of the expected filenames. The script never writes to the input directories. Keep third-party binaries outside version control.

## 3. Build and verify

Run these commands from the repository root with its detached `SHA256SUMS` file.

```sh
python3 -B -m unittest -v
python3 build.py sources
python3 build.py release --libs libraries
python3 build.py verify
```

- `sources` creates the exact distribution source ZIP in `build/sources/` using the [archive list](../build-support/sources.json). It needs only Python.
- `release` writes both distribution archives and `SHA256SUMS` to `build/release/` after both digests match the expected values. Use `--javac PATH` to select a compiler.
- `verify` checks the two files and checksum list against the detached `SHA256SUMS`. To check downloaded GitHub release assets, run `python3 build.py verify --output DIRECTORY` with all three assets together.
- `dev` compiles local edits without enforcing the published archive digests. Its output goes to `build/dev/`. Use a separate test profile for local work.

### Rebuild from the versioned sources ZIP

Extract the ZIP into a clean directory and open that directory. Keep the original ZIP beside the directory. Copy the detached `SHA256SUMS` from the same release into the directory and run the commands above. If you have only the ZIP and the libraries, use these commands.

```sh
python3 -B -m unittest -v
python3 build.py release --libs libraries --source-zip ../reforging-compatibility-26.1.2-1.0.34-sources.zip
python3 build.py verify --source-zip ../reforging-compatibility-26.1.2-1.0.34-sources.zip
```

This checks the JAR against the [source manifest](../build-support/source-manifest.json) and the regenerated ZIP against the original ZIP. It proves reproducibility. Use the independently distributed checksums to verify the original download.

The build treats deprecation and removal warnings as errors. The original components used different Java debug settings. The build first compiles each layer, then recompiles the listed subsets with their original line and variable tables. The [build plan](../build-support/release.json) also records inner processors whose original builds omitted those tables.

## 4. Run the Java regression tests

Keep `java` and `javac` from the same JDK 25 on PATH. After a successful release build, run the [test runner](../tests/java.py) from the repository root.

```sh
python3 -B -m tests.java --libs libraries
```

This checks the reload UI, the model color cache, default settings and forced chunk snapshots against the verified JAR. To include native data conditions, use the following command with a directory containing one JAR each for Supplementaries 4.0.4, Just Enough Breeding 3.4.1 and Refined Types 1.0.3. The [integration record](../archive/builds/BUILD-1.0.32/integration.json) lists the exact filenames. These three inputs are read as data and do not belong on the compiler classpath.

```sh
python3 -B -m tests.java --libs libraries --mods path/to/mods
```

The ore cane regression tests all 16 starting ages, the three possible random draws and calls outside a natural tick. It needs [three additional runtime libraries](../tests/growth-libraries.json) from Minecraft 26.1.2 to initialize the game’s block position class. Run all six checks with the following command. If you used a custom output directory, pass it with `--release DIRECTORY`.

```sh
python3 -B -m tests.java --libs libraries --mods path/to/mods --growth-libs path/to/game/libraries
```

The tests use temporary directories. They run offline and do not start a game or server. See [compatibility notes](COMPATIBILITY.md) for in-game checks.

## Source archive layout

The [archive list](../build-support/sources.json) contains the exact repository-relative paths of the source ZIP. It includes the root build script, [build inputs](../build-support), [implementation](../src), [tests](../tests), [documentation](README.md), [license](../LICENSE) and [regression fixtures](../archive). The builder generates the Iris template from [IrisBridgeTemplate.java](../src/early/java/net/latrox/reforging/iris/IrisBridgeTemplate.java) during compilation. The checksum list remains separate because it contains the digest of the ZIP itself. The root build is the supported way to compile the entire Companion.
