The server now reads `config/periscan-server.json` again after it is edited, and a wrong obsidian prediction setting no longer stops the scans that ask for it. `obsidian_prediction.origin_y` is renamed to `sweeper_y`: a config that still has `origin_y` keeps working, but rename it.

### Added
- Add "Only highlight loaded chunks" to the general settings. When it is on, block highlights are drawn only in the chunks loaded in your game, and the others come back when their chunk loads. The unscanned chunk boxes are still drawn. Off by default

### Changed
- `config/periscan-server.json` is read again the next time one of its settings is used after it was edited, so turning the obsidian prediction on, for example, applies from the next scan started without restarting the server. A scan already running keeps the settings it started with
- `obsidian_prediction.tnt_y` up to 5 blocks lower or higher than its range is now taken with a warning in the server's log instead of refusing the scans that ask for the prediction. TNT primed too low is taken as exploding where it lands, and TNT primed too high as breaking no blocks
- When `obsidian_prediction` is on but set wrong, the server no longer refuses the scans that ask for the prediction: it scans without the prediction, and the chat shows what is wrong in yellow when the scan starts
- `obsidian_prediction.origin_y` is renamed to `sweeper_y`, and now described as the Y of the highest of the layers whose liquids the eater's sweeper clears. The value means the same as before. A config that still has `origin_y` is read as before, with a warning in the server's log to rename it
