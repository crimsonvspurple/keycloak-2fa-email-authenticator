# Reviewer error log

Keycloak writes a JSON error log for a daily review. The console log is unchanged.

The file is:

`/var/log/ds-errors/keycloak.errors.log`

Rotation is by size: 10MB, then five backups (`keycloak.errors.log.1` through `keycloak.errors.log.5`). The file is not rotated just because the container started.

## What is in the file

Two categories are attached to this file and nowhere else is:

- `com.mesutpiskin.keycloak.auth.email.ds.idp` at WARN and above. One line per social sign-in failure (profile fetch, token exchange, or anything else on the broker callback). The line has the provider alias, realm, client id, stage, upstream HTTP status, and a short snippet. The client is taken from the event, the login session, the broker `client_id` or `client_data`, or the redirect host (`gp-web`, `geek-web`, `dn-web`, `ds-web`). When none of those is present the line says `client_id=none`, which is the usual crawler case. Access tokens, refresh tokens, authorization codes, secrets, cookies, and email addresses are removed. A broker URL that is opened without a login session, as crawlers do, is counted as noise and is not written here. A callback with a `code` and a `state` but without the cookie is written: that is a person whose sign-in was lost. The same WARN is also written from the `ds-server-errors` listener when the broker response hook has not already written it, so a failed callback still records stage and upstream status.
- `com.mesutpiskin.keycloak.auth.email.ds.errors` at ERROR. Keycloak `*_ERROR` events that are server problems, such as `IDENTITY_PROVIDER_LOGIN_ERROR` or a failed email send. The listener fills `client_id` the same way as the IdP line, including `client_id=none` when the request has no client. It also fills `provider` from the broker URL when Keycloak left `identity_provider` off the event. Wrong passwords, expired or invalid codes, cancelled logins, and similar user mistakes are not written here.

Keycloak's own broker logger can still print an upstream body on stdout. That line is not copied into this file.

A social failure looks like this (the timestamp and host come from Quarkus JSON logging):

```json
{"timestamp":"2026-11-22T01:49:12.123+01:00","level":"WARN","loggerName":"com.mesutpiskin.keycloak.auth.email.ds.idp","message":"IdP sign-in failed provider=x realm=ds client_id=gp-web stage=profile fetch upstream_status=403 snippet=\"title=Forbidden type=about:blank status=403 detail=User has been suspended\""}
```

A server event looks like this:

```json
{"timestamp":"2026-11-22T01:49:12.180+01:00","level":"ERROR","loggerName":"com.mesutpiskin.keycloak.auth.email.ds.errors","message":"Keycloak server error type=IDENTITY_PROVIDER_LOGIN_ERROR realm=ds client_id=gp-web error=identity_provider_login_failure provider=x user_id=8d0c1a2e-4b6f-4c8a-9d1e-2f3a4b5c6d7e"}
```

A broker callback that Keycloak records without a client looks like this:

```json
{"timestamp":"2026-12-30T00:15:00.000+01:00","level":"ERROR","loggerName":"com.mesutpiskin.keycloak.auth.email.ds.errors","message":"Keycloak server error type=IDENTITY_PROVIDER_LOGIN_ERROR realm=ds client_id=none error=identity_provider_login_failure provider=google user_id=-"}
```

## Coolify volume

Mount a persistent volume so the file survives a redeploy:

| Setting | Value |
| --- | --- |
| Destination path | `/var/log/ds-errors` |
| Source | a Coolify volume, for example `ds-keycloak-errors` |

The process runs as uid `1000`. The mount has to be writable by that user:

```bash
sudo chown 1000:0 /path/on/the-host/ds-keycloak-errors
sudo chmod 775 /path/on/the-host/ds-keycloak-errors
```

The image copies `conf/ds-error-log.properties` to `/opt/keycloak/conf/quarkus.properties`, gives that file to uid `1000`, and creates `/var/log/ds-errors` (uid `1000`, mode `775`). `kc.sh build` opens the log files as root, so the image gives those files to uid `1000` after the build. A fresh `ds-keycloak-errors` volume copies that ownership. Keycloak reads raw Quarkus properties from `quarkus.properties`. The same keys in `keycloak.conf` are ignored, so the file was never created when they were appended there. `kc.sh build` persists `quarkus.properties`. No extra environment variable is required. If a Coolify config mount replaces `/opt/keycloak/conf`, keep `quarkus.properties` with the `quarkus.log.handler.file."ds-errors"` handler, the two error `quarkus.log.category` blocks, and the `ds-login-stats` handler from that properties file. Login rollups are described in [login-stats.md](login-stats.md).

Do not set `KC_LOG=console,file` for this. That turns on Keycloak's root file handler and would mix ordinary errors, including unsanitized upstream bodies, into a log file. Stdout stays on the console handler.
