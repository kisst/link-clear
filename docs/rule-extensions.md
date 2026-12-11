# Rule extensions

Link Clear cleans links with its default ruleset,
[Link Clear rules](https://github.com/kisst/link-clear-rules). In Settings →
Rules you can add your own rules on top of it, fix a default rule that breaks
a site, or load a ruleset someone else maintains. This page shows how, with
examples you can paste into the app.

For how to write the patterns themselves (escaping, deciding what is tracking,
more examples), see
[Writing rules](https://github.com/kisst/link-clear-rules/blob/main/docs/writing-rules.md)
in the rules repo. Extensions use the same format.

- [How sources combine](#how-sources-combine)
- [A first local extension](#a-first-local-extension)
- [Fixing a default rule](#fixing-a-default-rule)
- [Extensions from a URL](#extensions-from-a-url)
- [Changing the default location](#changing-the-default-location)
- [Troubleshooting](#troubleshooting)

## How sources combine

Settings → Rules lists:

1. **Link Clear rules**, the default ruleset. It is bundled with the app, so
   cleaning works offline. "Update rules now" refreshes it from
   `https://kisst.github.io/link-clear-rules/`.
2. **Extensions**, in the order you added them. Each is either:
   - **local**: rules you paste into the app; they never touch the network;
   - **from a URL**: an https address the app downloads from when you add it
     and whenever you tap "Update rules now".

The enabled sources are merged top to bottom into one ruleset. Each provider
(the named blocks inside `"providers"`) is taken from the **last** source that
defines that name. A provider with a new name is simply added.

Switching a source off removes its rules at once; switching it on brings them
back. Removing an extension deletes its rules. The default can be switched off
but not removed.

## A first local extension

Say `example.org` adds `session_tag=...` to every link it shares. In Settings →
Rules, tap **Add local rules**, give it a name, and paste:

```json
{
  "providers": {
    "example.org": {
      "urlPattern": "^https?:\\/\\/(?:[a-z0-9-]+\\.)*?example\\.org",
      "rules": ["session_tag"]
    }
  }
}
```

The editor has the same example built in: tap **Insert example** to fill an
empty editor with it, or **Help** for an offline summary of the format and
the rules below.

Tap **Save**, then share a link to Link Clear:

```text
https://www.example.org/a?session_tag=1&utm_source=nl&id=2
-> https://www.example.org/a?id=2
```

`session_tag` is removed by your extension and `utm_source` by the default
rules, which still apply; `id` stays.

Only `urlPattern` is required. Leave out the fields you don't need (`rules`,
`exceptions`, `redirections`, `rawRules`, `referralMarketing`,
`completeProvider`). Several providers can go in one extension.

The rules are checked when you save. A mistake is reported with the provider's
name, for example *Provider "example.org" has an invalid pattern:
(unclosed*, and nothing is saved until it is fixed.

## Fixing a default rule

To change a default provider, define a provider with **the same name** in an
extension. It replaces the default provider completely; nothing is merged
field by field. So start from a copy of the default provider and change only
what you need.

Example: you want X links to keep the `a` parameter. The default `x` provider
is:

```json
"x": {
    "urlPattern": "^https?:\\/\\/(?:[a-z0-9-]+\\.)*?x.com",
    "rules": ["(?:ref_?)?src", "s", "cn", "ref_url", "t", "a"],
    "exceptions": ["^https?:\\/\\/x.com\\/i\\/redirect"]
}
```

Add a local extension with the same provider, minus `"a"`:

```json
{
  "providers": {
    "x": {
      "urlPattern": "^https?:\\/\\/(?:[a-z0-9-]+\\.)*?x.com",
      "rules": ["(?:ref_?)?src", "s", "cn", "ref_url", "t"],
      "exceptions": ["^https?:\\/\\/x.com\\/i\\/redirect"]
    }
  }
}
```

```text
https://x.com/someone/status/2115653182814613911?a=uimaJy3bBcbyfnLBrjs&s=20
-> https://x.com/someone/status/2115653182814613911?a=uimaJy3bBcbyfnLBrjs
```

To find the current version of a default provider, search for its name in
[data.min.json](https://github.com/kisst/link-clear-rules/blob/main/data.min.json).
Provider names are case-sensitive (`LinkedIn`, `x`, `globalRules`).

Two things to keep in mind:

- **`globalRules` applies to every link.** You can override it the same way,
  but your copy then has to contain every global rule you still want; anything
  you leave out stops being removed everywhere.
- **Your copy doesn't follow updates.** When the default provider gains a rule,
  your override won't have it. If a default rule is wrong for everyone, please
  report it at <https://github.com/kisst/link-clear-rules/issues> so it can be
  fixed at the source.

## Extensions from a URL

Tap **Add URL** and enter an https address that serves a ruleset in this
format, such as a file in a Git repository or on a web server:

```text
https://raw.githubusercontent.com/<user>/<repo>/main/my-rules.json
```

- The app downloads it right away and again whenever you tap "Update rules
  now". It never checks for updates on its own.
- Downloads run only on an unmetered connection (usually Wi-Fi). On mobile
  data the download waits.
- Each download is checked like local rules: it must parse, contain at least
  one provider, and every pattern must compile. A download that fails the check
  is not used. The last good copy stays in use, and the error is shown under
  the extension.
- Only https is accepted. A downloaded ruleset is checked, not authenticated:
  add URLs you trust, because whoever controls the file controls how your links
  are cleaned.

To share rules with others, publish the file the same way. A URL extension
with more than one provider is fine; it doesn't need to be a complete ruleset.

## Changing the default location

Tap the edit icon next to **Link Clear rules** to download the default ruleset
from somewhere else, for example your own mirror of Link Clear rules.

- The URL must serve a **complete** ruleset: 50 to 5000 providers, including
  `globalRules`, `google` and `amazon`. Partial rules belong in an extension.
- Saving a new location discards the previous download, so the bundled rules
  apply until the new location has been downloaded successfully. The app
  starts that download as soon as you save.
- **Reset to default** in the same dialog switches back to
  `https://kisst.github.io/link-clear-rules/` and downloads from there.
- A download from your own location is kept after app updates. The bundled
  rules in a newer app version don't replace it.

## Troubleshooting

| You see | Meaning | What to do |
|---------|---------|------------|
| *Not a valid ClearURLs-format ruleset: ...* | Not valid JSON, or a provider has no `urlPattern` | Check brackets, commas and quotes |
| *Provider "name" has an invalid pattern: ...* | Not a valid regular expression | Often a missing `\\` before `.`, `/` or `?` |
| *Ruleset has no providers* | `"providers"` is empty | Add at least one provider |
| *Downloaded rules are not a complete ruleset* | The default location serves partial rules or no rules | Use a complete ruleset, or add it as an extension |
| *Download failed: ...* (other) | Network error, timeout or HTTP error | Open the URL in a browser; the app retries a few times |
| *Download failed: ...* (other) | Network error, timeout or HTTP error | Check the URL in a browser; the app retries a few times |
| *Not downloaded yet* | No successful download yet; for the default, the bundled rules are in use | Tap "Update rules now" on Wi-Fi |
| A rule doesn't apply | Name case differs (`UTM_SOURCE`), `urlPattern` or an exception doesn't fit, or the source is off | Copy names from the real link |
