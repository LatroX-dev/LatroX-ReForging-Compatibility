# ReForging Companion 1.0.21 — Pack Settings & OmniWheel Sync

Adds the client-only NeoForge component `reforging_defaults_sync` on top of frozen Companion `1.0.20` (`d80322819435167b23ef5c965209ac7205e721942fb4ee7ba955d641be2edc35`).

## Purpose
- **Fresh installs:** Already seeded by `Configured Defaults`; Companion silently records `config/reforging-defaults-state.json` at the current revision and shows no popup.
- **Existing players upgrading to a new pack version:** Shows a one-time native Minecraft screen on the Main Menu with selective checkboxes per category (new keybinds, conflict fixes, smart OmniWheel profile merge, optional wheel cleanup) and hover diff previews.
- **Non-destructive & reversible:** Never overwrites customized player bindings or custom OmniWheel profiles; automatically backs up every modified file into `config/reforging-defaults-backups/<timestamp>/` before applying; reloads keybinds immediately in memory (`KeyMapping.resetMapping()` + `options.save()`) and relies on OmniWheel's live `pollExternalChanges()`.
- **Re-openable anytime:** Available via the `Pack Settings...` button in `Options` and via `/reforging defaults` (also wired into the ReForging Master Hub OmniWheel).

## Build
```bash
python3 installation/mod-updates-20261126/companion121/build_companion121.py \
  --output .local-build/mod-updates-20261126/companion121-dev1 \
  --java-home /opt/homebrew/Cellar/openjdk/25.0.2/libexec/openjdk.jdk/Contents/Home
```
