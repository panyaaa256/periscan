The server can now watch your perimeters while you are away: when TNT stops being primed, starts again, or obsidian forms from lava and water, it runs what you set up in its config, such as posting to Discord or running a command. On Minecraft 1.21.9 and newer, update PeriScan on the server and in your game together.

### Added
- Add `/periserver` for operators and the server console, to keep profiles on the server (saved in the world folder) and choose which ones the server watches. New profiles are not watched until `/periserver watch <name> on`
- Add watching on the server, set up in `config/periscan-server.json`, which is created from a template on the first start. It works with no players online. Three scenes can run actions (log, command, webhook): `tnt_stopped`, `tnt_resumed` and `obsidian_appeared`. Obsidian formed close together is reported once as a group, and only obsidian made from lava and water counts
- Add comparing a profile's schematic with the world, through panyaaa256's Servux, when chosen scenes happen (`verify` in the config). The result is a scene of its own, `verify_passed`, `verify_failed` or `verify_error`, and `max` sets how many differences of each kind still pass. It works with no players online
- Report the keys of the server config that PeriScan does not know, so a misspelt key does not go unnoticed
- Add webhooks that post a Discord embed by default, or any JSON or plain text body, so services other than Discord work too
