Server admins can now keep the area of chosen server profiles scanned for everyone: the server scans it from the time it starts, whether anyone is looking or not, so players no longer scan the same area again every time they log in. "Eater area" there highlights the blocks of the server's list, not of each player's own settings.

### Added
- Add `shared_scan` to `config/periscan-server.json`. `profiles` lists the server profiles whose whole area the server scans at every height when it starts, and keeps up to date as blocks change, including the obsidian prediction. Each player scanning the same area gets "Eater area" and the prediction from that scan, cut to their own trench widths, scanned height and which zones are enabled; only the chunks around the trenches are scanned for them. `blocks`, `waterlogged`, `waterlogged_exclude_push_destroy` and `waterlogged_blacklist` set what "Eater area" highlights there (by default the blocks of the settings' "Eater area" but kelp); the chat says when a scan uses the server's list
- Keep the profiles listed in `shared_scan.profiles` from being removed for going unused
- Work the shared scans out again after a `/reload` of data packs, as tags may match other blocks. Report entries of the server's list that are neither blocks nor tags, and tags the world does not have, in the server log and in the chat of a player who scans the area

### Changed
- The obsidian prediction of a shared scan is worked out for the whole profile, trenches included. Once the trenches are dug, the result inside the eater area is almost the same as before; before they are dug, or while they hold water, more lava near the trenches can be highlighted
