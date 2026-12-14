### Added
- Add "Only highlight loaded chunks" to the general settings. When it is on, block highlights are drawn only in the chunks loaded in your game, and the others come back when their chunk loads. The unscanned chunk boxes are still drawn. Off by default

### Changed
- `config/periscan-server.json` is read again the next time one of its settings is used after it was edited, so turning the obsidian prediction on, for example, applies from the next scan started without restarting the server. A scan already running keeps the settings it started with
