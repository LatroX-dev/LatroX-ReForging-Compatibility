# Companion 1.0.4 final release overlay

This separate build preserves the immutable 1.0.4-r2 archives. It adds two guarded early processors and updates only two own Alex reload classes in the nested runtime. Third-party archives are never patched.

- Sodium: a prompt has no exposed widgets until both buttons exist; initialized buttons retain their identity, order and immutable list.
- Keyboard: key events delivered during the Minecraft constructor are discarded while its framerate tracker is absent. Normal input and foreign-window filtering retain their original behavior.
- Alex's Mobs: 1.3.2 relocates OctopusColorRegistry from alexthe666 to alexthe668. Whole-class normalized bytecode equivalence is verified. The existing live-atlas/reload implementation remains unchanged and is guarded against each reviewed original target hash.

Build with Python 3.11+ and JDK 25:

```sh
python3 -B tools/portable/companion_release.py --output .local-build/release-20261031/candidate --alex-jar /path/to/alexsmobsneoforge-26.1-1.3.2.jar
```

Use fresh output directories. `--build-only` creates a second archive for reproducibility comparison. Source ZIP includes all 109 production Java files and the complete prior build history plus this overlay's tests/build instructions.

The targeted checks load the final provider/runtime JARs, reproduce both original NPEs using actual method instructions with lightweight fixture dependencies, verify initialized behavior, idempotence and rejected structural drift, and run the real Mixin transformer for Alex 1.3.1/1.3.2 on CLIENT and SERVER. They do not substitute for actual game/UI/reload checks.

After the updated native TEST installation has a corresponding startup log, run the current-original metadata and real FML client/server checks:

```sh
python3 -B tools/portable/companion_release.py --output .local-build/release-20261031/candidate --check-discovery --mods /path/to/TEST/mods --discovery-log /path/to/TEST/logs/latest.log
```

The existing harness validates all 54 Companion dependency constraints against installed original metadata and cross-checks the native discovery log. The final candidate has 23 early providers, 24 processors and five runtime mixin configs. This command writes only into the existing build output, never into the TEST profile.

SimpleBackups AccessDenied and F3+L diagnostic export findings remain separate; no speculative patch or log suppression is included. Gameplay/UI/reload acceptance and publication are coordinated by the release operator. Both Windows profiles and permanent Mac TEST are preserved.
