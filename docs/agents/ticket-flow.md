# Ticket Flow (`byanto/niskora`)

A ticket runs in two sessions, each started fresh: a plan session, then a run session. Never run a plan in the session that wrote it.

## Plan session

1. Builder check on the ticket. Dispatch a fresh subagent with `docs/agents/builder-check-prompt.md`, pointed at the issue (it reads it with `gh issue view <number>`) and the spec sections the issue cites. Settle what it asks, in the issue, before planning.
2. When the ticket or the builder check shows two real ways to build it, lay out both with their trade-offs and let the maintainer pick before writing the plan.
3. Write the plan with `writing-plans`. Save it to `docs/plans/<issue-number>-<slug>.md`, not the skill's default folder. The plan names the issue as its spec. Keep it to 5 to 8 tasks; a ticket that needs more gets split.
   - The plan opens with "In plain words", about a page for the maintainer: the problem told with people, what changes and what stays the same, what was decided and why (rejected options too), what could go wrong and how it would show, and the steps in one sentence each. It names no file, class or method, and explains every technical term it needs. The header and tasks of `writing-plans` follow under "For the agents".
   - Before committing, check the two parts against each other. A decision, a risk or a change of behaviour that only the second part mentions is missing from the first.
   - The repository is public. "In plain words" uses invented names only and says nothing about the maintainer. A serious security hole in a running installation is fixed first and explained afterwards.
   - The tests the plan names are the seams under test: approving the plan confirms them for `mattpocock-skills:tdd`, so an implementer never stops to ask.
   - A plan that changes a screen ends with a task that opens each changed screen in a real browser with `chrome-devtools-axi` and saves the screenshots for the pull request (ENG-40).
4. Commit the plan on the ticket branch and open the pull request as a draft, with "Part of #<issue>" in its body, never "Closes". The maintainer reads "In plain words" and approves the plan in a review or a comment on the pull request, since GitHub does not let the author approve their own, and leaves it open: the run session adds the implementation to it. A plan runs only after that approval, and a draft that holds only a plan is never merged.

## Run session

1. Run the approved plan with `subagent-driven-development`, never `executing-plans`. The ticket branch is the isolated workspace; skip `superpowers:using-git-worktrees`.
2. Name the model on every dispatch: implementers and task reviewers on Sonnet, the final review on Opus. The session itself runs on Opus.
3. Every implementer brief makes `source-driven-development` mandatory. Every task that adds behaviour is test first, following `mattpocock-skills:tdd`. The API contract order in `docs/agents/verification.md` still holds.
4. After each task review, post the review as a comment on the pull request (`gh pr comment`). The workspace under `.superpowers/sdd/` is deleted after the run, so the comments are the only record.
5. The final review is `mattpocock-skills:code-review`, in place of `superpowers:requesting-code-review`, followed by a second review from Gemini or OpenAI Codex. It replaces only the reviewer: the rest of the skill's `references/final-review.md` still holds. Give `code-review` the ledger's parked findings and post its report on the pull request. Then hand the maintainer `docs/agents/second-review-prompt.md` filled in, and wait for the second reviewer's findings. Verify each finding before it counts: reproduce it with a throwaway test, or read the code it cites. Post the verified list on the pull request, marking each finding reproduced, read (with file:line) or wrong. Run the single fix wave over both reviews' real findings, then its scoped re-review, and post "Rulings I made" as a comment on the pull request.
6. In place of `superpowers:finishing-a-development-branch`: run the local gate (see `docs/agents/verification.md`), then write the pull request description with `mattpocock-skills:pr`, with "Closes #<issue>" in it, and mark the pull request ready. Never merge.

A plan is a record of its ticket. Never edit it after its pull request merges; a change of course is a new plan.
