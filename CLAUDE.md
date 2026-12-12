# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Purpose

Demo landscape showing different kinds of user and client authentication with Keycloak (realm `bookshop`) across distributed web apps and services. It is a demo, not production code: TLS trust-all, self-signed `localhost` certs and a committed private key for the `shop` client JWT are intentional.

## Build & Run

The project targets Java 25 (`java.version` in the root and cart poms, the Docker image's JDK, CI). Building with an older JDK fails.

There are no tests in this repository.

```bash
mvn clean install                 # builds all four modules (CI runs `mvn -B clean install`)
mvn -pl shop quarkus:dev          # run a single Quarkus module in dev mode (also: pim)
mvn -pl cart spring-boot:run      # run the Spring Boot cart service
cd checkout && yarn install && yarn start   # Vite dev server on https://localhost:3000
./deploy.sh                       # mvn clean package + local Docker image build
docker compose up                 # Keycloak (imports bookshop-realm.json) + all-in-one bookshop image
```

- Keycloak for local runs: `http://localhost:8080`, admin/admin (via docker-compose). The realm export contains no human users, so create one in the admin console.
- The `shop` client has no secret. It authenticates with `private_key_jwt`, see Architecture.
- IntelliJ run configs for all four apps are in `.run/`.

## Architecture

Four modules, all served over HTTPS with the self-signed certs in each module's `certs/` or `.tls/` folder:

| Module | Port | Tech | Keycloak role |
|---|---|---|---|
| `shop` | 8081 | Quarkus, Qute templates | Confidential client `shop`: Authorization Code Flow + PKCE, server-side code-to-token exchange, `private_key_jwt` client auth, back-channel logout at `/backchannel-logout` |
| `pim` | 8082 | Quarkus | Bearer-only resource server, requires audience `pim` |
| `cart` | 8083 | **Spring Boot** | OAuth2 resource server, requires audience `cart`; cart is keyed by the JWT `sub` |
| `checkout` | 3000 | React + Vite, `keycloak-js` | Public client `checkout` (`public/keycloak.json`), `login-required` |

Token flows. This is the main thing the demo shows, and it spans several files:
- **shop → pim**: `PimClient` uses `@OidcClientFilter`, so it calls pim with a **service-account token** (client credentials of `shop` via `quarkus.oidc-client.*`), not the user's token.
- **shop → cart**: `CartClient` uses `@AccessToken`, so it **propagates the user's access token** as a plain Bearer token.
- **checkout → cart** uses **DPoP** (RFC 9449). The realm client `checkout` requires DPoP-bound tokens (`dpop.bound.access.tokens`), and keycloak-js inits with `dpopConfig: { mode: 'strict' }`. `cartFetch()` in `checkout/src/index.jsx` refreshes the token (`updateToken(5)`) and calls `kc.fetch()` with `Authorization: Bearer <token>`; kc.fetch swaps that for `DPoP <token>` plus a proof. Plain `fetch` with the Bearer header would not work, the token is bound to the browser's key. axios was removed for this. The browser helpers `window.setAcrValues()` and `window.setScope()` store ACR or scope in sessionStorage for step-up auth demos. Since keycloak-js 26, `init()` ignores `acrValues` (25 still read it), so checkout inits without `onLoad: 'login-required'` and calls `login({ acrValues })` itself; `onAuthLogout` triggers that login again, as `login-required` did via `clearToken()`. keycloak-js now has its own version line (26.2.x, independent of the Keycloak server) and warns (`KC-DEP-003`) about unbound method calls such as `.catch(kc.login)`. `kc.logout()` awaits a DPoP key-store flush before it reads `location.href` as `post_logout_redirect_uri`, so the Logout link (`href="#"`) must call `preventDefault()`: otherwise the URI becomes `.../#`, which doesn't match the client's exact redirect URI, and Keycloak shows "Invalid redirect uri".

Shop client authentication: both `quarkus.oidc` (code-to-token exchange) and `quarkus.oidc-client` (client credentials) sign a `private_key_jwt` assertion with `shop/src/main/resources/certs/client-jwt.key` and `kid` from `token-key-id`; that is plain Quarkus config. Quarkus has no plain JWKS endpoint (it only publishes the public key in a Client ID Metadata Document, which needs an HTTPS URL as client id), so `JwksResource` serves `/.well-known/jwks.json` and derives the public key from the same private key and `kid`. In the realm, the `shop` client uses `client-jwt` with `jwks.url` `https://bookshop:8081/.well-known/jwks.json`; Keycloak must trust the shop's TLS cert for that. `docker-compose.yml` mounts the cert as `KC_TRUSTSTORE_PATHS` and sets `KC_TLS_HOSTNAME_VERIFIER=ANY`, as the cert only covers `localhost` and `host.docker.internal`. The assertion's `aud` is set to the public issuer (`AUTH_SERVER_PUBLIC_URL`, fallback `auth-server-url`) for `quarkus.oidc` and `quarkus.oidc-client`: by default Quarkus uses the token endpoint URL it calls, and Keycloak rejects the internal `http://keycloak:8080/...` with "Invalid token audience". So compose must set `AUTH_SERVER_PUBLIC_URL` too. Quarkus 4 validates the HTTP `Host` header (`quarkus.http.host-validation.*`, not in the 4.0 migration guide): when `quarkus.http.host` is a localhost name, as in dev mode, any other host gets an empty 400. So a Keycloak in Docker can't fetch the JWKS from shop in dev mode via `bookshop` or `host.docker.internal` unless that check is relaxed, hence `%dev.quarkus.http.host-validation.allowed-hosts` in shop. Prod (`quarkus.http.host=0.0.0.0`) is not affected. Keycloak's CIMD support (experimental, `--features=cimd`) was rejected: it targets clients that aren't registered in advance, but `shop` needs a service account, audience mappers and back-channel logout.

Cart DPoP (Spring Security 7.1+, `SecurityConfig`): `.dPoP(...)` must be enabled explicitly. Its filter handles only the `DPoP` scheme and checks the proof (`htm`, `htu`, `iat`, `jti` replay, `ath`, `cnf.jkt`); Bearer requests keep the `jwt()` path, so shop needs no DPoP. `BearerTokenAuthenticationFilter` itself rejects DPoP-bound tokens (`cnf.jkt`) sent as Bearer, so no own guard is needed (one was written and removed as dead code). Spring exempts only Bearer requests from CSRF, not DPoP requests, so `SecurityConfig` adds a CSRF exemption for the `DPoP` scheme; without it, POST/DELETE with DPoP fail with 401 (verified 2026-12-12; Spring Security 7.2 still exempts only Bearer). The proof's `htu` is compared with `request.getRequestURL()`, hence `server.request.header.forwarded.strategy=framework` in `application-http.properties` (Spring Boot 4.2 name, replaces `server.forward-headers-strategy`) for the Codespaces proxy (untested in Codespaces).

Cart security details (`cart/.../SecurityConfig.java`): a custom `NimbusJwtDecoder` loads the JWKS from `AUTH_SERVER_URL` (internal URL) with a trust-all HTTP client, but validates the issuer against `AUTH_SERVER_PUBLIC_URL`. That split matters when Keycloak is reachable under different internal and public hostnames, as in Docker. `AudienceValidator` enforces the `aud` claim. The JWKS `RestTemplate` triggers a deprecation warning (deprecated for removal in Spring Framework 7.1), but `NimbusJwtDecoder.withJwkSetUri(...).restOperations(...)` only takes `RestOperations` in Spring Security 7.2, so it stays for now. cart sets `java.version` itself (Spring Boot parent default: 17). `SecurityConfigAlternative` is an inactive variant (its annotations are commented out) that authorizes by the realm role `service-role`.

Key env vars: `AUTH_SERVER_URL`, `AUTH_SERVER_PUBLIC_URL` (also used by shop for the account-console link), `SHOP_CLIENT_ID`, `SHOP_CLIENT_JWT_KEY_FILE`, `SHOP_CLIENT_JWT_KEY_ID`, `PIM_AUDIENCE`, `CART_AUDIENCE`.

## HTTP-only mode (GitHub Codespaces)

HTTPS is the default. Setting `HTTP_ONLY=true` in the container makes `docker/entrypoint.sh` switch every app to plain HTTP: it activates the Quarkus profile `http` and the Spring profile `http`, unsets the TLS env vars from the Dockerfile, removes `ssl` from the nginx listener, and writes `config.js` and `keycloak.json` for checkout from `*_PUBLIC_URL`.
- In Quarkus, the HTTPS settings are prefixed with `%dev,prod.`, so they stay off in the `http` profile. Don't move them back to unprefixed keys: the HTTPS listener would then also start in HTTP mode and clash on the ports. The cert paths are `%dev.` only (`src/main/resources/certs/...`, relative to the module dir that dev mode runs in): Quarkus 4 reads `quarkus.http.ssl.certificate.files` from the filesystem only, not the classpath. In prod they come from `QUARKUS_HTTP_SSL_CERTIFICATE_FILES` / `_KEY_FILES` (set in `docker/Dockerfile`), so a local `java -jar` needs these env vars.
- In the `http` profile, shop builds its OIDC `redirect_uri` from `X-Forwarded-Host` or `Host` and forces the `https` scheme.
- `CHECKOUT_CHECK_LOGIN_IFRAME` (default `true`, any mode) sets keycloak-js `checkLoginIframe` via `config.js`. With `false`, keycloak-js also skips its 3rd-party cookie check iframe (keycloak-js 26.2, `#check3pCookiesSupported`). In Codespaces, that iframe gets GitHub's "Codespaces Access Port" warning page (public port) or the GitHub login (private port), so checkout hangs until the Keycloak URL was opened once directly.
- Browser-facing URLs are configurable instead of host:port: `bookshop.checkout-url` (shop → checkout link), and `window.BOOKSHOP_CONFIG` in `checkout/public/config.js` (`cartUrl`, `shopUrl`). Unset values fall back to the local HTTPS defaults.
- The devcontainer image is pinned to `base:ubuntu-24.04`. Plain `base:ubuntu` resolves to 26.04, where docker-in-docker can't install Docker.
- `.devcontainer/start.sh` runs `docker-compose.codespaces.yml`. It then sets `rootUrl` of the `shop` and `checkout` clients and shop's back-channel logout URL to the Codespaces URLs via `kcadm`, as well as shop's `jwks.url` (`http://bookshop:8081/...`), leaving `bookshop-realm.json` untouched. In Codespaces, ports 8080 and 8083 must be public, because the browser calls them cross-origin.
- Codespaces proxy headers, measured with a header-echo server on 2026-11-27: `Host` is rewritten to `localhost:<port>`, but `X-Forwarded-Host` (public host), `X-Forwarded-Proto: https` and `X-Forwarded-Port: 443` are set. That is why shop's forwarded-host setting works. A same-origin `Origin` is rewritten to `http://localhost:<port>`; a foreign `Origin` (e.g. from the checkout port) is passed unchanged.

## Build / packaging layout

- The root `pom.xml` is the parent of `shop`, `pim` and `checkout` and imports the Quarkus platform BOM `io.quarkus.platform:quarkus-bom` (`quarkus.version`, 4.x; Jackson 3, Vert.x 5). Uber-jar packaging is `quarkus.package.jar.type` (`quarkus.package.type` is gone in 4.0). `cart` is listed as a module but uses `spring-boot-starter-parent` as its parent, so Quarkus and root-pom settings do not apply to it.
- `checkout` is built through Maven with `exec-maven-plugin`: `yarn install` at compile and `yarn build` at package, which writes to `checkout/dist`. Building it needs `yarn` on the PATH.
- checkout uses React 19 and Vite 8 (`@vitejs/plugin-react` 6), which need Node `^20.19 || >=22.12`. The Vite config is `vite.config.mjs`: Vite 8 warns about ESM syntax in a `.js` config without `"type": "module"`.
- Quarkus modules package as uber-jars (`*-runner.jar`). `docker/Dockerfile` copies them, the cart jar and `checkout/dist` (served by nginx using `checkout/deployment/nginx.conf`) into a single UBI image. `docker/entrypoint.sh` starts all four processes.
- **Version bumps** touch several files: all `pom.xml` files, `docker/Dockerfile` (`ARG VERSION`), `deploy.sh` (`TAG`), `docker-compose.yml` and `README.adoc`. The Dockerfile's `COPY` paths include the version.
- CI (`.github/workflows/build-and-deploy.yml`) builds on every push. On `main` it also pushes a multi-arch image to `ghcr.io/<repo>:<project.version>`.

## Formatting

`.editorconfig`: tabs (size 2), LF, max line length 140. Some files (e.g. `pim/pom.xml`, parts of `ShopResource.java`) still use spaces; follow the surrounding style when you make small edits.
