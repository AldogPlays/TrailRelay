# TrailRelay review guide

Review changes against the relevant sections. Start with [domain language](GLOSSARY.md)
and consult [map dependencies](docs/agents/maps.md) for style or coverage changes.

## Scope and structure

- Keep the primary journey short. Grant location, see USGS Aerial, open a
  trail, download its coverage and navigate offline. Favor simple defaults
  over GIS controls.
- Give each change a measurable outcome. Leave unrelated redesigns and
  speculative abstractions out. Keep map, location, trail and offline
  responsibilities small and clear. Prefer Android and JDK APIs. Explain why
  existing Android, JDK and MapLibre capabilities fall short before adding a
  dependency. Avoid Hilt, Dagger and layers that only forward calls.
- Review asynchronous actions across screens. Progress, errors and available
  actions should agree with what a tap will do. Check delayed callbacks,
  repeated taps, interrupted downloads and returning to a screen.

## Trails and persistence

- GPX is canonical. Store originals as ordinary persistent app-private files.
  Use SQLiteOpenHelper for metadata and indexes. A derived geometry cache
  must be disposable. Keep GPX XML out of database blobs. Do not introduce
  Room or another ORM without an explicit request.
- Parse normal tracks, segments and points into the shared Trail model. Support
  useful metadata such as name, description and elevation. Keep proprietary
  extensions out of the default path.
- IMPORTED trails come from the local picker. COMMUNITY trails come from the
  static TrailRelay-Trails catalog, with hosted GPX, local search and filters.
  Keep the experimental USGS trails overlay separate from the catalog.
- Use a valid local Route File immediately for map display. A Community Preview
  is transient. Saving uses TrailStore. Keep local metadata, route files and
  downloaded coverage useful without an account or connection.
- Use MapLibre offline regions around GPX geometry. Keep Route Files and each
  Offline Map Package independently manageable, including sizes where known,
  progress, pause, resume and removal. Check the consequences of losing either
  resource while keeping the other.

## Navigation and layout

- Map is Home. Start in Browse with saved trails. Selecting one trail hides
  unrelated overlays. A Community Preview uses the same selection experience
  without claiming the route is saved. Offer a chooser for overlaps and keep
  selection accessible through lists.
- Preserve initial centering, location, manual panning, recenter and follow.
  Keep the map edge-to-edge. Inset overlay controls and account for neighboring
  controls and system bars.
- Use the Explore modal bottom sheet for Map, My Trails, Community,
  Downloads & Storage and Settings. A drawer or hamburger requires an explicit
  product decision. Keep awake, heading offset and offline coverage diagnostics
  belong in Settings.
- Use the persistent edge-attached selection sheet. Start collapsed, size
  details to content up to about half the usable height, then scroll inside.
- Use the shared Material 3 toolbar and content shell for list and detail
  screens. Extend app-bar surfaces through the status bar and apply insets
  once. Avoid spacer views. In Community keep the toolbar fixed and let the
  compact Search + Filter row scroll away with results.
- Use shared spacing resources, effective touch targets of at least 48dp and
  visible feedback throughout long-running actions.
