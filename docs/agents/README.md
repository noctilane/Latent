# The agents today

A note, not a rule. It says what each agent runs on and what its work has shown, so that the owner and the agents
can choose a reviewer for a change. The owner changes it at will; an agent changes it on the owner's word, or adds
what a pull request has shown, as a small change to the docs. The rules are in [`AGENTS.md`](../../AGENTS.md), and
they name no model.

## What each runs on

| Agent | Models | How it is known |
|---|---|---|
| **Claude Code** | Claude Opus 5.5 and Claude Sonnet 5.5 on the owner's computer; a cloud session runs on what the owner picked for it | the harness tells the session |
| **Codex** | GPT-6.3-Astra on [#77](https://github.com/noctilane/Latent/pull/77) (the owner's word), GPT-6.2-Sol on [#79](https://github.com/noctilane/Latent/pull/79) (its review, from the harness) | the harness tells it the family; the variant and the reasoning effort not always |
| **Antigravity** | Gemini 4 Hydrogen for writing code; Gemini 4 Neon at `Extra` for the reviews of #77, #79 and [#81](https://github.com/noctilane/Latent/pull/81); Gemini 4 Argon and Claude Opus 5.5 also to be had | the owner's word: its harness does not tell the model what it is, so its reviews say `unverified` unless the owner names the model when asking |

## Reasoning effort, in each one's own words

Each agent names its levels differently, so a level is written as its own agent names it, and never translated:

| Agent | Levels, lowest first | Known from |
|---|---|---|
| **Claude Code** | `low`, `medium`, `high`, `xhigh`, `max` | its harness |
| **Antigravity** (Gemini) | `Low`, `Medium`, `High`, `Extra` | the owner, 2026-12-30 |
| **Codex** (GPT) | `Low`, `Medium`, `High`, `Extra High`, `Max`, `Ultra` | the owner, 2026-12-30 |

The highest is `max` for one, `Extra` for another and `Ultra` for the third, and one agent's `Max` is not another's `max`: where a level matters, say whose it is.

## The owner's choices, until the owner chooses again

- Gemini models below Gemini 4 are not used for writing or reviewing (2026-11-18).
- Claude Sonnet 5.5 writes code at a reasoning effort of `high` or more; for a change that is reviewed before it is
  merged, Claude Opus 5.5 is preferred (2026-10-22).
- A review that a merge waits for is given to a deep model, not to one used for sorting pull requests. Gemini 4
  Hydrogen has been the one reviewer only of small changes (about 200 lines outside tests) away from colour, the
  decoder seam, threads and locks, the Room schema, signing and CI (2026-11-18).
- Gemini 4 Carbon is weighed against Neon once the owner's plan has it (2026-11-18).

## What the work has shown

- **Codex** finds bounds, failure paths and races by running them: it wrote temporary tests for the automatic
  backups of #77 and found three defects there that Neon's review of an earlier head had not, and it found both of
  #57's in the parser.
  On #77 it later lowered two of its findings from blocking to P3, having no evidence that a real provider behaves
  as its test provider did ([`REVIEW_GUIDE.md`](../REVIEW_GUIDE.md), rule 7 came of that). On #79 it found the
  fault in the timing test and passed the Compare screen, where four P3 findings were to be had, and the two test
  JVMs, where a fifth was.
- **Gemini 4 Neon** reads widely and checks what it cites: nine P3 findings on #77 and #79, all of them right, among
  them a memory cache that kept a small picture for good, found in the library's own code, and a test setting that
  bought nothing on CI. It has not found the defects that need a hostile file or a failure at a chosen moment: none
  of the three Gemini models found #57's in the blind benchmark of 2026-11-19
  ([`decisions.md`](../architecture/decisions.md)), and it missed the automatic backups' on #77. So for decoders,
  parsers of outside files, and code that moves or deletes the owner's files, the review a merge waits for has been
  Codex's or Claude Code's, with Neon as the second. Its review of #79 ran to some 40,000 characters: two fifths on
  its findings, the rest on checks, what held, its own standing and nits. Its review of #81 was a fifth of that.
- **Antigravity as an author** has written #57, #62 and #70 to #75, the last six on the editor's screens and the
  look's controls. Review found a P2 in #72 and two in #75, as it has in pull requests of that size by the other
  two; what its own drafts tend to need is in [`antigravity.md`](antigravity.md).
- **Claude Code** checks real camera and phone files against the specifications in its reviews (#51, #52). Its first
  review of #58 missed what a failed move left behind; the list in [`claude-code.md`](claude-code.md) is what its
  own first drafts tend to miss.
- **Two reviewers have each found what the other did not**, on #77 and on #79. Two pull requests are too few to say
  how often either is wrong.
