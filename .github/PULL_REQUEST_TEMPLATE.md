## What changed

<!-- One paragraph: behavior change, not file list. -->

## Affected parts

<!-- e.g. client, server, both; which Minecraft versions if not all. -->

- [ ] No network payload change (or: `ProtocolPayload.VERSION` bumped, see below)
- [ ] No saved file format change (or: its format version bumped, see below)
- [ ] `com.panyaaa256.periscan.api` unchanged (or: PeriWatch updated and released together)
- [ ] `CHANGELOG.md` and `CHANGELOG.ja.md` updated together
- [ ] `docs/usage.md` and `docs/usage.ja.md` updated together, when behavior or settings changed

## Verification

<!-- Paste or link the results. For changes to scanning, rendering or the
     server, say which Minecraft versions were tried in game, and how. -->

```text
./gradlew build   # compiles and tests every Minecraft version, as CI does
```

## Compatibility change (when applicable)

<!-- What does an older client, server or file do with the new version, and
     the new version with old ones? Which test pins it? -->
