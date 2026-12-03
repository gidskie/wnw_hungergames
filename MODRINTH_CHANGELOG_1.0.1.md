## Hunger Games 1.0.1

### New events
- **Acid Rain** - the sky turns toxic. Every armor piece loses durability each second while you are outside. Players with no armor lose 0.5 HP per second instead. A roof overhead protects you.
- **Mutt Horde** - a pack of zombies, skeletons and spiders is unleashed on one random tribute. The whole server is told who is being hunted. The mobs vanish when the event ends, and each one drops a single random item: coal, iron, gold or (rarely) a diamond.
- **Extreme Hunger** - your hunger bar drains much faster than normal, so eat up.

### Improvements
- Every random event is now announced with a title, a chat description and a gameplay tip.
- Event lengths can be set per event (`events.durations`), and each new event has its own settings in `config.yml`.
- Mutt Horde mobs, drops, count and spawn distance are fully configurable.

### Changes
- Removed the slow-motion effect at the end of a match.

### Fixes
- Fixed Mutts and Mutt Horde mobs sometimes spawning inside the ground. They now spawn on solid ground near their target, which also works on caves, roofed maps and pasted maps.

### Updating
Your existing `config.yml` is not overwritten. To enable the new events, add `ACID_RAIN`, `MUTT_HORDE` and `EXTREME_HUNGER` to `events.enabled-events`, or delete the file and let a fresh one generate.
