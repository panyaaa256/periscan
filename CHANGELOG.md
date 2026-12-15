Server admins can now keep the area of chosen server profiles scanned for everyone: the server scans it from the time it starts, whether anyone is looking or not, so players no longer scan the same area again every time they log in. "Eater area" there highlights the blocks of the server's list, not of each player's own settings.

### Added
- Add `shared_scan` to `config/periscan-server.json`. `profiles` lists the server profiles whose whole area the server scans at every height when it starts, and keeps up to date as blocks change, including the obsidian prediction. Each player scanning the same area gets "Eater area" and the prediction from that scan, cut to their own trench widths, scanned height and which zones are enabled; only the chunks around the trenches are scanned for them. `blocks`, `waterlogged`, `waterlogged_exclude_push_destroy` and `waterlogged_blacklist` set what "Eater area" highlights there; the chat says when a scan uses the server's list
- Keep the profiles listed in `shared_scan.profiles` from being removed for going unused
- Work the shared scans out again after a `/reload` of data packs, as tags may match other blocks. Report entries of the server's list that are neither blocks nor tags, and tags the world does not have, in the server log and in the chat of a player who scans the area

### Changed
- The obsidian prediction of a shared scan is worked out for the whole profile, trenches included. Once the trenches are dug, the result inside the eater area is almost the same as before; before they are dug, or while they hold water, more lava near the trenches can be highlighted

The obsidian prediction no longer restarts when the settings screen is saved with only colors or which highlights are shown changed, and it no longer lags the server or highlights lava it removed. The highlights of falling-block runs keep up while a machine changes blocks, and server scans read chunks as the server holds them: a change made just before a chunk stopped being loaded is no longer missed.

### Fixed
- Keep the scan when the settings screen is saved with only colors or which highlights are shown changed. The obsidian prediction is not worked out again either, so turning "Show the prediction" back on shows it right away
- Fix lava removed while the server works out the obsidian prediction being highlighted again when it finishes
- Fix a lag spike on the server each time it starts working out a part of the obsidian prediction: it copied the part's blocks on the server thread, which took 10 to 20 ms even with the default settings
- Fix the usage guide, which said the server reads `config/periscan-server.json` when it starts: an edited file applies from the next scan started, without a restart
- Fix the highlights of falling-block runs not updating while a machine kept changing blocks in the trench, even for a block you broke or placed yourself, until `/peri scan reload`. Each change made the server work out the runs of its whole line again, across the area, and it could not keep up. It now works out only the part of the line around the change, and the lines in the order they changed
- Fix the server scanning a chunk as it was before its last changes, and keeping it so until those blocks changed again. This happened when the chunk had just stopped being loaded for players and had not been saved yet (for about 10 seconds, or as long as `/save-off` lasts). The server now reads such chunks as it holds them, without generating them or loading the chunks around them. The obsidian prediction reads chunks the same way, so it no longer misses blocks that changed while it was reading a chunk. While `/save-off` is on, the server unloads no chunks, so the chunks a scan reads stay in its memory until `/save-on` or `/save-all flush`
