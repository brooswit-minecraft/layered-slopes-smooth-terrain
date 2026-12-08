bump: patch

### Fixed
- `SmoothSlopesListener`'s bounded per-tick queue could still process (or, if skipped, permanently
  drop) a queued chunk that unloaded again before its turn -- processing it anyway forced a reload
  from the main thread, recreating the ServerHangWatchdog risk this listener exists to avoid, while
  dropping it meant a genuinely new chunk could go unsmoothed forever. A queued position is now
  only smoothed while its chunk is actually loaded; one still unloaded goes back on the queue
  (never dropped) and is retried whenever it next becomes loaded, new generation or an ordinary
  reload alike. How many positions are even checked for readiness per tick is itself bounded
  separately from how many are actually smoothed, so a large backlog of still-unloaded chunks
  cannot make a tick expensive either. A level's queue is also dropped entirely when that level
  unloads (including server shutdown), so nothing lingers referencing a level that no longer
  exists.
