# Validating TrailRelay

Use the repository root. Follow [setup and local checks](../../README.md#building)
for SDK installation, the optional hook and the expected debug APK.
[AGENTS.md](../../AGENTS.md) controls device and Git authorization.
The doctor, verification command and pre-push hook use the same optional
`.env.android` settings as `./tools/gradle`. Keep them in this checkout
and use persistent paths outside temporary directories.

## Choose the check

| Change | Commands or checks |
| --- | --- |
| Documentation only | Resolve links, verify claims against the repository and check formatting and whitespace. |
| Local setup | `./tools/doctor` checks JDK 17, the SDK platform and executables, then asks the wrapper to configure the app. |
| Kotlin iteration | `./tools/gradle :app:compileDebugKotlin` and a focused test such as `./tools/gradle :app:testDebugUnitTest --tests '*MapSelectionStateTest'`. |
| Resources, manifest or Gradle | `./tools/gradle :app:assembleDebug` or the full verification below. |
| Shell commands and hook | `./tools/test-commands` runs isolated success and failure cases. |
| Milestone | `./tools/verify` checks working and staged diffs, unit tests, lint and debug assembly. Inspect new untracked files separately. |
| Release preparation | Also run `./tools/gradle :app:assembleRelease` and follow [releasing](../releasing.md). |

With cached dependencies, `./tools/verify --offline` keeps Gradle offline.
The diagnostic tries `aapt2 version` from the SDK. On hosts such as NixOS,
an executable can exist but fail to load its native libraries. A warning
here calls for checking the host runtime. Gradle can use a separate AAPT2,
so confirm the actual build with `./tools/verify`. Keep local SDK paths,
native tool overrides and caches out of Git.

[The lint baseline](../../app/lint-baseline.xml) records five existing errors
in themes, row comparisons and image tinting. New errors fail verification.
Keep warnings visible. Remove resolved entries when fixing their causes and
review any proposed additions individually. See `app/build/reports/lint-results-debug.html`.

## Online map check

For an outage investigation or tile source change, run
`./tools/gradle :app:checkUsgs` with network access. It samples Yosemite Valley
once per distinct tile URL, reports failures together and rejects undecodable
or incorrectly sized images. Compare the failing URL with the bundled style.
A timeout may be local. Check service metadata before concluding retirement.
Follow the [map guide](maps.md) for rendering and offline checks.

## Manual phone handoff

Give the developer the relevant setup, actions and expected results. Start with
`adb devices`. Continue only with state `device`. For `unauthorized`, accept
the debugging prompt. For `offline`, restore the connection.

```fish
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

TrailRelay Dev (`com.trailrelay.app.debug`) and TrailRelay
(`com.trailrelay.app`) keep separate data. Leave release installed.
Uninstalling a build erases its local trails, index and offline downloads.
For restart or log diagnosis the developer can use
`adb shell am force-stop com.trailrelay.app.debug` or `adb logcat`.

- For location, check permission handling, GPS display, panning, recenter and follow.
- For trail storage, import through the document picker, reopen after restart
  and check that a valid local route works without Community access.
- For Community, check online catalog search, preview and saving.
- For maps, check rendering, download progress, interruption, recovery and
  actual use with networking disabled. Compare actions on Map, Trail Detail
  and Downloads & Storage. Check route and package removal independently.
