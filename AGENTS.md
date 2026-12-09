# Agent instructions

## Commits

Commit messages and pull request titles follow
[Conventional Commits v1.0.0](https://www.conventionalcommits.org/en/v1.0.0/).
Pull requests are squash-merged, so the PR title becomes the commit on `main`.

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
- **Don't touch `versionCode`.** The release workflow sets the Play
  versionCode (`1000 + run number`). The literal in `build.gradle` is what
  F-Droid reads. Leave it to whoever cuts an F-Droid release.
