# 0008. Maintain our own rules fork; relocatable default plus extensions

- **Status:** Accepted
- **Date:** 2026-11-22
- **Supersedes:** [ADR 0001](0001-bundle-and-reuse-clearurls-ruleset.md)

## Context

ADR 0001 made the upstream ClearURLs ruleset the app's only source of cleaning
rules, on the basis that it is "kept current by many contributors". In practice
that left Link Clear unable to fix missing rules on its own schedule:

- Temu links were not cleaned at all. The request had been open upstream since
  2025-08 ([ClearURLs/Rules#177](https://github.com/ClearURLs/Rules/issues/177)),
  and the PR adding the rules was closed without ever reaching GitLab, the only
  place upstream accepts merge requests.
- Between 2025-07 and 2026-10 upstream merged no outside contributions and had a
  single maintainer. Activity picked up again in 2026-11, but we can't build a
  product on the hope that it continues.
- "Update rules now" downloaded exactly the ruleset we bundled, so the app had no
  way to deliver a rule fix without upstream acting first.
- Users had no way to fix or extend cleaning themselves.

## Decision

1. **Link Clear rules is the default ruleset.**
   [kisst/link-clear-rules](https://github.com/kisst/link-clear-rules) is a fork
   of `gitlab.com/ClearURLs/rules` that keeps upstream's full history and format.
   - Our additions are appended at the end of `data.min.json`, so they can be
     offered upstream as-is.
   - A weekly workflow opens a PR whenever upstream has new commits. A maintainer
     reviews and merges it.
   - CI validates every change. Only `main` is published, to
     `https://kisst.github.io/link-clear-rules/`, and only after the checks pass.
   - The app bundles a hash-verified snapshot of the published minified build
     (`scripts/update-bundled-rules.sh`). The snapshot's source commit is
     recorded in `core/src/main/resources/linkclear/SOURCE`.

2. **The default location can be changed.** "Update rules now" downloads the
   default ruleset from our Pages URL unless the user points it somewhere else
   (for example a self-hosted mirror) in Settings. "Reset to default" restores
   our URL. Wherever it comes from, the default must still pass the strict
   complete-ruleset check (provider-count band, long-standing providers present).

3. **Extensions sit on top.** Users can add any number of:
   - **remote extensions:** https URLs, for community-maintained rulesets;
   - **local extensions:** rules pasted into the app, which never touch the
     network.

   Extensions use the same ClearURLs format and may be partial. They are
   validated before use: the rules must parse, contain at least one provider,
   and every pattern must compile. Sources are merged in order, and an extension
   that defines a provider with the same name as a default provider replaces it.
   That lets users fix a bad rule without waiting for a release.

4. **Stale downloads don't override newer bundles.** After an app update, the
   downloaded copy of the default rules is discarded, so the newer bundled
   snapshot applies until the next refresh. A download from a user-chosen
   location is kept. The old upstream ClearURLs download saved by earlier
   versions is deleted.

5. **We keep contributing upstream.** Additions that make sense for everyone are
   also offered to ClearURLs. When upstream ships an equivalent provider, ours is
   removed in the sync PR.

## Consequences

### Positive

- Rule fixes (Temu first) ship on our schedule, both in releases and through
  "Update rules now".
- Users can fix or extend cleaning themselves, and can self-host the default.
- Everything stays in the ClearURLs format, so upstream improvements keep
  flowing in through the sync PRs.

### Negative / trade-offs

- We now maintain a ruleset, which ADR 0001 tried to avoid: reviewing upstream
  syncs, resolving conflicts, and keeping our additions working.
- The default download host moves from `rules2.clearurls.xyz` to GitHub Pages
  under our account.
- User-added remote extensions are another network destination. Like the
  default refresh, they are contacted only when added or when the user taps
  "Update rules now".
- Downloads are validated, not authenticated (the same limitation as in
  ADR 0001). The published SHA-256 is checked by the bundling script but not yet
  by the app's downloader.

## Attribution

The rules remain LGPL-3.0, © Kevin Röbert and the ClearURLs contributors plus
the contributors to Link Clear rules. Credit is shown in the app's Settings and
in the README.
