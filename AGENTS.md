# TrailRelay

TrailRelay is an offline-first Android trail navigation app. Keep the journey
simple. Grant location, see USGS Aerial, open a trail, download coverage and
navigate without a network. Keep each change focused on the requested outcome.
Mention unrelated improvements separately.

## Where to start

- Before exploring code, follow the [domain guide](docs/agents/domain.md).
- For implementation, including the implement skill, follow the
  [TrailRelay workflow](docs/agents/implementation.md) for test scope,
  focused checks and review of the working tree before Git approval.
- Track specs and tickets in GitHub Issues for `AldogPlays/TrailRelay`. Follow
  the [issue workflow](docs/agents/issue-tracker.md) and the five
  [triage labels](docs/agents/triage-labels.md). Readiness grants no Git or
  release approval.
- For structure, persistence, UI or code review, use the relevant sections of
  [coding standards](CODING_STANDARDS.md).
- For blank maps, style changes, attribution or offline coverage, follow
  [map dependencies](docs/agents/maps.md). Hybrid blends USGS Aerial and Topo.
- For setup, builds, tests and phone checks, follow
  [validation](docs/agents/validation.md). Give Fish-compatible commands from
  the repository root for CachyOS / Arch Linux. Avoid Bash heredocs.
- For release preparation follow [releasing](docs/releasing.md) with the
  existing signing identity and the authorization rules below.

## Product constraints

- Android only. Use Kotlin, Views/XML, Material 3 and MapLibre Native Android.
  Keep Compose and cross-platform frameworks out.
- Keep USGS / The National Map as the only basemap provider unless explicitly
  requested. Use MapLibre offline regions for tile storage.
- Keep GPX canonical, originals in app-private files and metadata in
  SQLiteOpenHelper. When a valid local GPX exists, use it immediately and
  never fetch Community GPX for map display.
  Keep Route Files and Offline Map Packages independently usable and removable.
- Community uses a static catalog. No backend, accounts, authentication,
  upload API or required user keys. Explain why built-in capabilities fall
  short before adding dependencies.

## Documentation and verification

Keep public guides focused on users, contributors, reproducible checks and
technical findings. Keep workflow authorization here.
[Milestone 16 verification](docs/milestone-16-verification.md) is historical.
Preserve its evidence, measurements, attribution and limitations. Its staged
instructions and pending statuses are historical too.

For docs alone check links, formatting and facts. For code, run the applicable
checks in the validation guide. Use `./tools/verify` for milestones and also
assemble release for release-related work. Report only checks actually run.
Build success and past device results cannot establish current phone behavior.

The developer performs manual device checks. Major UI changes need physical
device visual verification before Git approval. Unless explicitly requested,
do not run emulator commands, connectedAndroidTest, connectedCheck,
instrumentation tests, adb install, adb shell or UI automation. Launch an
emulator only when the task explicitly contains `CHECKPOINT: EMULATOR TEST`.
Never wait for one during normal work. Never uninstall the release app to
install debug. Warn about loss of local data before any necessary uninstall.

## Starting a milestone

1. Before edits inspect `git status`, `git branch --show-current` and
   `git log --oneline --decorate -8`. Stop and explain unexpected changes.
   Never stash, reset, discard or overwrite them.
2. From a clean tree switch to existing local `main` and run
   `git pull --ff-only`. Stop if fast-forward fails.
3. Create an unused `milestone/<short-descriptive-name>` automatically. Choose
   a clear variant on collision or stop. Preserve existing branches.

These setup actions, scoped edits, inspection and normal local validation need
no additional Git approval. Commit partial work only on explicit request.

## Handoff and authorization

1. After validation, before committing, summarize behavior, changed files,
   commands and results, gaps, exact next commands and relevant manual checks
   with expected results. State Git status and readiness to commit.
2. When device checks apply, wait for the developer's results or explicit
   approval of the completed milestone. Inspect status and diff again. Describe
   the exact Git actions and include any proposed resolution comments and
   ticket closures in the same approval request. A simple yes to that
   description suffices. Do not repeatedly ask during implementation.
3. After approval inspect status and diff first. Perform only approved actions.
   The usual sequence is commit the milestone branch, switch to `main`, merge,
   push `main`, create and push a milestone tag if warranted, then delete the
   completed local branch. Inspect existing milestone tags to choose the next
   number automatically. Keep milestone tags distinct from version tags.
   After confirming the push on GitHub, complete approved
   [ticket closures](docs/agents/issue-tracker.md#closing-implemented-tickets).

Never force-push or rewrite published history. Amending an already pushed commit
or deleting remote branches or tags requires a specific explicit request.
Ordinary approval never authorizes publication. Creating or moving a version
tag, publishing a GitHub Release, changing visibility, uploading release APKs
or AABs, or generating or rotating signing credentials each requires separate
explicit authorization.
