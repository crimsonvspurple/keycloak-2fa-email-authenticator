# Stage 1: Build the provider
FROM maven:3.9-eclipse-temurin-21 AS builder

WORKDIR /app
COPY pom.xml .
COPY src ./src

# Build the project. Retry a transient Maven Central miss; the image build
# has no local repository cache.
RUN set -eu; \
    for attempt in 1 2 3; do \
      if mvn -B -ntp clean package -DskipTests; then \
        exit 0; \
      fi; \
      echo "Maven build failed (attempt ${attempt})"; \
      sleep $((attempt * 10)); \
    done; \
    exit 1

# Stage 2: Create the Keycloak image.
# The provider pom compiles against this same Keycloak version.
# 26.8.4 fixes 18 security issues, including CVE-2026-118425 (redirect URI
# domain allowlist bypass), CVE-2026-125652 (client-level mandatory PKCE not
# applied to authorization codes from login-actions), CVE-2026-133221 (pending
# required actions bypassed through login-actions/consent), CVE-2026-135768
# (policy-selected OTP flow accepts password-only SSO), and CVE-2026-133536
# (disabled client post-logout redirect URIs still respected).
# The digest is the multi-arch index.
FROM quay.io/keycloak/keycloak:26.8.4@sha256:d6fa62cdbf02f731d58ecc23d26dc90d3696a7bd839d6452189ad19b454bb165

# Refuse an older base image. 21.0.13.0 still has the HotSpot Base64 intrinsic bug.
RUN ver="$(java -XshowSettings:properties -version 2>&1 | sed -n 's/.*java\.runtime\.version *= *//p' | sed 's/[[:space:]]//g')" \
    && [ -n "$ver" ] \
    && echo "java.runtime.version=${ver}" \
    && base="${ver%%+*}" \
    && base="${base%%-*}" \
    && IFS=. \
    && set -- $base \
    && maj="${1:-0}" min="${2:-0}" sec="${3:-0}" patch="${4:-0}" \
    && case "${maj}${min}${sec}${patch}" in *[!0-9]*) echo "Unparseable Java version ${ver}" >&2; exit 1 ;; esac \
    && ok=0 \
    && if [ "$maj" -gt 21 ] \
        || { [ "$maj" -eq 21 ] && [ "$min" -gt 0 ]; } \
        || { [ "$maj" -eq 21 ] && [ "$min" -eq 0 ] && [ "$sec" -gt 13 ]; } \
        || { [ "$maj" -eq 21 ] && [ "$min" -eq 0 ] && [ "$sec" -eq 13 ] && [ "$patch" -ge 1 ]; }; then \
         ok=1; \
       fi \
    && if [ "$ok" -ne 1 ]; then echo "Java ${ver} is older than 21.0.13.1" >&2; exit 1; fi \
    && echo "Java ${ver} meets the 21.0.13.1 minimum"

# Copy the provider JAR from the builder stage
COPY --from=builder /app/target/keycloak-2fa-email-authenticator-*.jar /opt/keycloak/providers/
# Sign in with Apple. Keycloak 26.8.4 has no built-in Apple broker.
# klausbetz/apple-identity-provider-keycloak 1.18.0, provider id apple.
# sha256 f9ebd7f211dbadf6816b3291aced0f5e9cee2fd136145ce052c57ca84696380c
COPY providers/apple-identity-provider-1.18.0.jar /opt/keycloak/providers/apple-identity-provider-1.18.0.jar

# DobberSports login theme. kc.sh build only sees themes that are already in the image.
COPY themes/ds /opt/keycloak/themes/ds
# Raw Quarkus log keys. keycloak.conf only accepts Keycloak options, so this
# file is conf/quarkus.properties. kc.sh build persists it.
COPY conf/ds-error-log.properties /opt/keycloak/conf/quarkus.properties
# Git sha, so a theme deploy changes the CSS URL. Cloudflare otherwise tells
# browsers to keep /resources/<keycloak-version>/.../ds.css for four hours.
# The base image drops to uid 1000, which cannot rewrite the copied theme.
USER root
ARG DS_THEME_REV=dev
RUN sed -i "s|__DS_THEME_REV__|${DS_THEME_REV}|g" /opt/keycloak/themes/ds/login/theme.properties \
    && grep -q "dsVersion=${DS_THEME_REV}" /opt/keycloak/themes/ds/login/theme.properties \
    && chown -R 1000:0 /opt/keycloak/themes/ds \
    && chown 1000:0 /opt/keycloak/conf/quarkus.properties \
    && mkdir -p /var/log/ds-errors \
    && /opt/keycloak/bin/kc.sh build \
    && chown -R 1000:0 /var/log/ds-errors \
    && chmod 775 /var/log/ds-errors \
    && find /var/log/ds-errors -type f -exec chmod 664 {} +
USER 1000

# Expose the port
EXPOSE 8080

# Entrypoint is inherited from the base image
