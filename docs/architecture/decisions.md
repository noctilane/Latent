# Decisions

What the owner has decided about how Latent is built and how the agents work on it, newest first. Each entry says
what was decided, why, what it means for a change, and what would open it again. An entry changes only when the
owner decides again; then the old text stays, marked as replaced. Proposals that wait for a decision live in the
assessments in this folder (for example [`codex-assessment.md`](codex-assessment.md)) and in `docs/TODO.md`.

## 2026-12-30 · Two ways to main by what could go wrong; reviewers by principle, not by model

*Proposed in the pull request that adds this entry; it is decided when the owner merges it.*

**Decided.** A change is reviewed before it is merged when it could do harm that is hard to undo, or switch off
what would catch such harm: the owner's photos and data, what comes in from outside, the picture that comes out,
privacy, what ships and what guards it, and the rules themselves. Every other change is merged once CI is green and
is owed no review afterwards. The reviewer is one of another model family than the author's, with a second when
there is room; no model is named in the rules, and what each agent runs on and has shown is a note
([`agents/README.md`](../agents/README.md)) that the owner changes at will. A fix for a P0 to P2 finding is checked
by the reviewer who found it, fixes for P3 and nits are not reviewed again, and a finding open after two rounds
goes to the owner. The owner may set a review aside for a named pull request, which then says so. A run with a
goal goes as far as the owner said, to `main` included, by the same conditions. A rule is stated once, in
[`AGENTS.md`](../../AGENTS.md); `antigravity-review-orchestration.md` is gone, and what Antigravity's own work
needs is in [`agents/antigravity.md`](../agents/antigravity.md) (before: `hydrogen.md`). What a review holds is in
[`REVIEW_GUIDE.md`](../REVIEW_GUIDE.md).

