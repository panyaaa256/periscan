# Using PeriScan

[日本語](usage.ja.md)

PeriScan finds the blocks within a given area that keep a World Eater or trencher from working, and highlights them. Highlights are drawn through blocks, so you can remove buried chests and obsidian in advance. With Litematica, it can also place the schematics you use often in bulk, lined up with the area.

- [Getting started](#getting-started)
- [Registering an area](#registering-an-area)
- [Scanning](#scanning)
- [What gets highlighted](#what-gets-highlighted)
- [Showing and hiding highlights](#showing-and-hiding-highlights)
- [Settings](#settings)
- [Placing schematics](#placing-schematics)
- [Watching on the server](#watching-on-the-server)
- [Commands](#commands)
- [Troubleshooting](#troubleshooting)

## Getting started

1. Register the perimeter's area as a profile, with a name.
   ```
   /peri add <x1> <z1> <x2> <z2> <name>
   ```
2. Scan the profile's area.
   ```
   /peri scan start <name>
   ```
3. Remove the highlighted blocks. A highlight disappears by itself once its block is gone.

## Registering an area

Register an area with `/peri add <x1> <z1> <x2> <z2> <name>`. A registered area is called a profile.

### Coordinates

The coordinates are chunk coordinates. You can find the chunk you are in on the debug screen (F3). Press Tab while typing a coordinate to get the chunk you are standing in as a suggestion.

Give the two chunks at opposite corners of the perimeter's area, in either order. The smallest area is one chunk (16 × 16 blocks), and the largest is a square of 512 × 512 chunks (8192 × 8192 blocks).

### Names

Profile names can contain letters, digits and `_` `-` `.` `+`. They cannot contain spaces.

### Dimensions

A profile belongs to the dimension where you ran `/peri add`. You can only scan it and place schematics for it while you are in that dimension. PeriScan cannot be used in the End.

### Where profiles are saved

Profiles are saved per world (per server in multiplayer). `/peri list` lists the profiles you registered.

#### Sharing with the server

When the server also has PeriScan, `/peri add` saves the profile on the server too. Other players bring a server profile into their game with `/peri download <name>`.

- If the server already has a profile of that name, the profile is only added in your game, with a yellow warning.
- If your game already has a profile of that name, `/peri download` fails.
- `/peri list` shows your profiles and the server's in separate sections.
- `/peri remove` only removes the profile from your game. Server profiles that go unused for some days (20 by default) are removed by themselves. When the server also has PeriWatch, the profiles it watches or has a schematic for are kept.

Who can do this, how many profiles the server keeps and for how long are set in the server's `config/periscan-server.json`. The server creates it from a template when it starts, if it is missing.

| Key | Meaning |
|---|---|
| `permissions.sync` | The permission level needed to save profiles on the server with `/peri add`, see the server section of `/peri list` and use `/peri download`. `0` (everyone) by default |
| `profiles.max_count` | The most profiles `/peri add` can save on the server; `100` by default, `0` for no limit. Past it, profiles are only added in the player's game |
| `profiles.expire_after_days` | Days before an unused server profile is removed; `20` by default, `0` keeps them. Adding, downloading and scanning the area count as use |

A key PeriScan does not know is reported in the server log when the file is read, so a misspelt key does not go unnoticed. An edited file is read again the next time one of its settings is used, so the server does not need a restart: the obsidian prediction settings, for example, apply from the next scan started. A scan already running keeps the settings it started with, so start it again with `/peri scan reload`. When the server has PeriWatch, `/periserver reload` reads the file at once and shows the warnings.

Deleting a profile with `/peri remove <name>` also removes the schematics placed for it.

## Scanning

### Starting, stopping and scanning again

`/peri scan start <name>` starts scanning a profile's area. `/peri scan clear` removes the highlights and stops scanning. The profile is kept.

`/peri scan reload` rescans the profile you scanned last from scratch. It also resumes scanning the same profile after you have logged out.

### How the scan progresses

How chunks get scanned depends on whether the server has PeriScan. In singleplayer, the game's own server has PeriScan too, so the scan always progresses as when the server has it.

The server's PeriScan only counts when it is the same version as yours. When the versions differ, your game scans by itself and does not use the server's profiles, and the chat says so when you join.

#### When the server has PeriScan

The server scans every chunk of the area, including chunks no player has loaded. Until the scan is done, the bottom of the screen shows "the server is scanning - … chunks left", and a large orange box marks each chunk not scanned yet. To hide the boxes, turn off "Highlight unscanned chunks" in the settings. Once it is done, the chat says "the scan is finished" with how many seconds it took since the scan was started.

Runs of falling blocks are highlighted once the whole area has been scanned.

Chunks that are not generated yet are not scanned. When the scan is done, the chat says how many there are. Generate them, by going near them for example, then run `/peri scan reload`.

To scan a chunk no player has loaded, the server loads it for a moment, without generating it, and lets it go once it is scanned. While saving is turned off with `/save-off`, the server unloads no chunks, so the chunks it scanned stay in its memory until `/save-on` or `/save-all flush`. Scanning a large area during `/save-off` can take a lot of the server's memory.

#### When the server does not have PeriScan

A chunk is scanned when it loads in your game. While some chunks are not loaded yet, the bottom of the screen shows "… chunks not loaded yet", and a large orange box marks each of them. The boxes are hidden the same way as above.

A chunk is scanned once you get close enough for it to load.

### Areas the server scans for everyone

The server's admin can have the server scan the eater area of some server profiles for everyone, ahead of time. The server scans them when it starts, and keeps them up to date as blocks change, whether a player is looking or not. A server with no player on pauses after `pause-when-empty-seconds` (60 seconds by default), but not before these scans are done once, so the first player on after a restart does not wait for them. When you scan exactly the area of such a profile, "Eater area" and the obsidian prediction come from that scan, so they show up without waiting for the area to be scanned again. Only the chunks around the trenches are scanned for you.

- "Eater area" highlights the blocks of the server's list, not those of your settings. The chat says so when the scan starts.
- The trenches, the scanned height and which zones are shown follow your settings as usual. The server scans every column of the profile at every height, and sends each player the part their settings show.
- The obsidian prediction is worked out for the whole profile, trenches included. Once the trenches are dug, the result inside the eater area is almost the same as with the trenches left out. Before they are dug, or while there is water in them, more lava near the trenches can be highlighted, as the water in them is taken to flow in.
- Chunks that are not generated yet are read again whenever someone starts a scan of the area. As with any scan, generate them and run `/peri scan reload` to get them scanned.
- Once the area is scanned, changing only the settings of "Eater area", or turning the obsidian prediction on or off, does not rescan it: only "Eater area" and the prediction are sent again from that scan, and the trench highlights stay. Changing the trenches or the scanned height rescans the chunks around the trenches.

The admin lists the profiles in the `shared_scan` part of the server's `config/periscan-server.json`.

| Key | Meaning | Default |
|---|---|---|
| `shared_scan.profiles` | The names of the server profiles to scan for everyone. A listed profile is not removed for going unused | `[]` (none) |
| `shared_scan.blocks` | What "Eater area" highlights there, written as in the settings (see [Writing block lists](#writing-block-lists)) | `["#periscan:unblastable"]`: the default "Highlighted blocks" of "Eater area", without kelp (`minecraft:kelp` and `minecraft:kelp_plant`), as an ocean has it in most columns |
| `shared_scan.waterlogged` | Whether waterlogged blocks are highlighted too. Those a piston push destroys, such as leaves, coral and dripstone, never are | `true` |

An edit applies within a second, without restarting the server. The server starts scanning the profiles listed since, and scans again from scratch the profiles whose block list or obsidian prediction settings changed. A player looking at a profile scanned again keeps seeing the old scan, and the chat tells them to run `/peri scan reload`. A listed name the server has no profile of is reported in the server log, and the profile is scanned once someone adds it with `/peri add`. Entries of `blocks` that are neither blocks nor tags, and tags the world does not have, are reported in the server log when the scan starts, and in the chat of a player who scans the area. The log also says when the server starts scanning a profile, and how long it took. Reloading the data packs with `/reload` makes the server work the scans out again, as tags may match other blocks.

### When blocks change

Highlights follow block changes right away, including changes made by other players.

- When a highlighted block is replaced by something else, its highlight disappears.
- When a block that should be highlighted appears, such as obsidian formed by lava and water, it is highlighted right away.
- Runs of falling blocks are updated when one of their blocks is broken, or when falling sand and gravel land.

When the server has PeriScan, changes anywhere in the area show up, including changes in chunks you have not loaded. Your own changes take a moment longer to show, as they go through the server.

When the server does not have PeriScan, changes made while you were too far away to see them show up when you come back and the chunk loads again.

## What gets highlighted

### The four zones

The registered area is scanned in the four zones below. Each zone has its own block list and color in the settings.

```
                 North (-Z)
      +----------------------------+
      |TTTTTTTTTTTTTTTTTTTTTTTTTTTT|
      |TTTTTTTTTTTTTTTTTTTTTTTTTTTT|
      |TT                        TT|
West  |TT        E E E E         TT|    East
(-X)  |TT                        TT|    (+X)
      |TTTTTTTTTTTTTTTTTTTTTTTTTTTT|
      |TTTTTTTTTTTTTTTTTTTTTTTTTTTT|
      +----------------------------+
                 South (+Z)

  T = trench (12 wide at north and south, 3 wide at east and west; adjustable)
  E = eater area
```

| Zone | Where | Highlighted by default |
|---|---|---|
| One outside the trench | One line on each side of every trench: the line just outside the area, and the line just inside the trench | Sculk sensors, calibrated sculk sensors, lava |
| Inside the trench | The trenches, except the trench bottom's two layers while "Trench bottom" is on | Blocks pistons cannot push, fences and the like in certain lanes, runs of falling blocks (see the section below) |
| Trench bottom | The two layers of the trenches just above the bedrock | When turned on, everything except air and liquids |
| Eater area | The inside, trenches excluded | Blocks TNT cannot break (`#periscan:unblastable`: obsidian, ender chests, vaults, trial spawners, reinforced deepslate, …), kelp, waterlogged blocks |

### Scanned height

Every zone scans the layers from the "Minimum scanned Y" setting (default -59) up to the "Maximum scanned Y" setting (default 319). The scan never goes into the bedrock floor, below Y = -59 in the Overworld and Y = 5 in the Nether, whatever the minimum is. With the defaults, the Overworld is scanned from just above the bedrock to the top of the world.

The "Trench bottom" zone is always the two layers just above the bedrock: Y = -59 and -58 in the Overworld, Y = 5 and 6 in the Nether. Changing the minimum does not move them: with the minimum above them, only the ones still scanned are checked. Other dimensions have no trench bottom.

### What "Inside the trench" looks for

"Inside the trench" highlights these three kinds of blocks.

#### Blocks pistons cannot push

Obsidian, crying obsidian, respawn anchors, reinforced deepslate, unbreakable blocks and extended pistons, as well as chests, furnaces, spawners, sculk sensors and similar blocks. Bedrock is left out, as it is part of the terrain.

#### Blocks that change shape or state, in certain lanes

Walls, fences, glass panes and iron bars, and the blocks that change when they receive a redstone signal, such as doors, trapdoors, fence gates, pistons and redstone lamps. They are only highlighted in the 2nd, 5th, 8th, 11th … lane counted from the edge of the trench. In a trench that is 3 wide, they are never highlighted.

#### Runs of falling blocks

Places where sand, gravel, concrete powder and similar blocks line up 10 or more times along the length of the trench. The number can be changed in the settings. Air, liquids and blocks that pistons break are not counted, but they do not end a run either.

### Lava that will turn to obsidian

When a World Eater's blast opens a layer, water flows into it and turns the lava it touches into obsidian. With the "Obsidian prediction" settings turned on, PeriScan highlights the lava sources in the eater area this will happen to, so you can drain or cover them before the eater comes. It works only for scans of the Overworld, the only dimension where this happens, and needs PeriScan on the server, turned on there by the server's admin; the client alone shows nothing. When the server has it off, the chat says so once the scan is done.

The server's admin turns the prediction on and describes the eater in the `obsidian_prediction` part of the server's `config/periscan-server.json`. An edit applies from the next scan started, without restarting the server. A scan already running keeps the settings it started with, so start it again with `/peri scan reload`.

| Key | Meaning | Default |
|---|---|---|
| `obsidian_prediction.enabled` | Whether the server works out the prediction for the players who turn it on | `false` |
| `obsidian_prediction.layers_per_pass` | Layers the eater digs each time it passes (1–8) | `2` |
| `obsidian_prediction.sweeper_y` | The Y of the highest of the layers whose liquids the eater's sweeper clears | `63` |
| `obsidian_prediction.tnt_y` | The Y of the block the eater's TNT is primed in during its first pass (the Y F3 shows for that block). From `sweeper_y + 75` to `sweeper_y + 80`, that is 74 to 79 blocks above the top of the `sweeper_y` layer: the TNT falls freely and explodes after 80 ticks, about 73.5 blocks lower, so lower TNT lands before it explodes, and the blast of higher TNT reaches none of the layers. Up to 5 blocks lower or higher (`sweeper_y + 70` to `sweeper_y + 85`) is used with a warning in the server's log: lower TNT is taken as exploding where it lands, and higher TNT as breaking no blocks | None (`null` in the template) |

`tnt_y` has no default, as where the TNT is depends on how the eater is built: when you set `enabled` to `true`, set `tnt_y` too. While `enabled` is `true` and `tnt_y` is `null`, missing or out of its range even with those 5 blocks, the server logs what is wrong and scans without the prediction: the scans that ask for it highlight everything else as usual, and the chat shows what is wrong in yellow when the scan starts. Players with the prediction off scan as usual. Other values out of their range are logged and replaced by their default.

`layers_per_pass` and `sweeper_y` describe the eater, not only the prediction: [PeriWatch](https://github.com/panyaaa256/periwatch) reads them to check the eater pass by pass, even while `enabled` is `false`.

The server goes through the eater's passes from the `sweeper_y` layer down to "Minimum scanned Y", `layers_per_pass` layers at a time, with the TNT lowered along with the layers, so it is as high above them in every pass as in the first. For each pass it works out how deep the blast breaks each block, from the height the TNT falls from, then lets the water of the layers flow:

- Water flows 7 blocks sideways, and again from where it falls into an opened block below.
- Water that reaches a block with two water sources beside it and a solid block or a source below becomes a new source, as in the game, and flows 7 blocks from there.
- Lava already touching water (above or beside it) is highlighted too.
- Water falling into caves below the opened layers is not followed, so lava reached only that way is not highlighted.

The prediction is an estimate, worked out with these simplifications, and need not match what the eater does: it can miss lava that turns to obsidian, and highlight lava that does not.

A highlight disappears as soon as its lava is gone. When the blocks around it change, for example when you drain the water or cover the lava, that part is worked out again once the blocks there have stopped changing for a few seconds.

While the server works out a part of the prediction, the text above the hotbar says "the server is predicting obsidian", with the Y of the highest layer of the pass it is on. A large eater area is worked out part by part, so the Y starts again from the `sweeper_y` layer for each part. A server running PeriScan 2.4.0 or older does not send this.

## Showing and hiding highlights

Highlights can be hidden without stopping the scan, all of them at once or zone by zone. The scan goes on while they are hidden, so the highlights are up to date when you show them again.

Use "Show highlights" and "Show this zone" in the settings, or the keys below. The keys are in the "PeriScan" category of Options > Controls > Key Binds. None has a key assigned at first; assign the ones you want to use.

| Key | What it does |
|---|---|
| Open Settings | Opens the settings, like `/peri config` |
| Show/Hide Highlights | Hides or shows everything PeriScan draws. Same as "Show highlights" in the settings |
| Rescan | Same as `/peri scan reload` |
| Clear Scan | Same as `/peri scan clear` |
| Show/Hide One Outside the Trench | Hides or shows the highlights of that zone. Same as "Show this zone" in the settings |
| Show/Hide Inside the Trench | Same as above. Runs of falling blocks are hidden with it |
| Show/Hide Trench Bottom | Same as above |
| Show/Hide Eater Area | Same as above |

What you hide stays hidden after restarting the game, until you show it again.

A zone with "Scan this zone" turned off has nothing to highlight. Its key only tells you that the zone is not enabled.

## Settings

The settings screen opens with `/peri config`. With Mod Menu installed, the settings button of PeriScan in Mod Menu opens it too. Changes apply when you save them. If you are scanning and change a setting the scan's results depend on, the area is rescanned with the new settings. Colors and the settings for which highlights are shown apply without a rescan. In [areas the server scans for everyone](#areas-the-server-scans-for-everyone), so do the settings of "Eater area" and the obsidian prediction.

The settings screens need YACL. Without YACL, PeriScan still runs, with the default settings.

### General

| Setting | What it does | Default |
|---|---|---|
| North-south trench width | Width of the trenches at the north and south ends, in lanes (3–32) | 12 |
| East-west trench width | Width of the trenches at the east and west ends, in lanes (3–32) | 3 |
| Maximum scanned Y | The highest Y coordinate that is scanned, in every zone | 319 |
| Minimum scanned Y | The lowest Y coordinate that is scanned, in every zone. The bedrock floor is never scanned, whatever this is | -59 |
| Show highlights | Turn off to hide everything PeriScan draws, both the highlights and the unscanned chunk boxes. Scanning continues | On |
| Only highlight loaded chunks | Turn on to draw block highlights only in the chunks loaded in your game. The others come back when their chunk loads. The unscanned chunk boxes are still drawn | Off |
| Highlight unscanned chunks | Shows chunks that have not been scanned yet as boxes | On |
| Unscanned chunk color | Color of the boxes above | Orange |

### Zone settings

Each of the four zones has these settings.

| Setting | What it does |
|---|---|
| Scan this zone | Turn off to skip the zone. With every zone off, nothing is scanned |
| Show this zone | Turn off to hide the zone's highlights. The zone is still scanned |
| Highlight color | The zone's highlight color. White for every zone by default |
| Include waterlogged blocks | Also highlights waterlogged blocks, such as stairs with water in them. Blocks that pistons break, such as leaves, coral and dripstone, are not highlighted even when waterlogged |
| Highlighted blocks | The list of blocks to highlight. "Trench bottom" does not have it |

These settings are only in the zones listed.

| Zone | Setting | What it does |
|---|---|---|
| Inside the trench | Falling block run threshold | How many falling blocks in a row get highlighted (2–64, default 10) |
| Inside the trench | State-changing blocks (specific lanes only) | Blocks highlighted only in the 2nd, 5th, 8th, 11th … lane |

### Obsidian prediction

The settings of [lava that will turn to obsidian](#lava-that-will-turn-to-obsidian). The eater it is worked out for is set on the server.

| Setting | What it does | Default |
|---|---|---|
| Ask the server for it | Turn on to have the server work out the prediction, if it has it on | Off |
| Show the prediction | Turn off to hide the prediction. It is still worked out | On |
| Highlight color | The prediction's highlight color | Purple |

### Writing block lists

Put one of these on each line of a block list:

- A block ID, such as `minecraft:obsidian`
- A block tag, starting with `#`, such as `#minecraft:walls`
- One of PeriScan's special tags (see the table below)

| Special tag | Matches |
|---|---|
| `#periscan:immovable` | Every block pistons cannot push. Bedrock is not included |
| `#periscan:connecting` | Walls, fences, glass panes, iron bars and other blocks whose shape changes as they connect to their neighbors |
| `#periscan:redstone_reactive` | Doors, trapdoors, fence gates, copper bulbs, pistons, redstone dust/torches/lamps, dispensers, hoppers and other blocks whose state changes when they receive a redstone signal. Blocks that only send a signal, such as buttons and levers, are not included |
| `#periscan:unblastable` | Every block no TNT explosion can break, such as obsidian, crying obsidian, ender chests, vaults, trial spawners, reinforced deepslate, anvils and end portal frames. Bedrock is not included. The water of a waterlogged block is not counted: that is what "Include waterlogged blocks" is for |

The lists suggest block IDs and tags as you type. The world's tags are only suggested when you open the settings while in a world. You can still type anything.

Mistyped entries, such as IDs that do not exist, are ignored. They are listed in the top right corner of the screen. When you start scanning, the chat also warns "ignored invalid config entry" for each of them.

## Placing schematics

Every perimeter uses the same schematics in the same positions. Register in a schematic profile which schematics go where, and `/peri schematic place` places all of them at once. Litematica places them, lined up with a profile's area.

This feature needs Litematica. Everything else works without it.

Schematic profiles are shared by all worlds and servers. This differs from the profiles made with `/peri add`, which are saved per world.

### Saving your schematics

Save every schematic file like this:

- Put the origin on the perimeter's north-west corner block.
- Make the contents extend east (+X) and south (+Z) from the origin.

For parts that repeat on several sides, save only one of them and place it on more than one corner.

### Making a schematic profile

1. Make a schematic profile and open its settings. Any name works. Use `create` to make a new one, and `edit` to open one you already made.
   ```
   /peri schematic create <schematic profile>
   /peri schematic edit <schematic profile>
   ```
2. Under "Import schematics", add the files to use. The suggestions are the `.litematic` files in Litematica's schematics folder (usually `.minecraft/schematics`). Type to narrow them down, then click one.
3. Press "Save Changes". Each imported schematic now has its own section.
4. In each section, choose the corners to place the schematic on and its origin height. Then save again.

PeriScan copies the imported files into `config/periscan/schematics/<schematic profile>/`. After importing, you can move, rename or delete the original files.

A changed original is not picked up by the copy. Import the file again. A file with the same name replaces only the copy, and the section's settings are kept.

Files with the same name cannot be imported in one save, even from different folders. None of them is imported, and a message lists them. Rename one, or import them one save at a time. The one imported later then replaces the earlier one.

"Default origin Y" at the top of the settings is the origin height that newly imported schematics start with. Set it before importing, for example to 5 for a Nether profile.

To take a schematic out of the profile, turn on "Remove from profile" in its section and save. The copy in the profile is deleted too.

Sometimes a small change is all you need, as when making a Nether version of an Overworld profile. Then copy the profile with `/peri schematic copy <from> <to>`, and change the heights and corners in the copy.

### How each corner is placed

A corner is named by its X side and its Z side. For example, `+-` is the corner on the +X side and the -Z side.

| Corner | Where and how it goes |
|---|---|
| `--` | At the north-west corner, as saved |
| `+-` | At the north-east corner, flipped east-west |
| `-+` | At the south-west corner, flipped north-south |
| `++` | At the south-east corner, rotated 180° |

Flipping also swaps left and right in circuits. A circuit that is not symmetric may stop working when flipped. Rotating 180° reverses the direction a machine faces. When "Keep the saved orientation" is on in a schematic's section, it is placed without being flipped or rotated.

The origin height can be set per schematic. A newly imported schematic's origin height is the profile's "Default origin Y", which is -59 by default.

A schematic with no corner selected is not placed.

### After placing

The placed schematics appear in Litematica's placement list as `peri/<profile name>/…`. Their position is locked so they are not moved by accident.

Placing again for the same profile replaces what was placed before. If any file cannot be loaded, nothing is placed.

`/peri schematic clear <name>` removes a profile's placements. Deleting the profile with `/peri remove` removes them too.

Placements keep pointing at the copies in the schematic profile. So after removing a schematic or deleting a schematic profile, placements made from it can no longer be loaded in other worlds.

## Watching on the server

Watching the server's profiles while you are away, for TNT that stopped being primed or obsidian that formed, is done by PeriWatch, a separate mod for the server. The `/periserver` command comes with it too.

## Commands

| Command | What it does |
|---|---|
| `/peri add <x1> <z1> <x2> <z2> <name>` | Registers an area as a profile |
| `/peri remove <name>` | Deletes a profile, together with the schematics placed for it |
| `/peri list` | Lists your profiles, and in a separate section the server's when it has PeriScan |
| `/peri download <name>` | Copies a server profile into your game |
| `/peri scan start <name>` | Starts scanning a profile's area |
| `/peri scan clear` | Removes the highlights and stops scanning. The profile is kept |
| `/peri scan reload` | Rescans the profile you scanned last from scratch |
| `/peri schematic create <schematic profile>` | Creates a new schematic profile |
| `/peri schematic edit <schematic profile>` | Opens a schematic profile's settings |
| `/peri schematic place <name> <schematic profile>` | Places a schematic profile's schematics for a profile's area |
| `/peri schematic clear <name>` | Removes the schematics placed for a profile. The profile and the schematic profile are kept |
| `/peri schematic list` | Lists your schematic profiles |
| `/peri schematic copy <from> <to>` | Copies a schematic profile, together with its schematics, under a new name |
| `/peri schematic remove <schematic profile>` | Deletes a schematic profile, together with its copies of the schematics |
| `/peri config` | Opens the settings screen |

## Troubleshooting

| Message or problem | What to do |
|---|---|
| "all zones are disabled" | In `/peri config`, turn on "Scan this zone" for at least one zone |
| "profile '…' belongs to …" | Go to the dimension where you created the profile and try again |
| "a saved profile is available" | Run `/peri scan reload` in that dimension to resume scanning |
| "the server is scanning - … chunks left" | Wait. The server scans the rest of the area on its own |
| "… chunks of the region are not generated yet" | Generate those chunks, by going near them for example, then run `/peri scan reload` |
| "… chunks could not be read from the server's save" | The server log says which chunks and why. Their save data may be corrupted |
| "the server keeps this area scanned for everyone" | Not an error: "Eater area" highlights the blocks of the server's list. The server's admin sets them in `shared_scan` of `config/periscan-server.json`. See [Areas the server scans for everyone](#areas-the-server-scans-for-everyone) |
| "the server changed or stopped its scan of this area for everyone" | Run `/peri scan reload` to scan the area as the server has it now |
| "… chunks not loaded yet" | Go near the orange boxes, and those chunks are scanned once they load. This is shown when the server does not have PeriScan |
| No highlights although a scan is running | Check "Show highlights" and "Show this zone" for each zone in the settings. They may still be hidden with a key |
| "… is not enabled" when pressing a zone's key | Turn on "Scan this zone" for that zone in the settings |
| "YetAnotherConfigLib (YACL) is not installed" | Install YACL to open the settings screens. Until then, the default settings are used |
| "litematica is not installed (or is an incompatible version)" | Install Litematica, or update it to the version for your Minecraft version |
| "no schematic profile named …" | Create it with `/peri schematic create <schematic profile>`, or check the name with `/peri schematic list` |
| "… has nothing to place" | Import schematics with `/peri schematic edit` or `create`, and select at least one corner |
| "import failed" | Check that the file is in Litematica's schematics folder and that its name ends in `.litematic` |
| "failed to load …" | Check that the file is not corrupted and that Litematica can open it |
| Highlights are invisible with shaders on | Update Iris to its latest version |
