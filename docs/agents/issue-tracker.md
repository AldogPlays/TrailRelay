# GitHub Issues

Use `gh` from the repository root. Before creating the first issue
in a session, verify that `gh repo view --json nameWithOwner` returns
`AldogPlays/TrailRelay`. If it differs, confirm the target with the developer.

**PRs as a request surface: no.** Triage issues only.

## Specs and tickets

- Publish a spec or ticket with `gh issue create --title "..." --body-file body.md`.
  Use the path to the prepared Markdown file.
- Fetch a ticket with `gh issue view N --json number,title,body,labels,comments,blockedBy`.
- List open work with `gh issue list --state open`. Filter with `--label` as needed.
- Link a ticket to its spec with `--parent P` at creation or
  `gh issue edit P --add-sub-issue N` afterward.
- Record blockers with `--blocked-by A,B` at creation or
  `gh issue edit N --add-blocked-by A` afterward.
  Work can start when all blockers are closed.
- If GitHub lacks these links, put `Part of #P` and `Blocked by: #A, #B`
  at the top of the ticket as applicable.
- Apply [triage labels](triage-labels.md) with `gh issue edit N`
  using `--add-label` and `--remove-label`.
- Post the resolution with `gh issue comment N --body-file resolution.md`
  before running `gh issue close N`.

## Wayfinding

Use one `wayfinder:map` issue with Notes, Decisions so far, and Fog
sections. Link each decision ticket as a sub-issue or list it in the
map's task list. Label it `wayfinder:research`, `wayfinder:prototype`,
`wayfinder:grilling`, or `wayfinder:task`.

In map order, take the first open, unassigned ticket with no open
blockers. Claim it with `gh issue edit N --add-assignee @me`.
After posting the answer and closing the ticket, add a summary and
link under Decisions so far.
