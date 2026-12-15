### Fixed
- Keep the scan when the settings screen is saved with only colors or which highlights are shown changed. The obsidian prediction is not worked out again either, so turning "Show the prediction" back on shows it right away
- Fix lava removed while the server works out the obsidian prediction being highlighted again when it finishes
- Fix a lag spike on the server each time it starts working out a part of the obsidian prediction: it copied the part's blocks on the server thread, which took 10 to 20 ms even with the default settings
- Fix the usage guide, which said the server reads `config/periscan-server.json` when it starts: an edited file applies from the next scan started, without a restart
