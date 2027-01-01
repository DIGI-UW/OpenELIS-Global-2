# Security Architecture

Status: draft.

## Scope

This document describes how OpenELIS Global 2 decides who may use it and what
they may do. It was written from the source code at commit `2f567d32b1`; the
behaviour was not tested on a running installation.

Where a reason for a design choice is recorded in a code comment or commit
message, it is given as "Why". Where it is our reading of the code, it is marked
"inferred".

Encryption, the audit trail and analyzer and FHIR ingestion are not covered yet.

## System boundaries and data flows

The default `docker-compose.yml` runs these parts on one private network.

```text
Outside the Docker host          Inside the Docker host

Browser ----------- HTTPS -----> proxy (nginx) ---> frontend
                                   |
                                   | /api/
                                   v
Analyzer Bridge --- TLS -------> OpenELIS web application ---> PostgreSQL
                                   |                              ^
                                   v                              |
                                 FHIR server ---------------------+

Identity provider <--- SAML or OAuth 2 (optional) --> browser and application
```

| Crossing                         | Who is on the other side | How it is identified       |
| -------------------------------- | ------------------------ | -------------------------- |
| Browser to proxy                 | A laboratory user        | Login, then session cookie |
| Analyzer Bridge to application   | The paired bridge        | Client certificate         |
| Application to identity provider | A SAML or OAuth 2 server | Configured keys or secret  |
| Scripts and integrations         | A service account        | HTTP Basic                 |

The compose file also publishes the web application (8080, 8443) and the FHIR
server (8081, 8444) on the host, so these can be reached without going through
the proxy. It does not publish the database port.

## Authentication

### Filter chains

Filter chains are defined in `SecurityConfig.java`. Spring Security hands each
request to one chain only: the first one, in `@Order` order, that matches it.

Apart from the two analyzer chains, the chains decide only whether a caller must
be signed in. Role checks happen afterwards (see Authorization).

Why several chains: callers prove who they are in different ways, and each way
needs its own session, CSRF and filter settings (inferred).

| Order | Chain           | Matches                       | Access                     | Session        | CSRF protection             |
| ----- | --------------- | ----------------------------- | -------------------------- | -------------- | --------------------------- |
| 0     | Analyzer bridge | `/analyzer/fhir`              | Role `ANALYZER_BRIDGE`     | None           | Off                         |
| 1     | Analyzer events | Two analyzer event paths      | Role `ANALYSER_IMPORT`     | None           | Off                         |
| 2     | HTTP Basic      | `Authorization: Basic` header | Signed in                  | If required    | Off                         |
| 3     | Open pages      | A fixed path list             | Anyone                     | Spring default | Off                         |
| 4     | SAML            | SAML requests                 | Signed in                  | Spring default | On, except single logout    |
| 5     | OAuth 2         | OAuth requests                | Signed in                  | Spring default | On                          |
| Last  | Form login      | Every other request           | Signed in, with exceptions | Server session | On, except `/ValidateLogin` |

#### Order 0: analyzer bridge

- **Matches:** `/analyzer/fhir`.
- **Identity:** the TLS client certificate of the paired Analyzer Bridge,
  checked by `AnalyzerBridgeCertificateFilter`.
- **Enabled:** always.
- **Why:** OpenELIS and the bridge each hold a self-signed certificate and trust
  the other's SHA-256 fingerprint, so no certificate authority is needed and
  host names do not matter. Tomcat accepts any client certificate in the
  handshake, so the filter decides whether it is the bridge.

#### Order 1: analyzer events

- **Matches:** `/rest/analyzer/events/ast` and `/rest/analyzer/events/culture`.
- **Identity:** username and password (HTTP Basic).
- **Enabled:** always.
- **Why no `SecurityFilter`:** this chain carries raw instrument messages.
- **Why stateless without CSRF protection (inferred):** the callers are machines
  that send credentials with every request, not browsers holding a session
  cookie.

#### Order 2: HTTP Basic

- **Matches:** any request whose `Authorization` header starts with `Basic`
  (`BasicAuthRequestedMatcher`), unless an earlier chain matched.
- **Identity:** username and password. `BasicAuthFilter` also stores the user's
  data in the session.
- **Enabled:** unless `org.itech.login.basic` is set to something other than
  `true`.
- **Why CSRF protection is off:** the code comment says it is not needed for
  HTTP Basic.
- **Why a session may be created (inferred):** `BasicAuthFilter` keeps the
  user's data there for later checks.

#### Order 3: open pages

