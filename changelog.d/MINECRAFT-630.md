bump: minor

### Changed
- Underground/overhang smoothing no longer stops 48 blocks below the natural surface or after
  the sixth transition in a column. Every eligible exposed cave floor/ceiling and overhang is now
  scanned across the full dimension height, from its own min to max build limit, including deep
  caves and high detached/floating terrain. Bedrock, structure protections, material/support
  rules, chunk-seam consistency, fresh-chunks-only behaviour and the opt-out are unchanged; air,
  fluid and unsupported material are still never converted.
