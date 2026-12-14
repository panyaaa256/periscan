The server can now keep the profiles you add, so other players can download them. On Minecraft 1.21.9 and newer, update PeriScan on the server and in your game together. The eater area's "Minimum scanned Y" is now in the general settings, and a value set in 2.2.0 is not carried over: set it again there.

### Added
- `/peri add` also saves the profile on the server when it has PeriScan, and `/peri download <name>` copies a server profile into your game. `/peri list` shows both in separate sections. Server profiles unused for 20 days are removed
- Add `config/periscan-server.json`, created from a template on the first start, with `permissions.sync`, `profiles.expire_after_days` and `profiles.max_count` (100): who may keep profiles on the server, how long unused ones are kept, and how many `/peri add` can save
- Report the keys of the server config that PeriScan does not know, so a misspelt key does not go unnoticed
- Add the obsidian prediction: with PeriScan on the server, it highlights the lava sources a World Eater's water will turn to obsidian, pass by pass, so you can drain or cover them first. The server's admin turns it on and sets the eater's layers per pass, origin Y and TNT's Y in the new `obsidian_prediction` part of `config/periscan-server.json` (while the TNT's Y is missing or wrong, the server refuses the scans that ask for the prediction), and players turn it on in the new "Obsidian prediction" settings

### Changed
- Move "Minimum scanned Y" from the eater area settings to the general settings, next to "Maximum scanned Y". It now applies to every zone, and the trench bottom zone is the lowest two layers above it
