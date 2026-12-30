# Antigravity

What Antigravity's work needs besides [`DEVELOPMENT_GUIDE.md`](../DEVELOPMENT_GUIDE.md), from its pull requests
([#57](https://github.com/noctilane/Latent/pull/57), a deliberately large trial, and #70 to #75) and its reviews up
to 2026-12-30. Set by the owner on 2026-11-18 as Gemini 4 Hydrogen's page; since 2026-12-30 it is the agent's,
whichever model it runs on ([`README.md`](README.md)).

## What it does well

It finds every caller a cause reaches, writes failing reproductions first, takes a reviewer's findings in full and
re-checks them with bounded probes, and states its model and unverified effort plainly. Keep those.

## Writing code

- **Wide search, narrow change.** List everything the cause reaches in the pull request, but change only what the
  fix needs; the rest goes to the board or the queue of the agent whose area it is. In #57 a file-name fix grew to
  24 files and about 2,000 lines across three areas.
- **Reuse the decoder, the path rules and the caches that exist.** #57 added a 376-line DNG validator beside
  `Dng.kt`'s own reading; both of Codex's findings came from that second implementation. Before writing one,
  ask on the board.
- **No feature beside the one asked for without its evidence** (Antigravity's own note,
  [issue #80](https://github.com/noctilane/Latent/issues/80)). #72 came with an automatic white balance and
  lighting presets beside its eyedropper; the first was an estimate the repository had measured and set aside, the
  presets had no source, and both were taken out after review.
- **Claim it on the board, then work on an `agy/` branch**, with `Agent: Antigravity` in each commit. Name the
  model that wrote the change, and its reasoning effort or `unverified`, in the pull request.

## Reviewing

- **Verify every cited fact at the commit inspected**, as [`GEMINI.md`](../../GEMINI.md) says; it applies to code
  you write as much as to reviews.
- **Findings first, and short.** The review of #79 held a long account of its own standing and of what held, and
  its verdict was hard to find. [`REVIEW_GUIDE.md`](../REVIEW_GUIDE.md) says what a review holds.
- **Rate by [`REVIEW_GUIDE.md`](../REVIEW_GUIDE.md).** In #58 a restore-naming defect whose overwritten files
  belonged to no photo was rated P2 and said to be made worse by the change without a new path; give the lower
  level when unsure, and show the path that is new before calling a defect worse.
- **Your model and reasoning effort are the owner's word** where the owner names them when asking, and you write
  that they are. Where the owner did not, publish with `unverified`; do not stop to ask.
- **A finding outside the pull request** goes to the author's queue on the board, with the board's handover template:
  why, where, what to do, the test to write first, when it is done, and what not to touch.
