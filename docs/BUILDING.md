# Building the Companion

This checkout reproduces Companion 1.0.33. For another version, check out its [release tag](https://github.com/LatroX-dev/LatroX-ReForging-Compatibility/tags) and use the instructions there. The root [build.py](../build.py) compiles both loader layers from Java sources, regenerates the Iris method template and embeds the runtime JAR in the outer library. It performs no network requests and requires no previous Companion release.

## 1. Prepare the toolchain

- Use JDK 25 with `javac` on PATH. The reference build uses javac 25.0.2.
- Use Python 3.11 or newer. The reference archives use CPython 3.14.3 and zlib 1.2.12. Other compiler and compression implementations can produce different bytes even for the same source.
- Keep the original line endings and file contents. The included Git attributes preserve these bytes.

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

Run these commands from the repository root.

```sh
python3 -B -m unittest -v
python3 build.py sources
python3 build.py release --libs libraries
python3 build.py verify
```

- `sources` creates the exact distribution source ZIP in `build/sources/` using the [archive list](../build-support/sources.json). It needs only Python.
- `release` writes both distribution archives and `SHA256SUMS` to `build/release/` after both digests match the published values. Use `--javac PATH` to select a compiler.
- `verify` checks the two files and checksum list against the [release checksums](../SHA256SUMS). To check downloaded GitHub release assets, run `python3 build.py verify --output DIRECTORY` with all three assets together.
- `dev` compiles local edits without enforcing the published archive digests. Its output goes to `build/dev/`. Use a separate test profile for local work.

The original components used different Java debug settings. The build first compiles each layer, then recompiles the listed subsets with their original line and variable tables. The [build plan](../build-support/release.json) also records inner processors whose original builds omitted those tables.

## 4. Run the Java regression tests

Keep `java` and `javac` from the same JDK 25 on PATH. After a successful release build, run the [test runner](../tests/java.py) from the repository root.

```sh
python3 -B -m tests.java --libs libraries
```

This checks the reload UI, the model color cache, default settings and forced chunk snapshots against the verified JAR. To include native data conditions, use the following command with a directory containing one JAR each for Supplementaries 4.0.4, Just Enough Breeding 3.4.1 and Refined Types 1.0.3. The [integration record](../archive/builds/BUILD-1.0.32/integration.json) lists the exact filenames. These three inputs are read as data and do not belong on the compiler classpath.

```sh
python3 -B -m tests.java --libs libraries --mods path/to/mods
```

The tests use temporary directories. They run offline and do not start a game or server. See [compatibility notes](COMPATIBILITY.md) for in-game checks.

## Source archive layout

The [archive list](../build-support/sources.json) uses the paths inside the published ZIP. The build maps these paths to their locations in this checkout. Only listed files enter the ZIP.

| Checkout | Source ZIP |
| --- | --- |
| [src/](../src) | `src/` |
| [archive/builds/](../archive/builds) | `BUILD-*/` |
| [archive/revisions/](../archive/revisions) | `REVISION-*.txt` |
| [archive/distribution-readme.txt](../archive/distribution-readme.txt) | `README.txt` |
| [build-support/source-manifest.json](../build-support/source-manifest.json) | `source-manifest.json` |
| [docs/notices/NOTICE-Clumps-updates.txt](notices/NOTICE-Clumps-updates.txt) | `NOTICE-Clumps-updates.txt` |

The [historical scripts](../archive) describe individual development stages. The root build is the supported way to compile the entire Companion.
