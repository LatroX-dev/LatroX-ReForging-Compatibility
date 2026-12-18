# Companion 1.0.9 development overlay

This batch authorizes functional development only. Compilation is not a test,
native acceptance or release. Keep immutable published Companion 1.0.8 binary
and source archives unchanged.

Occultism 1.260.4 implements native server-generated Battlefield recipe sync,
a separate client recipe cache and logout cleanup. The old Companion transport
must not also register its payloads or listeners. The updated own constructor
recognizes six independently reviewed native class hashes and returns before
any legacy setup. The previous exact four-class legacy guard remains unchanged
for Occultism 1.259.0. Unknown changed code still fails closed. Metadata permits
the reviewed 1.259/1.260 API lines without promising future bytecode compatibility.

The optional pet conversion guard protects temporary Arcadia summons from
permanent Sophisticated Wolves conversion/capture. It is an independent runtime
component; the remaining Companion implementation stays byte-identical.

Build into a fresh directory:

```sh
python3 installation/mod-updates-20261102/companion109/build_companion109.py \
  --base-dir .local-build/release-0.4.1/companion108-candidate6 \
  --archives private/mod-updates-20261102/archives/new \
  --output .local-build/mod-updates-20261102/companion109-dev1
```

The builder verifies published base inputs, native synchronization hashes and
source ownership, compiles only the changed/new own runtime sources, and
preserves all unrelated runtime and early classes. Third-party implementation
classes remain external compile inputs and are never copied into the output.

After the user releases this batch, validate legacy/native synchronization
selection, changed-class rejection, actual Battlefield viewer rows after login
and reload, world switching and dedicated-server/client lifecycle. Validate the
pet guard with temporary and permanent pets, both interactions, and absent
optional mods. Native gameplay, final balance, documentation and publication
remain pending.
