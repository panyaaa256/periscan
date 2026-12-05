The server can now watch your perimeters while you are away: when TNT stops being primed, starts again, or obsidian forms from lava and water, it runs what you set up in its config, such as posting to Discord or running a command. On Minecraft 1.21.9 and newer, update PeriScan on the server and in your game together.

### Added
- Add the `wait_ticks` action, which waits before the next action, e.g. for a backup running in the background
- Add `profiles.max_count` (100) to `config/periscan-server.json`: the most profiles `/peri add` can save on the server
- Add `on_error` to `config/periscan-server.json`: actions run when a task goes wrong, such as a command failing, a comparison with the schematic failing with no `verify_error` task or a webhook not being delivered, with `{error}` saying what happened
- `/peri add` also saves the profile on the server when it has PeriScan, and `/peri download <name>` copies a server profile into your game. `/peri list` shows both in separate sections. Server profiles unused for 20 days are removed, except watched ones and ones with a schematic
- Add `permissions` (`sync`, `manage`) and `profiles.expire_after_days` to `config/periscan-server.json`
- Add `/periserver` for operators and the server console, to keep profiles on the server (saved in the world folder) and choose which ones the server watches. New profiles are not watched until `/periserver watch <name> on`
- Add watching on the server, set up in `config/periscan-server.json`, which is created from a template on the first start. It works with no players online. Three scenes can run actions (log, command, webhook): `tnt_stopped`, `tnt_resumed` and `obsidian_appeared`. Obsidian formed close together is reported once as a group, and only obsidian made from lava and water counts
- Add comparing a profile's schematic with the world, through panyaaa256's Servux, when chosen scenes happen (`verify` in the config). The result is a scene of its own, `verify_passed`, `verify_failed` or `verify_error`, and `max` sets how many differences of each kind still pass. It works with no players online. `load_chunks` and `generate_chunks` load and generate the chunks of the placement that are not loaded or were never generated, before comparing them
- Report the keys of the server config that PeriScan does not know, so a misspelt key does not go unnoticed
- Add webhooks that post a Discord embed by default, or any JSON or plain text body, so services other than Discord work too