**Why.** The owner asked on 2026-12-30 for a check of the rules from the ground up, leaning towards simpler ones
that leave room for a run carried through to a merge and for some give by situation; Claude Code, Codex and
Antigravity each answered on [issue #80](https://github.com/noctilane/Latent/issues/80), the two others without
reading each other. What they agreed on is what is decided here.
- The gate in the rules was not the gate in use: #78 and the fixes after the reviews of #79 were merged on the
  owner's word without a review, #76 with Antigravity's but not Codex's, and the rows marked "needs review" under
  *Done* were never reviewed later.
- The list had one level and held nearly every change of substance. Codex and Antigravity both drew the line by
  consequence, and both kept more on the reviewed side than Claude Code had proposed: locks and caches where a
  photo can be mixed up or a write lost, CI's skip rules and guard scripts (three guards had passed while failing
  open: #23, #39, #67), dependencies and native code, and the inside of a decoder, not only what it returns (#57).
- Who reviews was tied to model names in six files, and no agent ran on the models named: Codex as two different
  ones on #77 and #79, Antigravity on one its harness could not name, Claude Code's cloud sessions on another
  again. Reviews spent paragraphs on whether they qualified.
- Cross-family review earned its place both times it was doubled: on #77 Codex found what Neon had not, on #79 the
  other way round.

**What it means for a change.** Its pull request says which way it takes and why; a pull request that holds both
kinds takes the first. The limits that the entries of 2026-11-18 and 2026-11-19 below set by model (Hydrogen's
level, Neon not the one reviewer of a decoder or a parser, no Gemini below 4, Sonnet at `high`) are kept in the
note as the owner's choices and as what the work has shown, and no longer decide by themselves whether a review
counts: the owner chooses the reviewer when asking for the review.

**Opens again** when a change merged on green CI alone does harm that a review of it would have caught, when a
reviewer chosen against the note misses a P1 or P2, or when the rules and what is done part again.

## 2026-12-28 · What is deleted in Latent is to be had back in Latent

**Decided.** A photo deleted in Latent is in Latent's trash and is put back from there, whoever made the file. For
a photo of another app the file stays where the phone keeps deleted photos (the system's trash, which its gallery
shows too), and Latent's entry for it follows that trash: in Latent's trash with its edit and stars while the system
keeps the file, back in the library when the file is back, gone when the system has it no longer.

**Why.** The owner, 2026-12-28, after deleting a phone photo on a nightly: it was in Samsung Gallery's trash only.
A thing deleted in an app and not to be had back in that app is a serious fault of the app, whatever another app
offers; and the photo's edit, which only Latent has, was lost even when the gallery put the photo back.

**What it means for a change:**

- The file of another app is still never moved, renamed or deleted by Latent itself: every such step is the
  system's, after its own question to the person (`MediaStore.createTrashRequest`, `createDeleteRequest`).
- Latent keeps no second copy and no second trash for such a file: the system's trash is the one truth, so that a
  photo is never in one trash and out of the other.
- `Trash` (the library's own files) leaves entries of other apps' photos alone; `PhoneLibrary` follows them.

**What would open it again.** A phone that does not tell an app what another app has in the system's trash: there
the entry cannot be followed and is dropped as before, and the choice is then between copying the file into
Latent's own trash and saying plainly where the photo went.

## 2026-12-23 · Any agent may author in any area; an area says who looks after it

**Decided.** Claude Code, Codex and Antigravity are all three used to write code and to review it. Any of them may
take an item in any area (the decoders, the seam, everything else) once it is claimed on the board. The areas in
[`HANDOFF.md`](../HANDOFF.md) stay, as who looks after the code and keeps its queue, not as who may change it.
Antigravity authors through Gemini 4 Hydrogen like the other two: no longer only on items the owner assigns, and its
pull requests get to `main` by the same rules (a small change straight to `main`, the mandatory-review list through
a reviewed pull request) in place of a deep review of every one. "Another agent's area" leaves the mandatory-review
list of `AGENTS.md`.

**Why.** The owner, 2026-12-23: the three have levelled up, and each is now good enough to implement and to review.
Dividing authoring by area, and keeping one of the three to reviews, left work waiting for the one agent allowed to
do it.

**What it means for a change:**

- A change in an area another agent looks after says so in its claim, and asks on the board before writing a second
  implementation of something that area already has (`DEVELOPMENT_GUIDE.md`, "Reuse before new").
- Whether a change is reviewed is decided by the rest of the mandatory-review list, which is unchanged: a decoder
  change that touches the seam, colour, buffers or what could lose data is reviewed whoever writes it.
- Who reviews is unchanged: one deep reviewer of another model family than the author, by the table in `AGENTS.md`;
  Hydrogen's level as a reviewer, Neon's limits (the entry of 2026-11-19) and the minimum reasoning effort for
  Claude Sonnet 5.5 stand. A reviewer does not patch the branch it reviews.

This replaces the authoring boundaries of the
[entry of 2026-10-22](#2026-10-22--antigravity-reviews-and-orchestrates-models-claude-code-and-codex-write-the-code),
"on items the owner assigns, with a cross-family deep review of every pull request" in the
[entry of 2026-11-18](#2026-11-18--one-development-guide-for-all-a-page-for-each-agent-gemini-4-hydrogen-may-author),
and "another agent's area" in the [entry of 2026-10-21](#2026-10-21--review-only-where-it-matters).

**Opens again** when an agent's changes outside the area it looks after keep needing P1 or P2 fixes found in review,
or when the owner changes who may review what.

## 2026-11-19 · Gemini 4 Neon gives the third family's view in Argon's place

*Replaced as a rule on 2026-12-30, above: no model is named in the rules. What the benchmark showed stands, in
[`agents/README.md`](../agents/README.md).*

**Decided.** Gemini 4 Neon takes the role the 2026-11-18 entry below gave Gemini 4 Argon: a third family's view
when the usual reviewer is the change's subject, reviewers disagree, or the usual reviewer is out and the change is
beyond Hydrogen's level. Argon steps in only when Neon cannot. Neon is never the one deep reviewer of a change to a
decoder or to code that reads files from outside; such a pull request waits for its usual reviewer (Codex or Claude
Opus 5.5) or the same-family fallback.

**Why.** A blind benchmark (Antigravity, branch `agy/neon-review-eval`, `e26269c`) gave Neon, Hydrogen and Argon
three past pull requests whose findings were known, each model in a fresh session, rated by
[`REVIEW_GUIDE.md`](../REVIEW_GUIDE.md):

| Case | Known finding | Neon | Hydrogen | Argon |
|---|---|---|---|---|
| #55 `e01ca5f`, raw tone | negative luminance turns vivid blues black (P2) | found, rated P1 | found, P2 | found, P2 |
| #58 `a0f61bf`, trash rediscovery | restore picks a name by the main file only; no rollback (P3) | missed | missed | missed |
| #57 `a2435ab`, `.dng.tiff` | repeated SubIFDs exhaust memory; `isDng` rejects what the decoder reads (two P2) | missed | missed | missed |

Neon made no false claim; Argon misstated one calculation, several line numbers and a file count; Hydrogen's one
finding on the change it had written was wrong. Neon and Argon both found a real pre-existing defect beyond the key
(a phone raw's lens-correction-only edit is not saved). Neon used 36% of the 5-hour Gemini pool for the three
cases, Argon about 30% of its weekly pool. No Gemini model found the hostile-input defects of #57, which is why
decoders and parsers keep their GPT or Claude reviewer.

**Opens again** when Carbon becomes available, or when Neon misses a P1 or P2 that its review was the only one to
look at.

## 2026-11-18 · One development guide for all, a page for each agent; Gemini 4 Hydrogen may author

*Replaced in part on 2026-12-23, above: Hydrogen is no longer limited to items the owner assigns, nor is every one
of its pull requests deep-reviewed. "Who reviews" was replaced on 2026-12-30, above; `hydrogen.md` is
[`antigravity.md`](../agents/antigravity.md) since.*

**Decided.** Every agent writes code by [`DEVELOPMENT_GUIDE.md`](../DEVELOPMENT_GUIDE.md) (scope, reuse, evidence,
untrusted input, the owner's data, writing things down), and each has a page for what its own work tends to need
under [`agents/`](../agents/) ([`claude-code.md`](../agents/claude-code.md), [`codex.md`](../agents/codex.md),
`hydrogen.md`). Gemini 4 Hydrogen,
through Antigravity, may author code on items the owner assigns, with a cross-family deep review of every pull
request. Findings are rated by [`REVIEW_GUIDE.md`](../REVIEW_GUIDE.md) (set the same day).

**Why.** Hydrogen's deliberately large trial, #57, went through the same draft, review and fix cycle as the other
agents' work (Claude's #53 and #55 and Codex's #51 each had a P1 or P2 found in review); the mistakes were not
particular to it, but each agent's habits are, so the shared rules and the per-agent notes live apart.

**Then, the same day: who reviews.** Gemini models below Gemini 4 are not used; Gemini 3.8 Flash is retired and
Gemini 4 Hydrogen writes the dispatch note. Claude Code's pull requests are reviewed by Codex, Codex's by Claude Opus
5.5, Hydrogen's by Codex (Claude Opus 5.5 when Codex cannot). Hydrogen may be the one deep reviewer of a small
mandatory-review PR outside colour, the decoder seam, concurrency, the Room schema and signing/CI. Gemini 4 Argon is
kept for a third family's view only (the usual reviewer is the change's subject, reviewers disagree, or the usual
reviewer is out and the change is beyond Hydrogen), and Gemini 4 Carbon takes that place once the owner's plan has
it. Why: Argon spent 8% of its weekly quota on a one-line User-Agent review (#59), and a Gemini deep model's only
use that Opus or GPT does not cover is being a third family. This replaces the reviewer lists and Flash's role in
the [entry of 2026-10-22](#2026-10-22--antigravity-reviews-and-orchestrates-models-claude-code-and-codex-write-the-code)
and the [entry of 2026-10-29](#2026-10-29--gemini-38-flashs-part-on-a-pull-request-is-the-dispatch).

**Opens again** when the owner assigns Hydrogen an area of its own, Carbon becomes available, or the per-agent pages
disagree with the guide.

## 2026-10-29 · Gemini 3.8 Flash's part on a pull request is the dispatch

**Decided.** On a pull request, Gemini 3.8 Flash posts a dispatch note of about three lines: the commit it read,
whether the change needs mandatory review and under which categories, and who reviews it. It does not summarise the
change or list candidate findings, and looks for bugs only when the owner asks. When the owner has already named a
PR's reviewer, Flash posts nothing on it. This narrows its part in the
[entry of 2026-10-22](#2026-10-22--antigravity-reviews-and-orchestrates-models-claude-code-and-codex-write-the-code);
the rest of that entry stands. The rules are in
`antigravity-review-orchestration.md` §3.1 (removed on 2026-12-30; in this folder's history).

**Why.** On PRs #52 and #53 Flash's triage found none of the defects the deep reviewers found, repeated one PR's
wrong claim about its own samples, and raised one false candidate. Its dispatch was right on both. The rest cost the
owner's reading and Antigravity's tokens, and a long "passed" triage can read as clearance. The evidence is in
[`flash-review-evaluation.md`](flash-review-evaluation.md).

**What it means for a change:**

- The deep reviewer does not wait for a Flash pass, and there are no Flash candidates to validate unless the owner
  asked for a search.
- Classification stays one-way: Flash escalates and never downgrades, and its note never satisfies a mandatory
  review.
- A surface check that fails (a missing trailer, a failing CI check, a missing translation) still gets one line in
  the note.

**Opens again** when the owner wants Flash's finding search back on pull requests, for example after a benchmark of
the kind [`flash-review-evaluation.md`](flash-review-evaluation.md) suggests.

## 2026-10-29 · Edits keep their look from 0.2.0 on

**Decided.** Edits saved with 0.2.0 or later keep the look they were saved with when development changes later.
Edits saved with 0.1.0 do not: until 0.2.0 is released, development may change freely, and a photo edited under 0.1.0
then shows as 0.2.0 renders it. This answers question 3 of the owner's decisions in
[PR #51's discussion summary](https://github.com/noctilane/Latent/pull/51#issuecomment-6489430172).

**Why.** 0.1.0 has been out for two days. Holding back 0.2.0's colour work for its few edits (the CR2 profile, auto
colour, the colour-pipeline stages discussed on PR #51) is not worth the code it would take. From 0.2.0 on, the
owner's library and anyone else's carry edits that should look tomorrow as they did when they were saved.

**What it means for a change:**

- From 0.2.0, every saved edit records the render version it was made with: 1 for 0.2.0. An edit without one was
  saved by 0.1.0 and takes the current rendering.
- A change that alters how an existing edit renders raises the render version: the colour matrix or profile, white
  balance, the curve, saturation, demosaicing, clipping, or what an adjustment does. Edits with an older version keep
  rendering through the old path; new edits use the new one. Offering to bring an old edit up to date, as Lightroom's
  process versions do, is a later choice.
- A plain bug, where the old output was wrong (a crash, a wrong Bayer phase, magenta highlights), is fixed for every
  edit and said in the changelog. Whether a change is a bug fix or a new look is the reviewer's question, and the
  owner's when they disagree.
- A decoder for files Latent could not develop before needs no new version, since no saved edit renders differently.
- Changes that land before 0.2.0 is released need no version.

**Opens again** when keeping old paths costs more than it is worth, judged by the owner.

## 2026-10-22 · Antigravity reviews and orchestrates models; Claude Code and Codex write the code

*Authoring boundaries replaced on 2026-12-23, above; the reviewer lists were replaced on 2026-11-18, and again on
2026-12-30.*

**Decided.** Code authoring stays strictly with **Claude Code** (editor, renderers and shaders, library, backup, sync,
location, map, UI, CI and docs) and **Codex** (image decoders, their tests and fixtures). **Antigravity** never
authors or modifies production code, tests, schemas, build files or CI; instead, it is dedicated to **code review,
multi-model review/task orchestration, and documentation** across its hosted models (**Gemini 3.8 Flash**,
**Gemini 4 Argon**, and **Claude Opus 5.5**), alongside reviews by Claude Code and Codex. Detailed operating rules
live in `antigravity-review-orchestration.md` (removed on 2026-12-30; in this folder's history).

**Why.** Separating code authoring from cross-cutting multi-model review lets each authoring agent stay focused on
its domain while Antigravity provides an independent review pass matched to the change's risk (fast triage and
contract checks with Gemini 3.8 Flash; numerical, concurrency and seam checks with Gemini 4 Argon; deep data
durability, lifecycle and architecture checks with Claude Opus 5.5) and routes actionable findings back to the
responsible authoring agent.

**What it means for a change:**

- Antigravity never writes or edits code, tests, build scripts or CI workflows. Any defect or missing test it finds
  is published in the PR review and/or added to the responsible authoring agent's queue in `docs/HANDOFF.md`.
- **Gemini 3.8 Flash** serves as the mechanical dispatcher ("when unsure, escalate"): it matches changed paths and
  topics against `AGENTS.md`, assigns the deep reviewer by author family, and keeps `docs/HANDOFF.md` up to date,
  without judging whether a mandatory-review change is safe.
- **Claude Sonnet 5.5** may author code and tests in Claude Code's area at a minimum reasoning effort of `high`
  (extended thinking); for changes on the `AGENTS.md` mandatory-review list, **Claude Opus 5.5** is preferred and
  **Sonnet 5.5** requires `high` or `max` extended thinking.
- Every PR review published from Antigravity explicitly states both the reviewing model and the agent at the top of
  the review (`Reviewed by <Model> (via Antigravity)`), anchored to the inspected commit SHA, and uses `--comment`
  because all agents currently share the owner's `gh` account.
- Important changes (as listed in `AGENTS.md`) require a deep review rather than **Gemini 3.8 Flash** alone,
  preferring a different model family from the PR author (**Gemini 4 Argon** or **Codex** for a Claude Code PR;
  **Gemini 4 Argon**, **Claude Opus 5.5**, or **Claude Code** for a Codex PR). When **Gemini 4 Argon** is out of
  tokens, the review falls back first to the non-author model family (**Codex** for a Claude Code PR; **Claude Opus
  5.5** via Antigravity or **Claude Code** for a Codex PR); when cross-family deep reviewers are also exhausted on a
  Claude Code PR, the same-family fallback order is **Claude Opus 5.5** (via Antigravity, in its own session) first,
  and **Claude Sonnet 5.5** at minimum `high` (extended thinking) reasoning effort from a **fresh session** second,
  stating at the top that it shares the author's model family along with any unverified Argon checks; if no qualified
  deep reviewer is available, the PR waits under "Waiting for the owner" in `docs/TODO.md`.

**Opens again** if the owner changes the agent roster, model assignments, or authoring boundaries.

## 2026-10-21 · Precision: the camera's look first, colorimetry later

**Decided.** For now the goal of raw development and of the editor is that a photo looks as the camera's own JPEG of
it does: the same brightness, contrast, colour and highlight roll-off, before any edit. Reproducing the scene's
colours colorimetrically (a colour chart measured right, scene-referred values kept, a wide-gamut working space,
ICC conversions, HDR or float output) is a later goal, not today's. This answers question 3 of
`codex-assessment.md` §11.

**Why.** Latent is first a way to bring a camera's photos in and develop them as the camera would, then to edit
them; a faithful look is what the owner judges a photo by, and it can be checked against the camera's JPEG. A
colorimetric pipeline needs references, budgets for memory on a phone, and float buffers, none of which exist yet.

**What it means for a change:**

- The working picture stays `LinearImage`: three planes of 14-bit levels (0 to 16383), clipped where they are
  clipped today, including values below 0 and above white after white balance and the colour matrix.
- The look is what defines a correct result: `CameraCurve` (measured on the ZV-E10), the saturation of the colour
  stage (`1.45` for Sony ARW, `1.0` for DNG), and the camera's JPEG next to a raw file. For Sony ARW,
  `RawSampleTest` compares against the camera's JPEG; for phone DNGs the comparison is the owner's, in
  `docs/DEVICE_CHECKS.md` ("Phone raw files").
- A change that moves pixels without meaning to change the look (moving code, a faster loop, a new decoder backend)
  gives the same levels, bit for bit, as before it.
- A change that is meant to change the look or the colour (the curve, the saturation, the colour matrix, white
  balance, demosaicing, precision) is a change that needs review (see `AGENTS.md`): a pull request, the other code
  agent's review, and the owner's judgement on photos. It never rides along with another change.
- JPEG and HEIF pictures keep coming in through the inverse of the camera's curve; they are an editing
  approximation, not scene light, and are not described as such.
- Nothing is presented as colour-managed or HDR: the app writes 8-bit sRGB JPEGs.

**Opens again** when the 10-bit and HDR items of `docs/ROADMAP.md` (10 to 12) are taken up, or when a precision
prototype (milestone M5-A in `codex-assessment.md`) has numbers from a phone to decide by. The owner decides then.

## 2026-10-21 · Review only where it matters

*"Another agent's area" left the list on 2026-12-23, above; the list was drawn again by what a change could do on
2026-12-30, above.*

**Decided.** A change is reviewed by the other code agent only when it is important; small patches are not. What
counts as important is listed in `AGENTS.md` ("Getting to main"): the seam between decoders and the rest, colour
and precision, buffers and threads, data that could be lost, privacy, signing and CI, dependencies and native code,
and another agent's area. The milestones and reviews of `codex-assessment.md` apply to those changes, not to every
patch.

**Why.** Latent is a project of one owner; a review for every small fix would cost more than the mistakes it finds.

## 2026-10-21 · Small changes straight to main, reviewed ones through a pull request

**Decided.** An agent that can run the checks pushes a small change straight to `main` after them. A change that
needs review goes through a pull request and is merged once CI is green and the review is done. An agent without
the Android SDK always opens a pull request.

## 2026-10-21 · Each agent in its own worktree

**Decided.** Every agent, Claude Code included, works in a git worktree and on a branch of its own, made from
`origin/main`. The owner's checkout is left to the owner.

**Why.** On 2026-10-21 two agents worked in the same checkout: one's branch switches and staging could take in the
other's files, and commits landed on a `main` that had not been pushed.

## 2026-10-21 · Antigravity reads and documents *(replaced on 2026-10-22 above)*

**Decided.** Antigravity reads the code and writes documents only (under `docs/`); it changes no source, test,
build file or CI. Its findings go to the agent whose area they are in. Its assessment stays separate from Codex's,
and the two are compared on the same revision before anything is decided from them.

## Still open

From `codex-assessment.md` §11, waiting for the owner: whether the first scope is the existing decoders with an
explicit contract (and no `image-core` or `image-contract` module); whether standalone JPEG XL, JPEG or HEIF come
under the decoders; the phones, largest picture, memory and time budgets; the rights to sample photos and who checks
on a phone; and the final approver of contract changes.
