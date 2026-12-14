The server can now keep the profiles you add, so other players can download them. Update PeriScan on the server and in your game together. Minecraft 1.20 to 1.21.8 no longer get updates: 2.2.0 stays the last version for them. The eater area's "Minimum scanned Y" is now in the general settings, and a value set in 2.2.0 is not carried over: set it again there.

### Added
- `/peri add` also saves the profile on the server when it has PeriScan, and `/peri download <name>` copies a server profile into your game. `/peri list` shows both in separate sections. Server profiles unused for 20 days are removed
- Add `config/periscan-server.json`, created from a template on the first start, with `permissions.sync`, `profiles.expire_after_days` and `profiles.max_count` (100): who may keep profiles on the server, how long unused ones are kept, and how many `/peri add` can save
- Report the keys of the server config that PeriScan does not know, so a misspelt key does not go unnoticed
- The server tells your game the version of its PeriScan when you join. When it is not the same as yours, your game scans by itself and keeps its profiles to itself instead of sending what the server could not read, and the chat says so. A game from before this check (2.2.0 and older) does not know of it and can still be disconnected by a newer server, so update your game along with the server
- Add the obsidian prediction: with PeriScan on the server, it highlights the lava sources in the eater area that a World Eater's water will turn to obsidian, pass by pass, when you scan the Overworld, so you can drain or cover them first. It is an estimate, and can be off either way. The server's admin turns it on and sets the eater's layers per pass, origin Y and TNT's Y in the new `obsidian_prediction` part of `config/periscan-server.json` (while the TNT's Y is missing or wrong, the server refuses the scans that ask for the prediction), and players turn it on in the new "Obsidian prediction" settings

### Changed
- Move "Minimum scanned Y" from the eater area settings to the general settings, next to "Maximum scanned Y". It now applies to every zone, and the trench bottom zone is the lowest two layers above it

### Removed
- Stop updating PeriScan for Minecraft 1.20 to 1.21.8. PeriScan 2.2.0 is still there for them, on Modrinth and on GitHub
