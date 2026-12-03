# HungerGames 1.2.0 (PaperMC 26.1.2, Java 25)

Build:  `mvn clean package`  ->  target/HungerGames-1.2.0.jar  -> drop into /plugins
Optional: Multiverse-Core, TAB, PlaceholderAPI, Vault (soft dependencies).

## Setup (admin, `hungergames.admin`)
```
/hg setlobby                                  # the ONE shared waiting lobby (stand there)
/hg arena create <name>
/hg arena setcenter <name>                    # border center + cornucopia center
/hg arena setborder <name> <size|auto>        # start border size (auto = fits pos1/pos2 around the center)
/hg arena setfinalborder <name> <size|auto>   # size the border closes to
/hg arena addspawn <name>                     # stand on each tribute plate (repeat; in a circle, in order)
/hg arena pos1 <name>                         # arena bounding box corner 1 (stand there)
/hg arena pos2 <name>                         # arena bounding box corner 2
/hg arena scan <name>                         # registers every chest/barrel inside the box as loot chests
/hg arena setspectate <name>                  # optional spectator spot
/hg arena info <name>
```
Place chests anywhere in the arena. Chests within `cornucopia.radius` of the center are cornucopia chests.

## Player commands
`/hg join` (waiting lobby; a random arena is chosen when the countdown ends), `/hg leave`, `/hg spectate [arena]`,
`/hg top [kills|wins|survival|games|deaths]`, `/hg stats [player]`, `/hg list`

## Admin
`/hg start` (shortens the lobby countdown), `/hg stop [arena]`, `/hg reload`

## Lobby voting (1.2.0)
Players in the waiting lobby get hotbar items: slot 1 = Vote Map, slot 2 = Vote Mode, last slot = bed (leave).
Votes decide the arena (a specific arena or "random") and Solo/Teams when the lobby countdown ends.
Toggle with `voting.map` / `voting.mode`; `game.mode` is the default when nobody votes.

## PlaceholderAPI
```
%hungergames_kills%   %hungergames_wins%   %hungergames_deaths%   %hungergames_games%
%hungergames_survival_best%   %hungergames_survival_total%                (seconds)
%hungergames_top_<kills|wins|survival|games|deaths>_<1-100>_<name|value>%
```
