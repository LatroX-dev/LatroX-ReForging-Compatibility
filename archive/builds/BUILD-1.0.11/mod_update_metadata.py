"""Update the pack's reviewed runtime dependency ranges."""


def adapt_runtime_metadata(runtime, sources):
    manifest = "META-INF/neoforge.mods.toml"
    source_path = "src/runtime/resources/" + manifest
    metadata = runtime[manifest]
    if sources[source_path] != metadata:
        raise ValueError("Companion runtime and source metadata differ")
    # The four changed Minecraft class patches from .124 through .126 are outside
    # the Companion transformer targets. FML, its dependencies and all coremods match.
    old_loader = b'"[26.1.2.124]"'
    if metadata.count(old_loader) != 9:
        raise ValueError("Expected nine legacy exact NeoForge dependencies")
    metadata = metadata.replace(old_loader, b'"[26.1.2.124,26.1.2.127)"')
    # The old component is an empty marker. Extra 0.0.9 checks Building Gadgets,
    # PacketWeave and OpenUI itself, so its dependency on Building Gadgets is authoritative.
    old_dependency = (
        '[[dependencies.reforging_bgextra_compat]]\n'
        'modId = "buildinggadgets2"\n'
        'type = "required"\n'
        'versionRange = "[26.1.2.1],[26.1.2.3]"\n'
        'ordering = "AFTER"\n'
        'side = "BOTH"\n\n'
    )
    edits = (
        (old_dependency, ""),
        ('versionRange = "[0.0.7],[0.0.8]"', 'versionRange = "[0.0.9,)"'),
        ("Pins the tested original Building Gadgets pair while a scoped native FML config override corrects Extra's stale version constraint.",
         "Building Gadgets Extra validates its native dependencies from version 0.0.9 onward."),
        # All six native Battlefield transport classes match 1.260.4 byte-for-byte.
        # The component still verifies their class digests before selecting the native path.
        ('versionRange="[1.259.0,1.261)"', 'versionRange="[1.259.0,1.262)"'),
    )
    for old, new in edits:
        expected = old.encode()
        if metadata.count(expected) != 1:
            raise ValueError(f"Expected one known Companion metadata entry: {old}")
        metadata = metadata.replace(expected, new.encode(), 1)
    runtime[manifest] = sources[source_path] = metadata
