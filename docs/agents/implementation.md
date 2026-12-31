# Implementing TrailRelay changes

Use this sequence for a ticket or an approved set of recommendations.
The [repository handoff](../../AGENTS.md#handoff-and-authorization) governs
commits, pushes and issue updates, including when a skill assumes an
automatic commit.

1. **Scope.** Fetch the [ticket and parent spec](issue-tracker.md) once.
   Check blocker states, state the title and follow the
   [branch setup](../../AGENTS.md#starting-a-milestone). Record the starting
   commit for review. Keep sibling tickets separate.
2. **Locate.** Use `rg -n` on the relevant feature and its tests, then read
   the functions that handle the action and its completion. On an unfamiliar
   host, start with `./tools/doctor` and check optional tools with
   `command -v` before relying on them. Inspect the reported paths and
   [build settings](validation.md) before searching outside the project.
3. **Test.** State the public behavior under test and the checks left to
   the phone. Treat test boundaries explicitly approved by the developer
   in a ticket, spec or request as agreed. Ask once about missing or
   changed boundaries. A readiness label alone grants no approval.
4. **Implement.** Reproduce one regression at a time through the same
   interface the screen uses. Run a focused test, make it pass and repeat.
   For callbacks, deliver results in different orders and check the visible
   outcome. Keep long build logs out of the conversation and inspect the
   failing test report or first compiler error.
5. **Review.** Compare the working tree with the starting commit, including
   untracked files. Review against [standards](../../CODING_STANDARDS.md)
   and the approved scope. Fix findings and run the applicable
   [verification](validation.md) before the phone and Git handoff.
   For a multi-ticket milestone, identify the completed ticket and
   remaining work in the parent.
