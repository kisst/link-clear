# 0009. Decode redirect targets exactly as the ClearURLs add-on does

- **Status:** Accepted
- **Date:** 2026-12-11

## Context

Many shared links are wrappers whose real destination is in a parameter:
Google `/url?q=`, Facebook `l.php?u=`, Outlook Safe Links `?url=`, Bing
`/ck/a?u=a1<base64>`. [ADR 0003](0003-opt-in-network-unshortening.md) relies on
the cleaning engine to unwrap these offline.

Until 1.0.x the engine took group 1 of a `redirections` pattern, decoded it
once with `java.net.URLDecoder` and used the result, whatever it was. That:

- couldn't unwrap a destination encoded any other way (base64) or more than
  once;
- turned a literal `+` into a space;
- accepted a decoded value that was not a link at all, so a pattern that
  captured the wrong thing replaced the shared link with garbage, or with a
  `javascript:` URL.

In 2026-11 the ClearURLs add-on solved the same problem upstream:

- **`redirectRules`**, a declared redirect: a regex, decoding steps
  (`urlDecode`, `formDecode`, `base64Decode`, `base64UrlDecode`, `urlEncode`,
  `base64Encode`) applied to chosen capture groups, a `§n§` template, and an
  optional scheme for host-only destinations;
- a strict decoder for legacy `redirections`: percent-decode until stable,
  reject malformed escapes, invalid UTF-8 and control characters, and accept
  only http(s) URLs with a host, or host paths completed with `http://`.

The rules repo vendors the add-on's decoder and validates `redirectRules` with
it in CI.

## Decision

1. **Port the add-on's decoder instead of inventing a format.** The app reads
   `redirectRules` and decodes both kinds of redirect as
   `core_js/utils/decodeRedirectTarget.js` does, including rule order
   (declared rules first, then `redirections` not shadowed by one), skipped
   entries and fall-through to the next rule. Rules written for either the app
   or the add-on behave the same in both.
2. **The add-on's contract tests are the spec.** `RedirectContractTest` ports
   the cases of the add-on's `redirect-decoder.contract.test.cjs`; the rules
   repo's own test cases run the vendored add-on code. A rule fix must pass
   both.
3. **Validate URLs with OkHttp's `HttpUrl`.** The add-on uses the WHATWG URL
   parser. `HttpUrl` follows the same standard for http(s) and is already in the
   APK through `:unshorten`, so `:core` depends on OkHttp, but only for
   `okhttp3.HttpUrl`. `CoreBoundaryTest` fails if `:core` imports anything else
   from OkHttp, so the network boundary of
   [ADR 0004](0004-three-module-split.md) still holds: `:core` never makes a
   request.
4. **Lenient loading, strict validation.** The engine skips a `redirectRules`
   entry it can't use, as the add-on does, so a newer default ruleset with an
   unknown step still loads. Rules the user writes (local or URL extensions)
   are validated with the rules repo's CI checks and rejected with the reason.

## Consequences

- Base64 and multiply-encoded destinations can be unwrapped, offline, with
  rules alone: Bing click tracking and Outlook Safe Links are the first.
- A redirect never produces anything but an http(s) link. Some links that
  1.0.x "unwrapped" into a non-link are now left as they are; legacy rules
  whose capture is a bare host path now gain `http://`.
- Behaviour follows the add-on. When upstream changes the decoder, the rules
  repo's vendored copy and this port must be updated together; the ported
  contract tests show what changed.
- Where WHATWG and `HttpUrl` disagree on an exotic URL, the app may accept or
  reject a target the add-on wouldn't. No case in the contract is affected.