- **Matches:** `/pluginServlet/**`, `/ChangePasswordLogin`,
  `/UpdateLoginChangePassword`, `/health/**`,
  `/rest/open-configuration-properties`, `/docs/UserManual`,
  `/rest/site-branding/**` and `/rest/supportedlocales/active`.
- **Identity:** none required.
- **Enabled:** always.
- **Why (inferred):** these pages are needed before sign-in, such as changing an
  expired password, health checks and login page branding. The code comment
  turns CSRF protection off because there is no session to protect.

#### Order 4: SAML

- **Matches:** requests whose `Authorization` header starts with `SAML`, that
  have `useSAML=true`, or whose path contains `saml2` (`SamlRequestedMatcher`).
- **Identity:** a SAML assertion from the identity provider. Its `Role`
  attribute is turned into OpenELIS authorities.
- **Enabled:** only when `org.itech.login.saml=true`.
- **Why CSRF protection skips single logout (inferred):** the logout message
  comes from the identity provider, which cannot send an OpenELIS CSRF token.

#### Order 5: OAuth 2

- **Matches:** requests with a `Bearer` `Authorization` header, with
  `useOAUTH=true`, or whose path contains `oauth` (`OAuthRequestedMatcher`).
- **Identity:** configured for browser login through the identity provider;
  sign-in was not verified. The chain configures no validation of `Bearer`
  tokens.
- **Enabled:** only when `org.itech.login.oauth=true`.
- **Why a separate chain (inferred):** single sign-on is optional, so it is only
  registered when an installation turns it on.

#### Last: form login

- **Matches:** everything not matched above.
- **Identity:** `loginName` and `password` posted to `/ValidateLogin`, then a
  session cookie.
- **Open without signing in:** `/LoginPage`, `/ValidateLogin`, `/session`,
  static resource folders, and internal forward, include and error dispatches.
- **Session handling:** the session ID is migrated at login, and an invalid
  session is sent to `/LoginPage`.
- **Enabled:** unless `org.itech.login.form` is set to something other than
  `true`.
- **Why the session ID is migrated (inferred):** this prevents session fixation,
  where an attacker plants a session ID before the user signs in.
- **Why `/ValidateLogin` skips CSRF protection (inferred):** the user has no
  authenticated session to abuse at that point.

### Open endpoints

These can be reached without signing in:

- The open pages of chain 3.
- `/LoginPage`, `/ValidateLogin` and `/session`.
- Static resources: `/css/**`, `/scripts/**`, `/images/**`, `/favicon/**`,
  `/jsp/**`, `/select2/**`, `/documentation/**` and
  `/fontawesome-free-5.13.1-web/**`.

### Custom filters

| Filter                            | Where it runs                  | What it does                                                                                    |
| --------------------------------- | ------------------------------ | ----------------------------------------------------------------------------------------------- |
| `ForwardedRequestFilter`          | Before all security chains     | Restores the scheme, host and port the browser used, from headers sent by a proxy               |
| `AnalyzerBridgeCertificateFilter` | Chain 0                        | Authenticates the request if its client certificate is the paired bridge's                      |
| `BasicAuthFilter`                 | Chain 2                        | Checks HTTP Basic credentials, then stores the user's data and permitted pages for later checks |
| `SecurityFilter`                  | All chains except 0 and 1      | Refuses script-bearing markup with a 400, and oversized bodies with a 413                       |
| `AjaxFilter`                      | `/ajaxQueryXML` (in `web.xml`) | Makes the current request available to code outside controllers. It performs no security check  |

- **`ForwardedRequestFilter`** reads forwarded headers only from loopback or
  private network addresses, where a proxy normally sits. The client address is
  never replaced, because audit records rely on it.
- **`SecurityFilter`** runs after authorization, so only permitted requests are
  read. It refuses a value rather than rewriting it, and laboratory notation
  such as `<5` or `>1:64` is allowed. It limits non-multipart bodies to 50 MB,
  or 1 MB without sign-in, and uploaded files to 1 MB without sign-in. Signed-in
  uploads are limited by the dispatcher servlet to 10 MB per file and 20 MB per
  request.

The chains other than 0 and 1 also add Spring's `CharacterEncodingFilter` and
`MultipartFilter`, so that the CSRF token can be read from multipart forms
(inferred).

### Authentication providers

| Method            | Used by           | Provider                          |
| ----------------- | ----------------- | --------------------------------- |
| Username/password | Chains 1, 2, last | `DaoAuthenticationProvider`       |
| SAML              | Chain 4           | `OpenSaml4AuthenticationProvider` |
| OAuth 2           | Chain 5           | Spring Security's OAuth 2 login   |
| Certificate       | Chain 0           | `AnalyzerBridgeCertificateFilter` |

