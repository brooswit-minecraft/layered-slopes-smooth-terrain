bump: minor

### Changed
- Underground/overhang smoothing no longer stops 48 blocks below the natural surface or after
  the sixth transition in a column. Every eligible exposed cave floor/ceiling and overhang is now
  scanned across the full dimension height, from its own min to max build limit, including deep
  caves and high detached/floating terrain. Bedrock, structure protections, material/support
  rules, chunk-seam consistency, fresh-chunks-only behaviour and the opt-out are unchanged; air,
  fluid and unsupported material are still never converted.
- The underground/overhang pass is now itself budgeted and resumable per chunk: each chunk's halo
  and column work is split into small per-tick slices (reusing the existing chunk-load queue to
  resume one not yet finished), so a single tall/custom dimension or transition-dense chunk can no
  longer make one tick's processing arbitrarily long.
