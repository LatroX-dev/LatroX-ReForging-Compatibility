ReForging Companion 1.0.33

Built specifically for LatroX's Xtreme - Tech ReForging:
https://www.curseforge.com/minecraft/modpacks/latroxs-xtreme-tech-reforging

This source collection contains 337 implementation Java files across 83 components.
source-manifest.json records each implementation source, its loader layer and
SHA-256, together with the component license inventory. Component notices and
licenses retain their original scope.

The distribution uses two native loader phases. Sources under src/early belong
to the outer FML library; sources under src/runtime belong to its embedded mod
JAR. The runtime metadata declares 25 component mod IDs. Use the bundled
manifests and metadata for the exact version, dependency and side declarations.

Rebuilding requires Java 25 and separately obtained Minecraft, NeoForge and
original mod dependencies. BUILD-* directories preserve the assembly history,
dependency fingerprints and isolated build/regression sources. This is a
complete implementation source collection, not a standalone Gradle project.

Rebuilding this release
-----------------------
Extract BUILD-1.0.33/rebuild.py and keep the sources ZIP intact. Use JDK 25
and obtain the previous Companion 1.0.32 binary separately. Provide the
dependencies listed in BUILD-1.0.33/classpath.json in a single directory.
The list includes the embedded MixinExtras library from NeoForge, the Fabric
resource loader from Forgified Fabric API and the NeoForge 26.x library from
Dynamic Nutrition. Each dependency is identified by its name and SHA-256.

python3 rebuild.py sources.zip previous.jar libraries output.jar

The script compiles both sets of changed sources, carries forward unchanged
entries from the previous release, checks all class and resource hashes and
writes a new output file. See source-manifest.json for the toolchain versions.
Earlier build scripts document the historical stages of the assembly.
