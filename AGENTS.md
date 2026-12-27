# AGENTS.md

DobberSports fork of the Keycloak email OTP authenticator, login theme, and
related sign-in flows for `ds`, `geek`, `gp`, and `dn`.

These rules apply to agents and humans.

**`main` is production.** A push to `main` builds the Keycloak image. Never
push to `main`. Work on a branch and open a **draft** pull request.

## User-facing changelog

A change that a visitor of the web apps can notice, such as passkeys, social
sign-in, sign-in codes, or the look of the sign-in pages, gets an entry in
their public changelog. All entries live in `crimsonvspurple/ds-web`, in
`changelogs/entries/`, also the one for a change made here: `ds-web`'s build
reads only that folder, and a site shows an entry only after a `ds-web`
build. This repository keeps no entries.

- Open a `ds-web` pull request with the entry, and merge it once the change
  is live. The pull request here links it.
- The format and the wording rules are in `changelogs/README.md` of `ds-web`.
  Most sign-in changes use `apps: [all]`.
- A provider that is built but switched off in the realm is not live. Its
  entry waits until it is switched on.
- Internal SPI details, secret configuration, tests, and CI get no entry.

## Docs-only CI

A change limited to `AGENTS.md`, `CLAUDE.md`, any `*.md`, and `docs/**` does
not run the Maven or Docker workflows. A mixed change that also touches
code, theme, or workflow files still builds.
