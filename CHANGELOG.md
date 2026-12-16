Server admins can now keep the area of chosen server profiles scanned for everyone: the server scans it from the time it starts, whether anyone is looking or not, so players no longer scan the same area again every time they log in. "Eater area" there highlights the blocks of the server's list, not of each player's own settings. Update PeriScan on the server and in your game together: with different versions, your game scans by itself. A few settings are now fixed: if `config/periscan-server.json` still has `obsidian_prediction.origin_y`, rename it to `sweeper_y`, as it is no longer read.

### Added
- Add `shared_scan` to `config/periscan-server.json`. `profiles` lists the server profiles whose whole area the server scans at every height when it starts, and keeps up to date as blocks change, including the obsidian prediction. Each player scanning the same area gets "Eater area" and the prediction from that scan, cut to their own trench widths, scanned height and which zones are enabled; only the chunks around the trenches are scanned for them. `blocks` and `waterlogged` set what "Eater area" highlights there (by default the blocks of the settings' "Eater area" but kelp); the chat says when a scan uses the server's list
- Keep the profiles listed in `shared_scan.profiles` from being removed for going unused
- Work the shared scans out again after a `/reload` of data packs, as tags may match other blocks. Report entries of the server's list that are neither blocks nor tags, and tags the world does not have, in the server log and in the chat of a player who scans the area

- Add the special tag `#periscan:unblastable`: every block no TNT explosion can break, such as obsidian, crying obsidian, ender chests, vaults, trial spawners, reinforced deepslate, anvils and end portal frames

### Changed
- "Eater area" highlights `#periscan:unblastable` and kelp by default, in place of the five blocks it listed: crying obsidian, anvils, end portal frames and the other blocks TNT cannot break are now highlighted too. Settings saved before keep their list; replace its five blocks with `#periscan:unblastable` to get the new ones
- The obsidian prediction of a shared scan is worked out for the whole profile, trenches included. Once the trenches are dug, the result inside the eater area is almost the same as before; before they are dug, or while they hold water, more lava near the trenches can be highlighted
- Scan faster and with less memory on the server, and send its results in far fewer bytes: chunks are read a palette entry at a time, the falling-block runs keep only the trenches' blocks, chunks without highlights are sent by the thousand in a few bytes, and a highlight takes a byte or so instead of eight. A large area the server shares reaches the players in seconds instead of minutes

### Removed
- Remove "Include trench area" from "Eater area": the eater area is always the inside of the area, trenches excluded
- Remove "Exclude push-destroyed blocks from waterlogged check" and "Waterlogged blacklist": "Include waterlogged blocks" always leaves out the blocks a piston push destroys, such as leaves, coral and dripstone, and no others
- Stop reading `obsidian_prediction.origin_y`, the name of `sweeper_y` up to 2.3.0. A config that still has it gets a warning in the server log for an unknown key, and `sweeper_y` is taken as `63`
