# Companion 1.0.10 development integration

This working overlay extends the immutable published Companion 1.0.9. It adds
an EMI plugin and client mixins for material recipe lookup. The pack supplies
`assets/reforging/emi/material_groups.json`; that resource is deliberately not
bundled in the Companion.

The same production build collects the guarded zombie-villager constructor
correction, safe client renderer registration, and client recipe lifecycle
integration from their separate sibling source directories. Only explicit own
production package prefixes and provider/mixin resources are accepted. The
private live-test fixture, counters, controllers and credentials are not inputs.

Amendments 3.0.2 changes the explosion selector and optional Farmer's Delight
mixin guards. Two own compatibility sources and their four baseline classes are
therefore explicitly replaced, with exact old source/class hashes checked by the
builder. Every other existing implementation class remains unchanged. The
original published Companion and third-party archives remain immutable.

The client overlay groups equivalent ordinary cooking, native shaped/shapeless
crafting and seven reviewed machine recipe families. It retains recipe objects
and the original recipe manager, distinguishes explicit energy costs, quantities,
components, chances, catalysts and layouts, and leaves unsupported classes
separate. The display comparison ignores cooking XP/time, EnderIO alloy reward
XP, Infinity crusher duration and Oritech fragment-forge time. Time-dependent
energy totals can therefore differ inside one displayed group; no actual recipe
cost, reward or duration changes. Native class guards constrain the adapters to
independently reviewed code.

Build into a new output directory:

```sh
python3 installation/next-update-20261101/companion110/build_companion110.py \
  --base-dir .local-build/mod-updates-20261102/companion109-dev4 \
  --archives private/release-0.6.0/mod-updates/archives/new \
  --output .local-build/release-0.6.0/companion110-candidate1
```

The builder checks the published binary and source hashes, compiles only new
own Java sources, and preserves existing implementation classes except for the
four reviewed Amendments classes. Existing runtime resources stay byte-identical
except for appended client-mod/dependency and mixin metadata;
the early provider service retains all previous entries and appends the new ones.
Outer archive version and nested-archive metadata change to 1.0.10; the complete
source inventory includes every new component. Dependency archives are compile
inputs only. `classpaths.json` records the exact compilation classpath, and
`build-report.json` records preservation checks and artifact hashes.

Compilation is not behavioral or live acceptance. The builder does not access an instance,
launch Minecraft, execute tests, install the artifact or publish a release.
The earlier focused constructor acceptance applies to that isolated correction,
not to all changes in the assembled candidate. During the next authorized test
pass, validate transformations and server exclusion, all affected entity
renderers, EMI navigation and grouping, rapid world leave/rejoin during indexing,
resource reload, saved data and normal shutdown.
