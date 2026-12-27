# User-facing changelog fragments

This directory holds the Dobber user-facing changelog for
`keycloak-2fa-email-authenticator`. Each change that a general user would
notice is recorded as one dated Markdown fragment. `ds-web`'s changelog
builder reads those fragments and publishes them on the product changelog.

The fragment format is the same one `ds-web` consumes. Keep path, frontmatter,
and bullet prefixes exact so the builder can parse every repo the same way.

## How to add a fragment

1. Decide whether the change is user-facing. Write a fragment only when a
   general user would notice it: passkeys, social sign-in, email sign-in
   codes, theme or branding, and similar account or sign-in changes.
2. Create `changelogs/entries/YYYY-MM-DD-<slug>.md`. Use the calendar date of
   the change and a short lowercase slug (`email-signin-code`,
   `passkey-login`).
3. Fill in the YAML frontmatter and one or more Markdown bullets, using the
   format below.
4. Commit the fragment in the same pull request as the user-facing change.

Internal-only work does not get a fragment. That includes Keycloak SPI
details, formulas, secret configuration, CI, and refactors a user cannot see.

## Fragment format

**Path:** `changelogs/entries/YYYY-MM-DD-<slug>.md`

**YAML frontmatter**

| Field  | Value |
| ------ | ----- |
| `date` | `YYYY-MM-DD`. Must match the date in the filename. |
| `apps` | One or more of `ds`, `geek`, `gp`, `dn`, or `all`. Most Keycloak account and sign-in changes use `all`. |

**Body:** Markdown bullets. Each bullet starts with exactly one of these
prefixes, which the changelog UI turns into pills:

- `[New]`
- `[Improved]`
- `[Fixed]`
- `[Removed]`

Use no other prefix. Write the rest of the bullet in plain language for a
general user.

### Example

File: `changelogs/entries/2026-12-27-email-signin-code.md`

```markdown
---
date: 2026-12-27
apps:
  - all
---

- [New] You can sign in with a code sent to your email.
- [Improved] The sign-in page shows which address the code was sent to.
```

A change that affects only one product lists that app instead of `all`:

```yaml
apps:
  - geek
```

## Content rules

Write for a public, general-user audience.

Include only changes that genuinely interest general users, for example:

- passkeys
- social sign-in
- email sign-in codes
- theme or branding on the sign-in or account screens

Leave out:

- internal Keycloak SPI details
- formulas
- secret configuration
- hostnames, credentials, and other operational internals

If a change is invisible to a signed-in user, skip the fragment.

## How `ds-web` uses these files

`ds-web`'s changelog builder collects fragments in this format from the
Dobber repos, groups them by date and app, and renders the `[New]`,
`[Improved]`, `[Fixed]`, and `[Removed]` prefixes as UI pills. A fragment
that drifts from this format will not show up correctly on the published
changelog.