**Username and password.** `CustomUserDetailsService` loads the user. Passwords
are compared using BCrypt, which is deliberately slow to make guessing costly.
Disabled accounts, locked accounts and expired passwords are refused.

**SAML.** The identity provider says who signed in, not who may use the
laboratory, so the OpenELIS account must already exist. Set
`org.itech.login.sso.provisionUnknownUsers=true` to create accounts at sign-in.
Inactive, disabled and locked accounts are refused either way.

**OAuth 2.** This chain uses the same success handler as form login and
configures no mapping of external roles. Sign-in was not verified.

**Session lifetime.** Form login uses the user's configured timeout, or 20
minutes. SAML sessions use 20 minutes. The session cookie is `HttpOnly` and
`Secure`.

### Logout

- **Form login:** `/Logout` invalidates the session and returns to `/LoginPage`.
- **SAML:** `/Logout?useSAML=true` also uses SAML single logout, through
  `/logout/saml2/slo`.
- **OAuth 2:** the chain sets a logout handler for the identity provider; logout
  was not verified.

## Authorization

Two checks follow authentication, in this order.

### 1. Module check (by URL)

`ModuleAuthenticationInterceptor` runs before the controller. Roles are linked
to modules (`system_role_module`), and modules to URLs (`system_module_url`).

- A user marked as administrator passes.
- Otherwise one of the user's permitted modules must match the URL.
- A URL under `/rest`, `/api`, `/Provider`, `/dbImage` or `/logging` with no
  module entry is allowed for any signed-in user. Such controllers depend on the
  second check. See the
  [fail-closed rollout plan](module-auth-interceptor-fail-closed-rollout.md).
- A refusal returns 401 to API callers and redirects browsers to `/Home`.

It does not run for open, login and resource pages, the analyzer bridge, module
frontend assets, or `/Home`, `/Dashboard`, `/Logout`, `/MasterListsPage` and
`/analyzer/runAction/**`.

### 2. Method check (by role)

Method security is enabled, and controllers declare roles with `@PreAuthorize`.
A refusal from this check is a 403.

Why two checks: module links can be changed per installation in the database,
while annotations fix a minimum rule in the code (inferred).

### Where roles come from

- `system_role` and `system_user_role` hold roles and their assignment to users.
- A user marked as administrator also gets the Global Administrator role.
- Role names become authorities, so "Results" is `ROLE_RESULTS`. Global
  Administrator also gets `ROLE_ADMIN`.
- Permissions linked to a role become authorities of their own, used by
  `hasAuthority` checks.
- Roles can also be granted per lab unit, and services filter results by those
  grants (`UserServiceImpl`).

**SAML roles.** Only values of the `Role` attribute starting with `oeg-` are
used. `oeg-Results-AllLabUnits` gives `ROLE_RESULTS`; the lab unit part is kept
in the original value.

### Roles by endpoint group

These are examples from class-level `@PreAuthorize` annotations, not a full
list. A method or a sub-path may set a different rule. `ADMIN` means Global
Administrator.

| Allowed roles                   | Areas                         | Examples                                                                   |
| ------------------------------- | ----------------------------- | -------------------------------------------------------------------------- |
| `ADMIN`                         | Configuration                 | `/rest/configuration`, `/rest/localizations`, `/rest/lab-units-management` |
| `GLOBAL_ADMIN`                  | Analyzer setup                | `/rest/analyzer-types`, `/rest/analyzer/bridge-pairing`                    |
| `RECEPTION`, `ADMIN`            | Order entry                   | `/rest/order`, `/rest/sample-type-requests`                                |
| `RESULTS`, `ADMIN`              | Inventory, vector work        | `/rest/inventory/items`, `/rest/vector/identification`                     |
| `RECEPTION`, `RESULTS`, `ADMIN` | Samples and storage           | `/rest/sample`, `/rest/storage`                                            |
| `REPORTS`, `ADMIN`              | Reports                       | `/rest/reports`, `/rest/reportQueue`                                       |
| `ANALYSER_IMPORT`, `ADMIN`      | Analyzer results and delivery | `/rest/analyzer/results`, `/rest/analyzer/deliveries`                      |
| Any signed-in user              | Shared lookups                | `/rest/text-macros`, `/rest/clinical-findings`                             |

Some paths under these areas differ:

- `/rest/reports/tat` also allows `RESULTS`.
- `/rest/reports/amendment` and `/rest/reports/rejection` use QA permissions.
- Order attachments under `/rest/order` also allow `RESULTS` and `VALIDATION`.
