![logo](https://cdn.modrinth.com/data/cached_images/0aae68db6938bfe24db89ae3227c3ad9d92551f3.png)
# Hunger Games
 
A complete **Hunger Games** minigame for Paper servers. Tributes gather in a waiting lobby, a **random arena** is chosen, and the last survivor wins. Between the cornucopia, a shrinking border, weather, random events and fallen-tribute Mutts, no two matches play the same.
 
Solo or teams. Unlimited arenas. Automatic map reset. Everything is configurable.
 
---
 
## Features
 
### The match
- **Shared waiting lobby**: `/hg join` sends players to one lobby. When the countdown ends, the winning arena is announced and shown on screen.
- **Classic flow**: freeze countdown on the tribute plates, grace period without PvP, then the games begin.
- **Timed matches**: 5 minutes by default, fully customizable.
- **Solo or team mode**, with friendly fire off by default. Teams are split **evenly** and teammates spawn next to each other.
- **Hidden name tags** by default (also customizable).
### Lobby items and voting
Everyone in the waiting lobby gets hotbar items:
 
| Slot | Item | Action |
|---|---|---|
| 1 | **Vote Map** | Vote for a **specific arena** or a **random map**. |
| 2 | **Vote Mode** | Vote for **Solo** or **Teams**. |
| Last | **Bed** | Leave the lobby. |
 
When the countdown ends, the plugin announces **which map won** and **whether Solo or Teams won**, including how many players voted for each. Ties are decided randomly, and with no votes a random arena is chosen (never the one just played).
 
### Arenas
- Create **as many arenas as you want**. Random picks never repeat the arena that was just played (can be turned off).
- Every arena has its **own center, border size and final border size**, or the border can **auto-fit** the arena area.
- **Automatic map reset**: only the blocks that changed are rolled back, spread over a few ticks. No server restart, no world copying.
### Shrinking border
The border closes in around the arena center. Players outside it take damage that **grows stronger the more the border closes**.
 
### Loot
- **Adaptive cornucopia**: loot improves by the **percentage of players still alive**, so a small lobby never gets end-game loot at the start.
- **Chest refills** across the map and the cornucopia at set times.
- **Fully customizable loot tables**: weights, amounts, enchantments and custom item names, all in the config.
### Airdrops
An airdrop lands every **30 seconds** (configurable) with a tinted **beacon beam** and a **global sound**. The beam disappears once the chest is emptied.
 
### Random weather
Each match starts with a random weather:
 
| Weather | Effect |
|---|---|
| ❄ **Winter** | Stay outside without a roof for 30s and you get Slowness. Stay out for 60s and you slowly freeze to death. |
| ⚡ **Thunderstorm** | Lightning can strike players in the open: -3 HP and each armor piece loses half its durability. |
| ☀ **Sunny** | A calm day. Nothing unusual happens. |
 
### Random events
Events start at random during the match and are always **announced with a title, a chat message and a tip**.
 
| Event | What happens |
|---|---|
| ☠ **Poisoned Waters** | Every body of water becomes deadly. |
| ☁ **Low Gravity** | Jump higher and fall slower. |
| ☾ **Blood Moon** | Night falls and Mutts gain Strength and Speed. |
| ✦ **Supply Surge** | All chests refill and a bonus airdrop lands. |
| ☣ **Acid Rain** | Armor loses durability every second outdoors. With no armor, you lose health instead. |
| ☠ **Mutt Horde** | Zombies, skeletons and spiders hunt one random tribute, announced to the whole server. They vanish when the event ends and drop coal, iron, gold or rarely diamonds. |
| ⚠ **Extreme Hunger** | Your hunger bar drains much faster. |
 
### Fallen tribute Mutts
When a tribute is eliminated, a hostile **Mutt** rises wearing their head and armor. It hunts the killer (and the killer's teammates in team mode). Defeat it to take the armor.
 
### Bounty hunter
The player with the most kills **glows for 10 seconds every minute**. Whoever kills them is rewarded with **Speed I and Regeneration I**.
 
### Death cam
When you are eliminated, you spectate your killer in **first person** with a replay bar before moving to normal spectator mode.
 
### Spectating, stats and leaderboards
- Anyone can watch a match with `/hg spectate`.
- Per-player stats and top-10 leaderboards for **kills, wins, best survival time, games played and deaths**.
### Polish
- Live sidebar scoreboard (tributes left, time, border, weather, next airdrop, current event).
- Titles, sounds and a cannon on every elimination.
- Winner fireworks.
- Players' inventory, location, health and game mode are **fully restored** when they leave.
- Customizable chat prefix using MiniMessage.
---
 
## Commands
 
### Players
| Command | Description |
|---|---|
| `/hg join` | Join the waiting lobby and vote for the map and mode. |
| `/hg leave` | Leave the lobby, match or spectator mode. |
| `/hg spectate [arena]` | Watch a match. |
| `/hg top [kills\|wins\|survival\|games\|deaths]` | Show the leaderboard. |
| `/hg stats [player]` | Show stats. |
| `/hg list` | Show the lobby and arena status. |
 
### Admins (`hungergames.admin`)
| Command | Description |
|---|---|
| `/hg setlobby` | Set the shared waiting lobby. |
| `/hg start` | Shorten the lobby countdown. |
| `/hg stop [arena]` | Force-end a running match. |
| `/hg reload` | Reload the config. |
| `/hg arena create\|delete <name>` | Create or delete an arena. |
| `/hg arena setcenter <name>` | Set the border and cornucopia center. |
| `/hg arena addspawn <name>` | Add a tribute plate (repeat for each one). |
| `/hg arena clearspawns <name>` | Remove all plates. |
| `/hg arena pos1\|pos2 <name>` | Set the arena area corners. |
| `/hg arena scan <name>` | Register every chest and barrel inside the area. |
| `/hg arena setborder <name> <size\|auto>` | Set the starting border size. |
| `/hg arena setfinalborder <name> <size\|auto>` | Set the final border size. |
| `/hg arena setspectate <name>` | Set the spectator spot. |
| `/hg arena info <name>` | Show the arena's setup status. |
 
---
 
## Quick setup
 
1. Drop the jar into `plugins/` and restart.
2. Stand in your waiting lobby: `/hg setlobby`
3. Build an arena and place chests in it, then:
   - `/hg arena create <name>`
   - `/hg arena setcenter <name>` in the middle of the map
   - `/hg arena addspawn <name>` on every tribute plate (at least 2)
   - `/hg arena pos1 <name>` and `/hg arena pos2 <name>` at opposite corners of the arena
   - `/hg arena scan <name>` to register the chests
4. Repeat for more arenas, then `/hg join` and play.
Chests close to the arena center (12 blocks by default) become **cornucopia chests**. All others are regular map chests.
 
---
 
## PlaceholderAPI
 
Install [PlaceholderAPI](https://modrinth.com/plugin/placeholderapi) and the placeholders register automatically. Perfect for scoreboards, tab lists and leaderboard holograms.
 
| Placeholder | Description |
|---|---|
| `%hungergames_kills%` | The player's total kills |
| `%hungergames_wins%` | The player's total wins |
| `%hungergames_deaths%` | Total deaths |
| `%hungergames_games%` | Games played |
| `%hungergames_survival_best%` | Longest survival, in seconds |
| `%hungergames_survival_total%` | Total survival time, in seconds |
| `%hungergames_top_<type>_<position>_name%` | Name of the player at that leaderboard position |
| `%hungergames_top_<type>_<position>_value%` | Value of the player at that leaderboard position |
 
`<type>` is `kills`, `wins`, `survival`, `games` or `deaths`, and `<position>` is 1-100. Example: `%hungergames_top_kills_1_name%` and `%hungergames_top_kills_1_value%` for a top-killer hologram.
 
---
 
## Permissions
 
| Permission | Default | Description |
|---|---|---|
| `hungergames.play` | everyone | Join, leave, spectate, stats and leaderboards. |
| `hungergames.admin` | op | Arena setup and game control. |
 
---
 
## Compatibility
 
- **Paper 26.1.2** and **Java 25** required.
- Purpur is built on Paper, so it is expected to work as well.
- **Spigot and Folia are not supported.**
- Optional: **Multiverse-Core** for arena worlds. The plugin keeps its own game modes while players are in a match.
- Optional: **TAB**. The plugin asks TAB to hide name tags during matches.
- Optional: **PlaceholderAPI** for stats and leaderboard placeholders.
---
 
## Configuration
 
Everything lives in one well-commented `config.yml`. When you update the plugin, the config **updates itself**: a backup is saved, your values are kept and new options are added automatically.
 
- Match length, countdowns, grace period, default mode and team size, voting on or off
- Border sizes and damage
- Loot tables and cornucopia tiers
- Refill times and airdrop timing
- Weather chances, event list and event durations
- Mutt health, damage and speed
- Bounty rewards
- Death cam and map reset speed
- Chat prefix
