# Repository Guidelines

## Working Alongside Other Agents

These rules bind every agent that works on Latent. The owner set them on 2026-10-21 and made them simpler on
2026-12-30; the reasons are in [`docs/architecture/decisions.md`](docs/architecture/decisions.md). A rule is stated
here once: other pages link to it and do not say it again. Who looks after which files, what is claimed and what is
handed over is in [`docs/HANDOFF.md`](docs/HANDOFF.md): read it before starting, claim an item there before you
start it, and log it there when it is done.

### Who does what

- **Claude Code, Codex and Antigravity are peers** (since 2026-12-23): each may author and review code, tests and
  docs anywhere in the repository, once the item is claimed on the board.
- **Each looks after an area**: it knows that code best and keeps its queue on the board. That does not say who may
  change it.
  - **Claude Code**: everything but the image decoders—editor, renderers and shaders, library, backup, sync,
    location, map, UI, CI and docs. It may run on the owner's computer and in cloud sessions at the same time.
  - **Codex**: the image decoders (TIFF, Sony ARW, DNG, lossless JPEG, JPEG XL with `third_party/jxlatte`, the MPF
    preview), their tests and fixtures.
  - **Antigravity**: [`docs/REVIEW_GUIDE.md`](docs/REVIEW_GUIDE.md) and its own assessment notes under
    `docs/architecture/`. It works on `agy/` branches.
- **Which model an agent runs on is the owner's choice of the day, not a rule.** What is in use, and what each
  agent's work has shown, is a note in [`docs/agents/README.md`](docs/agents/README.md) that the owner changes at
  will.
- **A change in an area another agent looks after** says so in its claim, and reuses what that area already has:
  ask on the board before writing a second parser, validator or path rule
  ([`docs/DEVELOPMENT_GUIDE.md`](docs/DEVELOPMENT_GUIDE.md)). Whether it is reviewed is decided as for any other
  change, by what it could do (below).
- **A reviewer does not patch the branch it reviews**, unless the owner asks: what it finds goes into the review, or
  into the author's queue on the board.
- **How code is written**, by every agent: [`docs/DEVELOPMENT_GUIDE.md`](docs/DEVELOPMENT_GUIDE.md), with a page
  for each agent's own work under [`docs/agents/`](docs/agents/) ([`claude-code.md`](docs/agents/claude-code.md),
  [`codex.md`](docs/agents/codex.md), [`antigravity.md`](docs/agents/antigravity.md)).
- **The owner** decides the package name, keys and secrets, what ships, what waits for a phone, and between
  agents who disagree. No agent decides that for them: the question goes under "Waiting for the owner" in
  `docs/TODO.md`.

### Each agent in its own worktree

- Work in a git worktree of your own, on a branch of your own, made from `origin/main`
  (`git worktree add <dir> -b <prefix>/<topic> origin/main`): Claude Code under `.claude/worktrees/`, Codex and
  Antigravity where their tools put worktrees, or in a sibling folder such as `../CameraManager-codex`. Never inside
  another agent's worktree.
- The owner's checkout (`/Users/byeonggon/Sources/CameraManager` on their computer) is theirs: no agent edits,
  commits, stashes or switches branches there.
