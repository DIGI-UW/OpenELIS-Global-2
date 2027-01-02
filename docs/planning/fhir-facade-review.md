# The native FHIR facade: a read-only, scoped endpoint over OpenELIS data

Companion to [data-exchange-audit.md](data-exchange-audit.md) (audit rows A3, B6
and B7; findings F1 and F10). Status as of OpenELIS `develop` at `fd0856f` (17
Dec 2026). Every claim was read in source; nothing was exercised at runtime. The
operator's guide to the same endpoint is
[docs/fhir-access.md](../fhir-access.md).

## Purpose, as set

The owner, 8 Oct 2026: the facade exists "to provide a FHIR endpoint for
OpenELIS data for various general integrations...but it needs to be secure and
scoped", and "should not allow external writes for now". Data comes into
OpenELIS on one path per kind of data; the facade is where data goes out.

## What it is

`FhirRestfulServer` (HAPI `RestfulServer`) is registered at `/fhir/*` beside,
not inside, the Spring MVC dispatcher (`AnnotationWebAppInitializer`). It
registers every `IResourceProvider` bean and two interceptors:
`FhirReadAuthorizationInterceptor`, which decides who may read what, and
`StrictSearchParameterInterceptor`, which rejects unknown search parameters.

Nine providers serve Patient, Practitioner, Organization, Location,
ServiceRequest, Specimen, Observation, DiagnosticReport and Device. Each carries
a read and a search and nothing else. No create, update, patch, delete,
transaction, batch or `$operation` is registered (#4893, merged 6 Nov 2026).

### Who may call it

- Spring Security requires an authenticated request, by session or by Basic over
  TLS. Authentication alone grants nothing.
- `FhirReadAuthorizationInterceptor` is a HAPI `AuthorizationInterceptor` with
  default deny. It builds its rules per request from the caller's permissions
  and allows a read or search only for the resource types those permissions
  name:

  | Role                  | Permission            | Resource types                                          |
  | --------------------- | --------------------- | ------------------------------------------------------- |
  | FHIR Results Reader   | `fhir.read.results`   | Observation, DiagnosticReport, Specimen, ServiceRequest |
  | FHIR Patient Reader   | `fhir.read.patients`  | Patient                                                 |
  | FHIR Reference Reader | `fhir.read.reference` | Practitioner, Organization, Location, Device            |

  A resource pulled in with `_include` or `_revinclude` needs its own grant. An
  account with at least one grant can read `/metadata`.

- The roles come from a Liquibase migration (`027-fhir-read-permissions.xml`)
  and are granted on the Add/Modify User screen. The migration gives the
  permissions to Global Administrator and leaves the three reader roles
  unassigned, so an integration account reads nothing until an administrator
  grants it a role.
- A grant covers every record of its resource types in the installation. It does
  not narrow by patient or lab unit.
- A search page holds at most 500 resources (`BaseFhirBundleProvider`; #4980,
  merged 25 Nov 2026).
- The module interceptor is an MVC interceptor and the facade is a separate
  servlet, so no module or lab-unit rule applies to it. The authorization
  interceptor is the facade's own gate.

### Who uses it

No caller in this repository: not the frontend, not the Bridge, not the mock,
not the harness, not a spec. Partners and a consolidated server read the
co-resident store, not the facade. One external integration is known to read
order and reference resources through it; its account needs the matching reader
roles after an upgrade that includes #4893
([docs/upgrades/fhir-read-access.md](../upgrades/fhir-read-access.md)). No write
through the facade was evidenced anywhere before the write paths were removed.

The facade's history, from GitHub: #2723 (19 Feb 2026) registered the servlet;
#2922 (26 Feb) added the Observation provider for "real-time interoperability
with systems like OpenMRS"; #3555 (7 Sep) added the DiagnosticReport provider
"enabling OpenELIS to process and persist incoming FHIR lab results". It was
built as a two-way door. #4893 made it one-way, as the owner decided.

## What good looks like

- A FHIR server authenticates every client and decides, per interaction, whether
  this client may read, search, create, update or delete this resource (HL7 FHIR
  R4 Security). On HAPI that is `AuthorizationInterceptor` with a default of
  deny, rules built per request from the caller's identity.
- Scope, not just role: SMART's `patient/*.read` and `user/*.read` model says a
  client's reach is a set of resource types and compartments, named at
  registration. For a lab the natural scopes are resource type (results, orders,
  patients, reference data) and lab unit.
- Every access is audited: FHIR's `AuditEvent`, or at least a log line with
  client, resource, interaction and outcome (FHIR R4 Security; US Core requires
  audit logs of all transactions).
- Data in and data out are different doors. Instrument results enter through
  `/analyzer/fhir` and are staged; orders and referral results enter through the
  Task pull and are staged; nothing enters through the facade.

## The boundary

| Direction                    | Path                                      | Identity                                           | Lands as                                                      |
| ---------------------------- | ----------------------------------------- | -------------------------------------------------- | ------------------------------------------------------------- |
| In: instrument results       | `POST /analyzer/fhir`                     | the paired Bridge's certificate (#4657)            | staged `analyzer_results`, accepted by a reviewer             |
| In: orders, referral results | scheduled Task pull from the remote store | the named partner credential for that peer (#5044) | `ElectronicOrder`; referral results wait for Accept (OGC-803) |
| In: operator-entered data    | the UI's REST controllers                 | user session, module interceptor                   | ordinary entry and validation                                 |
| Out: anything                | `/fhir/*` facade, read and search only    | an integration account with a reader role (#4893)  | nothing                                                       |
| Out, internal                | the co-resident store                     | the install's own certificate                      | OpenELIS's own mirror, status-marked                          |

The facade is the only "out" door a third party gets, so its reach is what the
lab decides to publish, and its clients are known by name.

## Design, and what has landed

1. **No writes.** Landed in #4893. The nine providers keep `@Read` and `@Search`
   only. Observation, DiagnosticReport, ServiceRequest, Specimen and Device
   writes have no external path; Patient, Practitioner, Organization and
   Location are written through the UI.
2. **A named read scope.** Landed in #4893 as three reader roles, one per group
   of resource types, held by integration accounts. The rule lives in the
   facade's own interceptor because the facade sits outside the MVC interceptor.
3. **Authorization in the server.** Landed in #4893.
   `FhirReadAuthorizationInterceptor.buildRuleList` allows read and search for
   the resource types the caller's permissions name and denies everything else
   by default. Scoping by lab unit follows once a client needs it.
4. **Audit trail.** One item is open. It is the remaining part of finding F10;
   its detail is held privately until it is fixed.
5. **Bounds.** Landed in #4980. A page holds at most 500 resources and
   `StrictSearchParameterInterceptor` stays.
6. **Identity.** Integration accounts authenticate with Basic over TLS. The role
   and interceptor do not change when the credential does.
7. **Narrow `/rest/fhir`.** Landed in #4893. The general proxy to the
   co-resident store is removed. `FhirQueryRestController` serves one read,
   `/rest/fhir/Questionnaire/{id}`, to a signed-in user for the Generic Sample
   Order screens. The identifier must be a UUID, the definition comes from the
   questionnaire storage service, and the route cannot name another resource
   type or return patient responses. Triage 64.

## Tests that hold it

- `FhirBoundaryTest`: no provider exposes a write, even to an administrator;
  ordinary and anonymous users cannot read clinical resources; each grant admits
  only its resource types; an include cannot return a resource outside the
  reader's grant.
- `FhirReadPermissionTest`: the migration's grants, and a login's permissions
  hold only explicit grants.
- `FhirQuestionnaireBoundaryTest`: an anonymous caller cannot read a form
  definition; order entry reads its definition without a clinical read
  permission; a malformed identifier never reaches storage; the general store
  and patient responses have no route, even for an administrator.

## Plan

Step S4 of the
[data exchange roadmap](../../specs/roadmaps/data-exchange-roadmap.md). Design
items 1, 2, 3, 5 and 7 are on develop. Item 4 has one open part. Scope by lab
unit and a Questionnaire provider on the facade wait until a client asks for
them.
