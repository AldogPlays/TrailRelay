# Changing USGS maps

Start at [MapMode.kt](../../app/src/main/java/com/trailrelay/app/map/MapMode.kt).
Each mode connects a saved preference ID, a bundled style URI, its raster source
IDs and a credit. Follow the URI into [the assets](../../app/src/main/assets)
for the tile templates, zoom limits, layer order, attribution and paint.

Aerial is the default. Hybrid draws Topo over Aerial. The two layers use the same
services as the standalone modes. The former single-service Hybrid is retired.

## When a map is blank

1. Compare the same area and zoom in all three modes. Run the optional online
   check in [validation](validation.md) to distinguish an unavailable service
   from a local rendering problem. A sample tile only proves that location loaded.
2. Check the source IDs against `TrailMap.kt` in the same directory as
   `MapMode.kt`. The map listens for tile events from those IDs. A loaded
   style or a successful tile from one source cannot prove both layers rendered.
3. Check the chooser in `MainActivity.kt` and the credit strings in
   [strings.xml](../../app/src/main/res/values/strings.xml) alongside each
   source's attribution.

## When a style changes

Trace these files in [offline/](../../app/src/main/java/com/trailrelay/app/offline)
before changing an asset name or what a download contains.

- **Identity.** Keep the mode ID stable for preferences. MapLibre persists the
  style URI in the region definition. If existing tiles cannot satisfy a new
  style, give it a new URI. Check `OfflineMetadata.identifyStyle` and
  `OfflineDownloads` when restoring regions. Legacy `asset://usgs_hybrid.json`
  packages stay visible and removable. They cannot supply current Hybrid
  coverage. Preserve safeguards for unknown regions.
- **Activation.** `OfflineActivation.kt` seeds the exact bundled style in
  MapLibre's cache for creation and resume. Keep the asset and URI aligned.
- **Size and coverage.** `OfflineCorridor.kt` scales the tile estimate by the
  mode's raster source count. Hybrid costs two tiles per grid cell. The
  current limit rejects estimates of **5,500 tiles or more**, including
  exactly 5,500. Check
  `OfflineCoverage.kt`, `OfflineLibraryState.kt` and the coverage overlay
  when changing package eligibility or zoom limits.

Run the raster style, offline metadata, activation, corridor and coverage tests
through local verification. On a phone, compare all modes online, interrupt and
resume a small Hybrid download, restart offline and pan inside coverage at zooms
12–16. If a legacy package is available, verify its separate listing and removal
without losing the route or the new package.
