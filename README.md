# TrailRelay

An Android trail navigation app with USGS maps, GPX trails, and downloadable map coverage. Import a route or choose a community trail, save its maps, and use both without a network connection.

Requires Android 8.0 (API 26) or newer. No TrailRelay account or user API key required.

## Download

Find the latest release and available downloads on [GitHub Releases](https://github.com/AldogPlays/TrailRelay/releases).

## Screenshots

Click a screenshot to view it larger.

<table>
  <tr>
    <td align="center">
      <a href="docs/map-route.png">
        <img src="docs/map-route.png" alt="Map showing a trail route" width="260">
      </a>
      <br>
      <sub>Trail navigation</sub>
    </td>
    <td align="center">
      <a href="docs/route-details.png">
        <img src="docs/route-details.png" alt="Trail details and offline availability" width="260">
      </a>
      <br>
      <sub>Route details</sub>
    </td>
  </tr>
  <tr>
    <td align="center">
      <a href="docs/my-trails.png">
        <img src="docs/my-trails.png" alt="Saved trails" width="260">
      </a>
      <br>
      <sub>My Trails</sub>
    </td>
    <td align="center">
      <a href="docs/downloads-storage.png">
        <img src="docs/downloads-storage.png" alt="Offline map downloads" width="260">
      </a>
      <br>
      <sub>Offline maps and storage</sub>
    </td>
  </tr>
</table>

## What works today

- USGS / The National Map Aerial, Hybrid, and Topo maps with a remembered map choice.
- Foreground GPS location, North Up / Heading Up, follow, recenter, zoom controls, and a GPS speed HUD.
- Open either trail endpoint in an installed map app.
- A map-first Browse view of saved GPX trails, plus a selected-trail details sheet with neutral A/B route context and an overlapping-route chooser.
- Local GPX import and a persistent **My Trails** library.
- Community search, filtering, route preview, and GPX downloads.
- **Downloads & Storage** for route files and independent offline Aerial, Hybrid, and Topo packages, with progress, pause/resume, and separate removal.
- **Settings** with Keep screen awake, Heading offset for angled mounts, and an optional offline tile-coverage grid.
- No TrailRelay account, backend, or user API key required.

TrailRelay is Android-only, written in Kotlin with Android Views/XML and MapLibre Native. It supports Android 8.0 (API 26) and newer.

## Using it offline

Choose a map mode, open a locally stored trail, and choose **Download Map**. Review the coverage information and start the download. Wait for **Available Offline**, then check the trail with networking disabled before heading out.

New downloads follow a corridor around the GPX trail with about 1.5 km of surrounding context, at zooms 12–16. Large downloads are rejected before downloading. Choose each map mode separately. Hybrid downloads both Aerial and Topo tiles, so a long route may exceed the download limit in Hybrid even when it fits in Aerial. Older Hybrid packages remain listed in Downloads & Storage and do not provide coverage for the new blend. Map tiles outside the downloaded corridor or zoom range may need a network connection. An interrupted download can be resumed from Downloads & Storage.

## Release and safety

The current release is **0.4.0**. See the [release notes](docs/release-notes-0.4.0.md) and [GitHub Releases](https://github.com/AldogPlays/TrailRelay/releases).

TrailRelay is a solo project. Trail and catalog metadata may be incomplete, and downloaded coverage should be checked before relying on it remotely. You are responsible for checking trail legality, closures, land access, and safe navigation. Keep another navigation and safety option available; TrailRelay should not be your sole system in remote areas.

## Community trails and maps

Community trails are GPX-based. The public static catalog and trail data live in [TrailRelay-Trails](https://github.com/AldogPlays/TrailRelay-Trails), with the catalog hosted on GitHub Pages. The app searches and filters the catalog locally and saves downloaded GPX files for offline use.

Aerial uses `USGSImageryOnly` and Topo uses `USGSTopo`. Hybrid overlays the same USGS topographic tiles on the aerial imagery. The map chooser includes credits for USDA and USGS The National Map. See [The National Map](https://www.usgs.gov/programs/national-geospatial-program/national-map). TrailRelay is an independent project and is not endorsed by USGS.

## Building

Use Android Studio compatible with the project's Android Gradle Plugin (currently 9.4.1), and install Android SDK Platform 37 through SDK Manager. The Gradle daemon is pinned to **JDK 17** in `gradle/gradle-daemon-jvm.properties`; the wrapper is configured to provision that toolchain when needed. Initial setup and dependency downloads require internet access.

```sh
git clone https://github.com/AldogPlays/TrailRelay.git
cd TrailRelay
```

Open the project in Android Studio and let Gradle sync finish. From the repository root:

```sh
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
```

On Windows, use `gradlew.bat`. The debug APK is written to:

```text
app/build/outputs/apk/debug/app-debug.apk
```

Development testing currently primarily uses a physical Android device. An emulator is not required for these JVM tests or the debug build. Successful compilation does not verify GPS or offline behavior on a device.

Validation runs locally; this repository has no GitHub Actions workflow, and GitHub Actions is disabled in the repository settings. Run the unit tests and debug build above before submitting changes. Release preparation also requires `./gradlew :app:assembleRelease` and `git diff --check`. For signing and physical-device upgrade checks, follow the [local release instructions](docs/releasing.md).

## Architecture

Source lives under `app/src/main/java/com/trailrelay/app/`:

| Area | Responsibility |
| --- | --- |
| `map/` | MapLibre Native map, bundled USGS style, and GPX overlay |
| `location/` | Foreground GPS updates |
| `trails/` | GPX parsing/import, My Trails, and local persistence |
| `trails/community/` | GitHub Pages catalog, local search/filtering, and GPX downloads |
| `offline/` | MapLibre offline regions, trail association, and download lifecycle |

GPX is the canonical trail geometry format. SQLite (`SQLiteOpenHelper`) indexes trail metadata; original GPX files remain in app-private persistent storage. A disposable app-private cache retains derived geometry for faster cold starts. MapLibre manages downloaded imagery in its offline database.

## Project philosophy

Keep trails local, avoid account requirements, and use portable GPX files that users own. Favor an uncluttered, map-first interface and small, verified milestones over large rewrites.

## Possible next steps

This roadmap is non-binding; priorities may change:

- UI/UX polish
- Trail catalog improvements
- Tracks and waypoints

## License

Copyright 2026 Jeffrey Conton.

TrailRelay source code is licensed under the [Apache License 2.0](LICENSE). The license text is reproduced from the [Apache Software Foundation](https://www.apache.org/licenses/LICENSE-2.0.txt). Third-party dependencies, imagery, and trail data retain their respective terms and attribution requirements.
