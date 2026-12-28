# Internal API documentation (OpenAPI / Swagger)

Developer documentation for existing REST endpoints (#2458). Dev/test only.
Documentation only: no controller, API, authentication or authorization
behaviour changes.

## Enable

Set this in the `common.properties` the webapp reads, then restart the webapp:

    org.openelisglobal.apidocs.enabled=true

- Dev stack (`scripts/dev-stack up`): the webapp reads
  `projects/analyzer-harness/volume/properties/common.properties`, not
  `volume/properties/common.properties`. The harness copy is made once and is
  git-ignored. After editing it, restart the webapp container:
  `docker restart <COMPOSE_PROJECT_NAME>-oe.openelis.org-1` (the project name is
  printed by `scripts/dev-stack env`).
- Other deployments: the file mounted at `/run/secrets/common.properties`.

Never enable it in production.

## Open (log in as an admin first)

With the dev stack, use the URL printed by `scripts/dev-stack url`:

- Swagger UI: `<url>/api/OpenELIS-Global/swagger-ui/index.html`
- Spec (JSON): `<url>/api/OpenELIS-Global/v3/api-docs/provider`

## Access

- Off by default; nothing loads when the property is missing or `false`, and
  both URLs return 404.
- Requires login. Logged-out requests go to the login page.
- Only admins are allowed. Others are redirected to `/Home?access=denied`.

## Scope

Proof of concept: one module, Provider. The `provider` group, and the ungrouped
`/v3/api-docs`, document every controller in
`org.openelisglobal.provider.controller.rest`: 11 endpoints.

| Controller                         | Endpoints                                                                                                                                                      |
| ---------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `ProviderRestController`           | `GET /rest/Provider/raw/{id}`, `GET /rest/Provider/Person/{id}`, `POST /rest/Provider/FhirUuid`, `GET /rest/provider/search`                                   |
| `ProviderMenuRestController`       | `GET /rest/ProviderMenu`, `GET /rest/SearchProviderMenu`, `POST /rest/DeleteProvider`                                                                          |
| `ProviderTitleAdminRestController` | `GET /rest/admin/provider-titles`, `POST /rest/admin/provider-titles`, `PUT /rest/admin/provider-titles/{id}`, `PATCH /rest/admin/provider-titles/{id}/active` |

## "Try it out"

- `GET` endpoints work from Swagger UI and return real data.
- `POST`, `PUT` and `PATCH` return `403 CSRF token missing or invalid`. Spring
  Security requires the `X-CSRF-Token` header, which the React app sends and
  Swagger UI does not. This keeps Swagger UI read-only.
- These calls change data when sent with a valid token (for example from the app
  or with curl): `POST /rest/DeleteProvider`, `POST /rest/Provider/FhirUuid`
  (inserts or updates a provider and its person), and the provider-title `POST`,
  `PUT` and `PATCH`. Use them only on dev data.

## Adding another module

In `OpenApiDocsConfig`:

1. In `ProviderGroupConfig`, add a bean that returns
   `moduleGroup("<group>", "<module REST controller package>")`. It sets the
   group's package and a method filter for it. The filter is needed: springdoc
   ignores a group's own `packagesToScan` while the global list below is set, so
   without it every group would show every module.
2. Add the same package to the list in `springDocPackagesToScanLimiter`. This
   list limits the ungrouped `/v3/api-docs`.
3. Extend `OpenApiDocsConfigTest` with the module's expected paths, and check
   that each group still lists only its own module.
