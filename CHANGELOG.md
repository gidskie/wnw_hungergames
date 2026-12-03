# Changelog

## 1.2.0
- **Lobby items**: players in the waiting lobby get hotbar items - Vote Map (slot 1), Vote Mode (slot 2) and a
  **bed in the last slot that leaves the lobby**.
- **Map voting**: vote for a specific arena or for a random map. The winner is announced with the vote counts;
  ties are broken randomly and "no votes" picks a random arena (never the one just played).
- **Mode voting**: vote for Solo or Teams. The result message shows how many players voted for each.
- **Even teams**: in team mode players are split evenly between the teams (sizes differ by at most one) and
  teammates spawn next to each other.
- **PlaceholderAPI support**: `%hungergames_kills%`, `%hungergames_wins%`, plus deaths, games, survival times and
  top-10 leaderboard placeholders (`%hungergames_top_kills_1_name%` ...).
- New `voting` section in `config.yml` (`voting.map`, `voting.mode`).
- **Automatic config updates**: when the plugin is updated, `config.yml` is backed up, your values are kept and new
  options are added with their comments (no more deleting the config after an update).

## 1.0.1
- New events: **Acid Rain** (armor durability loss per second; 0.5 hp per second if no armor), **Mutt Horde**
  (zombies/skeletons/spiders hunt one random tribute, announced to the server, vanish when the event ends,
  drop one random coal/iron/gold/diamond) and **Extreme Hunger** (hunger drains much faster).
- Every event is now announced in chat with a description and a tip, plus a title.
- Per-event durations (`events.durations`) and per-event settings in `config.yml`.
- Removed the slow-motion effect at the end of a match.
- Fixed Mutts and horde mobs spawning inside the ground: spawns now look for real standing room near the target
  (works for caves, roofed maps and pasted maps).

## 1.0.0
- Initial release.
