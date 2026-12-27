# AGENTS.md

DobberSports fork of the Keycloak email OTP authenticator, login theme, and
related sign-in flows for `ds`, `geek`, `gp`, and `dn`.

These rules apply to agents and humans.

**`main` is production.** A push to `main` builds the Keycloak image. Never
push to `main`. Work on a branch and open a **draft** pull request.

## User-facing changelog

Every user-facing change in `keycloak-2fa-email-authenticator` includes a
dated fragment at `changelogs/entries/YYYY-MM-DD-<slug>.md`.

Follow `changelogs/README.md` for the fragment format. That is the same
format `ds-web`'s changelog builder consumes:

- YAML frontmatter with `date: YYYY-MM-DD` (matching the filename) and
  `apps:` listing one or more of `ds`, `geek`, `gp`, `dn`, or `all`
- Markdown bullets prefixed strictly with `[New]`, `[Improved]`, `[Fixed]`,
  or `[Removed]`
- Public, general-user wording only

Most Keycloak account and sign-in changes use `apps: [all]`. Write a
fragment for changes a general user would notice, such as passkeys, social
sign-in, email sign-in codes, or theme and branding. Do not write a
fragment for internal Keycloak SPI details, formulas, secret configuration,
or other work a user cannot see.

Commit the fragment in the same pull request as the user-facing change.

## Docs-only CI

A change limited to `changelogs/**`, `AGENTS.md`, `*.md`, and `docs/**`
does not run the Maven or Docker workflows. A mixed change that also
touches code, theme, or workflow files still builds.
