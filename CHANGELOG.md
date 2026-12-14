The "Trench bottom" zone now stays just above the bedrock, and the "Scan on" setting is gone: the server scans whenever it has PeriScan. The scanned height defaults to Y = -59 up to 319 now, but settings already saved keep the old values (128 and -2032); to use the new ones, set them in the settings.

### Added
- Add "the server is predicting obsidian" above the hotbar while the server works out the obsidian prediction, with the Y of the highest layer of the pass it is on. Needs this version on both the server and your game
- Add a chat message when the server has scanned the whole area: "the scan is finished", with how many seconds the scan took

### Changed
- Change the defaults of "Maximum scanned Y" to 319 and "Minimum scanned Y" to -59. Settings already saved keep their values
- Make the "Trench bottom" zone always the two layers just above the bedrock (Y = -59 and -58 in the Overworld, Y = 5 and 6 in the Nether), instead of the lowest two layers of the scan. Raising "Minimum scanned Y" no longer moves it, and other dimensions no longer have it

### Removed
- Remove the "Scan on" setting. The server scans when it has PeriScan, and your game scans when it does not
