## Hunger Games 1.2.0

### Lobby items and voting
- Players in the waiting lobby now get **hotbar items**:
  - **Vote Map** - vote for a specific arena or for a random map.
  - **Vote Mode** - vote for Solo or Teams.
  - **Bed** (last slot) - leave the lobby.
- When the countdown ends the votes are counted and the result is announced: which **map won** (with the vote counts) and whether **Solo or Teams** won, including how many players voted for each.
- Ties are decided randomly. With no votes, a random arena is chosen (never the one that was just played) and the default mode from the config is used.

### Teams
- In team mode, players are now **split evenly** between the teams (team sizes differ by at most one) and teammates spawn next to each other.

### PlaceholderAPI support
- New placeholders for scoreboards, tab lists and leaderboard holograms:
  - `%hungergames_kills%` - a player's total kills
  - `%hungergames_wins%` - a player's total wins
  - `%hungergames_deaths%`, `%hungergames_games%`, `%hungergames_survival_best%`, `%hungergames_survival_total%`
  - Leaderboards: `%hungergames_top_kills_1_name%`, `%hungergames_top_kills_1_value%` (also `wins`, `survival`, `games`, `deaths`; positions 1-100)

### Config
- **Automatic config updates**: when you update the plugin, your `config.yml` is backed up (`config-backup-...yml`), all your values are kept and any new options are added with their comments. No more deleting the config after an update.
- New `voting` section: `voting.map` and `voting.mode` turn each vote on or off. `game.mode` is the default when nobody votes.

### Updating
Just replace the jar and restart. Your `config.yml` is updated automatically and a backup of the old one is saved next to it. Heads up: the very first start with this version also fixes old configs (the three newer events are added to `events.enabled-events`, and old cornucopia tiers are replaced with the percentage-based defaults).
