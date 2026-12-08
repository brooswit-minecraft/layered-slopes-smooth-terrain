bump: minor

### Added
- Underground smoothing: exposed cave floors and overhangs' ceilings now get the same
  1-block-step smoothing the surface already had, bounded to 48 blocks below the natural surface
  and 6 transitions per column so a cavern-riddled column cannot make chunk generation arbitrarily
  expensive. A neighbouring column only contributes to the averaging kernel when it has a
  comparable transition nearby; otherwise the column is left alone rather than smoothed toward
  unrelated terrain.
- Worldgen smoothing (surface and underground) now also applies in the Nether and the End, and in
  any compatible custom/private dimension whose biomes carry the matching vanilla category tag, not
  just the Overworld.
- End stone smooths like every other registered material, via Layered Slopes' `LAYERED_END_STONE`
  (MINECRAFT-617).

### Changed
- Bumped the layered-slopes dependency to v0.4.0 (MINECRAFT-617) for `LAYERED_END_STONE` and the
  gravity/support reaction every layered material now gets from `GravityLayeredBlock`.
