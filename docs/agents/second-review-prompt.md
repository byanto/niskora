# Second Review Prompt

The ticket flow's second final review comes from a model of another family: OpenAI Codex or Gemini,
on the strongest reasoning model it offers. Every other reviewer in the flow is Claude, and a second
family catches different blind spots. The maintainer runs it after `code-review` with the branch
checked out, posting the report on the pull request or pasting it into the run session. Fill in the
issue number and the branch.

```
Review the branch [BRANCH] of this repository, which implements GitHub issue
#[ISSUE]. Read the issue and its comments with `gh issue view [ISSUE] --comments`,
the plan in docs/plans/ that names the issue, AGENTS.md, and the spec sections the
issue cites in docs/spec/. Review only the diff `git diff main...[BRANCH]` and the
files it touches. Leave samples/ and any secrets file unread.

Look for bugs a test suite would miss: exceptions that escape a port, resources
left open, settings that pass validation but are wrong, secrets that reach a log,
tests that would stay green if the code broke, and places where the code differs
from the issue, the plan or the spec.

For each finding give:
- a number, a severity (Critical, Important or Minor) and file:line;
- the concrete input or state and the wrong result it leads to;
- how to show it: a test that would fail today, or the lines that prove it.

Rank the findings by severity. Say "Unsure" for anything you could not check,
and why. Leave out style preferences the repository's formatter or AGENTS.md
already settles.
```
