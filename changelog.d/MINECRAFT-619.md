bump: minor

### Added
- Underground smoothing: exposed cave floors and overhangs' ceilings now get the same
  1-block-step smoothing the surface already had, bounded to 48 blocks below the natural surface
  and 6 transitions per column so a cavern-riddled column cannot make chunk generation arbitrarily
  expensive. A neighbouring column only contributes to the averaging kernel when it has a
  comparable transition nearby; otherwise the column is left alone rather than smoothed toward
  unrelated terrain.
- Worldgen smoothing (surface and underground) now reaches every dimension unconditionally --
  Overworld, Nether, End, and any custom/private dimension, regardless of what its biomes are
  tagged. This runs from a runtime `ChunkEvent.Load`/level-tick hook (`SmoothSlopesListener`)
  rather than a datapack-driven, biome-tag-gated worldgen `Feature`: a data-driven biome modifier
  only ever reaches a biome a datapack explicitly tags, which left a custom/private dimension
  whose biomes carry none of the vanilla category tags unsmoothed. The actual smoothing decisions
  (`ChunkSmoothing`, formerly `SmoothSurfaceFeature`) are unchanged; only the trigger is new.
- End stone smooths like every other registered material, via Layered Slopes' `LAYERED_END_STONE`
  (MINECRAFT-617).
- Structure-footprint protection, per piece (not one box for the whole structure, the same
  MINECRAFT-500 live-investigation fix as the surface pass's own history): a structure's footprint
  now also protects its underground smoothing, and an unresolved referenced structure fails the
  whole chunk closed rather than risking a partial smooth.

### Changed
- Bumped the layered-slopes dependency to v0.4.0 (MINECRAFT-617) for `LAYERED_END_STONE` and the
  gravity/support reaction every layered material now gets from `GravityLayeredBlock`.
- `SmoothSurfaceFeature` is gone; its logic lives in `ChunkSmoothing` now, called from
  `SmoothSlopesListener`'s runtime hook instead of a registered worldgen `Feature`. There is no
  longer a `smoothslopes:smooth_surface` registry id at all.
