# Agent instructions

## Commits

Commit messages and pull request titles follow
[Conventional Commits v1.0.0](https://www.conventionalcommits.org/en/v1.0.0/).
Pull requests are squash-merged, so the PR title becomes the commit on `main`.

## Pull requests must be green to merge

`main` requires two status checks: `build` (`.github/workflows/ci.yml`) and
`semver bump` (see below). A PR merges only when both are green, and only
when it is up to date with `main`. Run the build before pushing:

```sh
./gradlew testFdroidDebugUnitTest assembleFdroidDebug lintFdroidDebug
```

## Every code change bumps the version

The app version is `versionName` in `app/build.gradle`, and it follows
[Semantic Versioning 2.0.0](https://semver.org/). A pull request that changes
what ships in the app bumps it in the same pull request. That covers anything
under `app/src/main` or a flavour source set, dependencies, the manifest and
resources. The bump follows the Conventional Commit type of the change:

| Change in the PR | Bump | Example |
|---|---|---|
| Breaking: `!` after the type, or a `BREAKING CHANGE:` footer | MAJOR | 4.2.1 → 5.0.0 |
| `feat` | MINOR | 4.2.1 → 4.3.0 |
| `fix`, `perf`, `refactor`, `build` or a dependency bump that changes the app | PATCH | 4.2.1 → 4.2.2 |
| Only `docs`, `ci`, `test`, `style` or `chore` that leaves the app untouched | none | — |

- **One bump per pull request**, measured from the `versionName` on `main`.
  When a PR holds several commits, the highest bump wins. Don't bump once per
  commit.
- **Rebase onto the latest `main` before merging, and recheck the number.**
  If `main` moved to a new version in the meantime, bump from that version.
  Two PRs must never ship the same `versionName`.
- A major bump resets minor and patch to 0, and a minor bump resets patch to 0.
- **Raise `versionCode` by one with every new `versionName`**, and leave it
  alone otherwise. F-Droid reads this literal and only builds a tag whose
  versionCode is higher than the last. Play doesn't use it: the release
  workflow sets its own (`1000 + run number`).
- **Never tag a version by hand.** After the merge the release workflow builds
  the Play bundle and tags the commit with the new `versionName`, and F-Droid
  builds that tag. Both stores get the same version from the same commit.
- **Release notes** for Play are `metadata/<locale>/changelogs/default.txt`,
  since no file can be named after a versionCode CI picks. Rewrite them in
  every locale with the minor or major bump, at most 500 characters each.
  F-Droid shows them too, unless there is a `<versionCode>.txt`. Add one in
  every locale when the notes mention something F-Droid builds lack, such as
  rain alerts.

### CI enforces it

The `version-bump` workflow (`.github/workflows/version-bump.yml`, logic in
`.github/scripts/check_version_bump.py`) fails a pull request whose bump is
wrong. It works out the required bump like this:

- **What ships in the app:** files under `app/src/` (except the `test*` and
  `androidTest*` source sets), `app/build.gradle`, `app/proguard-rules.pro`,
  and the root `build.gradle`, `settings.gradle`, `gradle.properties` and
  `gradle/libs.versions.toml`. If the PR touches none of them, it needs no
  bump and must leave `versionName` alone.
- **Otherwise it needs at least a patch bump**, even for a `chore`, `docs` or
  `test` that does touch those files. The highest type among the PR title, the
  PR body (a `BREAKING CHANGE:` footer) and **every commit in the PR** raises
  it to minor or major per the table above. Write each commit as a Conventional
  Commit: the check reads all of them, not only the title.
- **The new `versionName` is exactly one step from `main`**: the next patch,
  minor or major, with the lower parts reset. Skipped numbers (4.0.0 → 4.0.2),
  a minor bump without resetting patch (4.0.0 → 4.1.1) and going backwards all fail.
- **`versionCode` is one higher than on `main`** when `versionName` changes, and
  the same as on `main` when it doesn't.
- **A bigger step than needed is allowed.** Use it to catch up when changes
  reached `main` without a bump, for example a `fix` PR that bumps minor
  because an earlier `feat` was never counted.
- The PR title must itself be a Conventional Commit.

Before opening or updating a PR, run the same check locally against `main`:

```sh
git fetch origin main
PR_TITLE="feat(map): one-tap alert mute" PR_BODY="" \
  python3 -I .github/scripts/check_version_bump.py origin/main HEAD
```

If it fails after `main` moved, rebase onto `main` and bump from the new
version. Don't edit the script to make a PR pass. A change to the rules goes
in its own `ci` PR that updates this section too.
