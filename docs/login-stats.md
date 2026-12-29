# Login stats and alerts

Keycloak writes login success and failure rollups so a sudden spike in real
sign-in problems is visible without crawler noise. No new service is required,
and the realm configuration stays as it is.

The file is:

`/var/log/ds-errors/keycloak.login-stats.log`

Rotation is by size: 10MB, then five backups. Lines are JSON. They contain
counts by window, provider, and client. They do not contain user ids, emails,
IP addresses, or tokens. A caller can put any text into the provider or the
client id of a URL, so a name that is not one of ours is written as `other`.

## What is counted

The `ds-server-errors` listener already receives every event. Login stats use
that same listener.

- **Success:** `LOGIN`. A social sign-in is counted once from `LOGIN`.
  `IDENTITY_PROVIDER_LOGIN` is ignored so it is not counted twice. When
  `identity_provider` is absent the provider is `password`, unless the login
  was an email code (`ds_login_method=email-code`). Otherwise it is
  the alias (`google`, `apple`, `x`, `facebook`, `linkedin`, `dobbersports`).
  Only a person who signs in counts. These `LOGIN` events are left out:
  - one with a `grant_type`. It comes from the token endpoint, where a service
    such as ds-api signs its own user in.
  - one where the session cookie was enough (the client session has the
    `SSO_AUTH` note), such as opening a second app.
  - everything on the `master` realm, the failures too.
- **System failure:** a failure while signing in that is nobody's mistake:
  `LOGIN_ERROR`, `CODE_TO_TOKEN_ERROR`, `REGISTER_ERROR`,
  `RESET_PASSWORD_ERROR`, `SEND_*_ERROR` and `IDENTITY_PROVIDER*_ERROR` with an
  error that is not in the lists below, and email-code send failures that are
  5xx, a timeout, or a missing notifier. `cookie_not_found` counts here when the
  provider sent the person back with a `code` and a `state`: their sign-in is
  lost.
- **Config failure:** `invalid_redirect_uri` for a Dobber host, and
  `client_not_found` for a known Dobber client (`gp-web`, `dn-web`,
  `geek-web`, `ds-web`, `ds-internal`, `account`, `account-console`).
- **User failure:** wrong password, disabled or blocked accounts, wrong or
  expired email codes, broker `invalid_code`, email-code HTTP 400 (an address
  that cannot exist), and every other mistake in the `USER_ERRORS` of
  `DsServerErrorEvents`.
- **Noise:** a broker URL that was opened without a login session (no `code_id`
  on the event), any other `cookie_not_found`, a non-Dobber
  `invalid_redirect_uri` such as `golem.com`, unknown `client_not_found`,
  `invalid_request`, `expired_code`, `session_expired`, `already_logged_in`,
  `user_not_found` on reset, `LOGOUT_ERROR`, and errors that are not part of
  signing in, such as `UPDATE_PASSWORD_ERROR`.

Keycloak does not name the provider on the events of a broker callback. The
stats take it from the URL then.

Dobber hosts are `dobbersports.com`, `fantasyhockeygeek.com`,
`dobbernomics.com`, `goaliepost.com` and their subdomains, `works.xen.ds.*`,
and `localhost`.

```
fail_ratio = (system + config) / (success + system + config)
user_ratio = user / (success + user)
```

Hourly (`window=1h`), rolling 24h (`window=24h`), and daily 08:00
`Europe/Berlin` (`window=1d`) lines are written per scope (`all`, provider,
client).

Crawler hits on `/broker/<idp>/login` without cookies no longer write
`IdP sign-in failed` to `keycloak.errors.log`. A person whom the provider sent
back, and whose cookie is gone, still does. The friendly error page is
unchanged. Social buttons carry `rel="nofollow"`.

## Alerts

When `DS_LOGIN_ALERT_SLACK_WEBHOOK` is set, alerts go to Slack `#api-err`.
When it is blank, the process stays in stats-only mode: rollups are written
and Slack is skipped. Slack posts are asynchronous, time out after 5 seconds,
and swallow every error.

Each rule+scope has a 60 minute cooldown. After the condition stays clear for
30 minutes a recovery message is sent, also for a provider that nobody has used
since. The counters start empty, so after a start rule E waits 6 hours and rule
F waits 24 hours, which is the window each of them looks back on.

