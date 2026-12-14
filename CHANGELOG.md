### Added
- While the server works out the obsidian prediction, the text above the hotbar says "the server is predicting obsidian", with the Y of the highest layer of the pass it is on. Needs this version on both the server and your game
- When the server has scanned the whole area, the chat says "the scan is finished" with how many seconds the scan took

### Changed
- "Maximum scanned Y" now defaults to 319 and "Minimum scanned Y" to -59. Settings already saved keep their values
- The "Trench bottom" zone is now always the two layers just above the bedrock (Y = -59 and -58 in the Overworld, Y = 5 and 6 in the Nether), instead of the lowest two layers of the scan. Raising "Minimum scanned Y" no longer moves it, and other dimensions no longer have it

### Removed
- The "Scan on" setting. The server scans when it has PeriScan, and your game scans when it does not