- Branch prefixes: `claude/` or `ccr-` for Claude Code, `codex/` for Codex, `agy/` for Antigravity.
- The stash is shared by every worktree: no bare `git stash`. Stage the paths of your task, never `git add -A`.
- A new worktree has no `local.properties` (the Android SDK's path, never committed): copy it from your own setup
  before building.
- Remove a worktree and its branch once its work is on `main`.

### Getting to main

A change takes one of two ways to `main`, by what could go wrong if it shipped. Its pull request says which and
why. In doubt it takes the first, and a reviewer or the owner may move it there.

Either way, what is merged is what was checked: CI has passed on the head that is merged; a review that is waited
for covers that head, but for the fixes that need no second look (below); and where `main` has moved under files
the change touches, `main` is brought in and CI runs again first.

- **Reviewed before it is merged**: a change that could do harm that is hard to undo, or that switches off what
  would catch such harm. No agent merges one unreviewed on its own judgement, whatever the hurry.
  - *The owner's photos and data*: the Room schema and migrations, the backup format, whatever moves, deletes,
    trashes or overwrites photos, originals, sidecars or edits (the phone's `MediaStore` included), and the locks,
    cancellation and caches of saving, backup and sync.
  - *What comes in from outside*: decoders and parsers of files from cameras, cards, other apps and the network
    (`raw/`, `third_party/`, the MPF preview, backup, Timeline and preset files), and the seam between decoders and
    the rest (`ArwImage`, `LensProfile`, `RawDeveloper`, `LensCorrection`, `RawRenderer`, `RawCache`, what
    `LinearImage` means).
  - *The picture that comes out*: colour, precision, white balance, demosaicing, the look, crop, orientation, and
    what a saved edit means (`renderVersion`); and buffers, threads, locks, cancellation or caches wherever they
    could mix up photos, change what comes out, lose a write or stall ordinary use.
  - *Privacy*: permissions, network access, location data.
  - *What ships and what guards it*: signing, the release and nightly workflows, what CI enforces (a check taken
    out or loosened, the rules by which a job is skipped, the guard scripts), a new dependency, native code, the
    ABIs, an update of `third_party/`.
  - *These rules*: who may review, what is on this list and when a pull request may be merged, even when changed
    only in documentation or agent instructions. The rules of the target branch judge such a pull request, not its
    own, and it is merged only on the owner's word.
- **Merged once CI is green**: every other change. That is most work on screens; a cache's size, scheduling, speed
  and memory in code that the list above does not name; and a new layout of CI's jobs that runs the same checks
  under the same conditions. A test that shows the same pixels and files coming out does not take a change to a
  decoder, the seam, colour, crop, orientation or shared buffers and threads off the list: such a test says
  nothing of cancellation, locks, memory or the sizes it did not try. Such a change may be reviewed when there is
  room and is owed no review afterwards: a review that is wanted is asked for on the board like any other item,
  with who and by when.
- **A pull request that holds both kinds** is of the first kind as a whole.
- **Straight to `main`, without a pull request**: documentation, tests, a small fix with its test, in any area and
  of the second kind. Before pushing, bring `origin/main` in, run what CI runs (`testDebugUnitTest lintDebug
  lintRelease assembleDebugAndroidTest`, then `git diff --exit-code -- app/schemas`), and push a fast-forward. A
  session that cannot run those, or may not push to `main` (a cloud session), opens a pull request.

Who reviews, and what follows a review:

- **One reviewer of another model family than the author's**, who reads the whole diff, covers each risk of the
  list above that the change touches, and checks what it finds against the base and the head: the numbers, the
  failure and cancellation paths, who is harmed, and whether the fix asked for is enough. A review that cannot say
  which family wrote it (its model `unverified`, from an agent that runs models of more than one family) counts as
  that reviewer's once the owner has said which it was.
- **A second reviewer when there is room.** Reviewers have found different things in the same pull request
  ([#77](https://github.com/noctilane/Latent/pull/77), [#79](https://github.com/noctilane/Latent/pull/79)); the
  owner decides whether there is room, and between reviewers who disagree.
- **When no reviewer of another family can**, a fresh session of the author's own family may review. It says so in
  its first line, with which risks it did and did not cover, and the owner decides whether that is enough. Until
  then the pull request waits, under "Waiting for the owner" in `docs/TODO.md`.
- **Fixes after a review.** A fix for a P0, P1 or P2 finding is checked by the reviewer who found it (the fix and
  the callers it reaches, not the pull request again), or by another reviewer of another family when that one
  cannot. Fixes for P3 findings and nits are not reviewed again, unless the fix itself changes something on the list
  above in more than a trivial way: the author says so and asks. A finding still open after two rounds of fixes goes
  to the owner, who may accept it as a follow-up ([`docs/REVIEW_GUIDE.md`](docs/REVIEW_GUIDE.md)).
- **The owner may set a review aside** for a named pull request: merge it, or tell an agent to, without its review
  or with a finding open. A comment on the pull request then says who said so, when, and what was not reviewed. An
  agent does not take one such word for the next pull request.

A run with a goal:

- When the owner gives a goal and says how far it goes (to a pull request, or to `main`), the agent goes that far
  without asking at each step: claim, change, pull request, review, fixes, merge.
- To `main` means by the rules above, with nothing left out for the run's sake. A change of the second kind is
  merged once CI is green on the head that is merged. A change of the first kind is merged once its review says
  LGTM, fixes for P0 to P2 checked again, and CI is green on that head: an agent that can call the reviewer (a
  session on the owner's computer) asks for the review itself; one that cannot stops at the pull request and says
  what it waits for.
- Never part of such a run: a change to these rules, a release or its tag, a pull request on which reviewers
  disagree or an owner's decision is open.
- A pull request merged this way says how it is taken back (the merge commit to revert). Reverting brings back
  code, not a photo that was deleted: that is why the first kind waits for its review.

Always:

- Never push with force to `main`, never rewrite another agent's commits, and never skip, disable or loosen a test
  to get green.
- Every commit names its agent: Claude Code's `Co-Authored-By: Claude ...` line, or a trailer line `Agent: Codex`
  or `Agent: Antigravity`.

### Publishing PR reviews

- How bad a finding is (P0 to P3 and nits), and what a review holds and leaves out, is in
  [`docs/REVIEW_GUIDE.md`](docs/REVIEW_GUIDE.md), the same for every reviewer.
- When the owner asks for a PR review, publish the completed findings and conclusion on that PR as part of the
  request, then link the posted review in the chat. No separate publication confirmation is needed unless the
  owner explicitly asks for a private or chat-only review.
- The first line of a review names the agent, its model and reasoning effort and where they are known from (the
  harness, or the owner's word when asking for the review), the commit inspected and the outcome. What is not known
  is written `unverified`: never infer a setting from a model's name or from its answers.
- Post a review even when no bugs are found; a short LGTM is enough. Because every agent posts through the owner's
  single GitHub account (`gh`), which cannot approve or request changes on its own PR, always publish with
  `--comment` and state the outcome in the body. A review merges nothing by itself: the rules above do.

## Project Structure & Module Organization

Latent is a Kotlin/Compose Android app for USB imports, editing, and geotagging.

- `app/src/main/java/com/byeonggon/latent/`: application code; `camera/` handles MTP sync, `data/` storage and Room, `raw/` decoding, `enhance/` image processing, and `ui/` screens and view models.
- `app/src/main/res/`: English, Korean, and Japanese resources. `app/src/main/assets/`: the subject and sky mask models and their licenses.
- `app/src/test/`: JVM tests; `app/src/androidTest/`: device tests; `app/schemas/`: committed Room schemas.
- `third_party/jxlatte/`: vendored Java JPEG XL decoder, built as `:jxlatte`.
- `docs/`: releases, backup format, roadmap, and device checklists. `store/`: store graphics.

## Build, Test, and Development Commands

Run the Gradle wrapper from the repository root. CI uses JDK 21; compile SDK is 37; devices require Android 15/API 35 or newer.

- `./gradlew assembleDebug`: build the debug APK.
- `./gradlew installDebug`: install on a device or emulator; launch "Latent Debug" there (`com.latentimage.latent.debug`, beside the nightly, with its own database and `DCIM/Latent Debug` library).
- `./gradlew testDebugUnitTest`: run JVM tests.
- `./gradlew lintDebug lintRelease assembleDebugAndroidTest`: run Android Lint and compile instrumentation tests, matching CI checks.
- `git diff --exit-code -- app/schemas`: verify committed schemas after building.
- `./gradlew assembleRelease -PdebugSignedRelease`: build a minified release APK signed with the local debug key.

## Coding Style & Naming Conventions

Follow official Kotlin style (`kotlin.code.style=official`), four-space indentation, and surrounding code. Use PascalCase for classes and composables, camelCase for functions and properties, and lowercase underscore names for Android resources. Keep feature code in its existing package. Android Lint is configured; no standalone formatter is configured.

## Testing Guidelines

Tests use JUnit 4, Robolectric, and Compose UI testing. Name classes `*Test` or `*OnDeviceTest`, with descriptive camelCase test methods. Add regression coverage for changed behavior; no numeric coverage threshold is configured. Room changes require a version bump, migration, and committed schema. Consult `docs/DEVICE_CHECKS.md` for GPU, USB, and real-photo checks. Run device tests through `adb shell am instrument`; see README for sample arguments. Avoid `connectedAndroidTest` on personal installations: its cleanup uninstalls the app and removes its database.

## Commit & Pull Request Guidelines

Commit your changes after each completed task, including documentation updates, with the trailer that names your agent (above). Stage only files belonging to your task; leave other agents' changes out.

History uses descriptive imperative subjects such as “Compile the tests that run on a phone in CI”; follow that style. Keep commits focused. PRs should explain the problem, resulting behavior, and checks performed; link relevant issues and include screenshots for UI changes. State which device checks remain unverified.

## Privacy & Configuration

Keep photos and location data on-device; online maps require explicit opt-in. Never commit signing keys, `keystore.properties`, or `local.properties`. Preserve original photos and migration paths when changing storage.