| Rule | Default |
| --- | --- |
| A. System failure burst | `>= 3` system failures in 60m, overall or per provider |
| B. Email-code sending broken | `>= 2` failed login-code sends in 30m, HTTP 400 not counted |
| C. 6h failure ratio | `>= 5` system+config failures in 6h and `fail_ratio >= 0.30` |
| D. User-failure spike | `>= 10` user failures in 6h, `user_ratio >= 0.60`, and `>= 3×` the 7-day same-6h average |
| E. Logins stopped | `0` successes in 6h, `>= 5` attempts, and 7-day same-6h baseline `>= 3` successes |
| F. Provider silent | `0` successes in 24h for a provider with `>= 3` in the same 24h baseline and `>= 2` failures/attempts |

The 7-day baseline is rebuilt from `keycloak.login-stats.log` on startup, and
each hourly line is added to it while Keycloak runs. Until that history exists,
rules D, E, and F stay quiet. An average is taken over the days that have
rollups. A day on which nobody used a provider counts as 0 for that provider.

## Environment variables

All of these are optional.

| Variable | Default | Meaning |
| --- | --- | --- |
| `DS_LOGIN_STATS_ENABLED` | `true` | Set `false` to turn tracking off |
| `DS_LOGIN_ALERT_SLACK_WEBHOOK` | empty | Slack incoming webhook. Empty means stats-only. Set the real value in Coolify, never in git |
| `DS_LOGIN_ALERT_COOLDOWN_MIN` | `60` | Minutes before the same rule+scope can fire again |
| `DS_LOGIN_ALERT_RECOVERY_MIN` | `30` | Minutes the condition must stay clear before recovery |
| `DS_LOGIN_ALERT_STARTUP_GRACE_HOURS` | `6` | Hours after startup before rules E and F can fire. A rule waits for its own window when that is longer |
| `DS_LOGIN_STATS_LOG` | `/var/log/ds-errors/keycloak.login-stats.log` | File used to rebuild the 7-day baseline |
| `DS_LOGIN_ALERT_A_SYSTEM_FAILS` | `3` | Rule A failure count |
| `DS_LOGIN_ALERT_A_WINDOW_MIN` | `60` | Rule A window in minutes |
| `DS_LOGIN_ALERT_B_SEND_FAILS` | `2` | Rule B failed login-code sends |
| `DS_LOGIN_ALERT_B_WINDOW_MIN` | `30` | Rule B window in minutes |
| `DS_LOGIN_ALERT_C_FAILS` | `5` | Rule C system+config failures |
| `DS_LOGIN_ALERT_C_RATIO` | `0.30` | Rule C `fail_ratio` |
| `DS_LOGIN_ALERT_C_WINDOW_HOURS` | `6` | Rule C window |
| `DS_LOGIN_ALERT_D_USER_FAILS` | `10` | Rule D user failures |
| `DS_LOGIN_ALERT_D_RATIO` | `0.60` | Rule D `user_ratio` |
| `DS_LOGIN_ALERT_D_BASELINE_MULT` | `3` | Rule D multiple of the 7-day same-6h average |
| `DS_LOGIN_ALERT_D_WINDOW_HOURS` | `6` | Rule D window |
| `DS_LOGIN_ALERT_E_ATTEMPTS` | `5` | Rule E minimum attempts |
| `DS_LOGIN_ALERT_E_BASELINE_SUCCESS` | `3` | Rule E minimum 7-day same-6h success average |
| `DS_LOGIN_ALERT_E_WINDOW_HOURS` | `6` | Rule E window |
| `DS_LOGIN_ALERT_F_BASELINE_SUCCESS` | `3` | Rule F minimum same-24h provider success average |
| `DS_LOGIN_ALERT_F_ATTEMPTS` | `2` | Rule F minimum failures or attempts |
| `DS_LOGIN_ALERT_F_WINDOW_HOURS` | `24` | Rule F window |

The image copies `conf/ds-error-log.properties` to
`/opt/keycloak/conf/quarkus.properties`. If a Coolify config mount replaces
that directory, keep the `ds-login-stats` handler and the
`com.mesutpiskin.keycloak.auth.email.ds.login` category with the existing
error-log keys. The same volume used for `keycloak.errors.log` holds this
file. See [error-log.md](error-log.md).
