# Data exchange audit: operational ingress and FHIR egress

Status as of OpenELIS `develop` at `fd0856f` (17 Dec 2026), with the Analyzer
Bridge submodule at 3.5.0 and the `dataexport` submodule at `bc1c0d4`. Every
claim below was read in source; nothing was exercised at runtime.

Numbers written "triage n" refer to the Claude Security export of 7 Oct 2026.
Numbers written `#n` are pull requests in this repository unless the line names
the Bridge.

## How findings are published

This repository is public. A finding that is fixed is described here in full,
with the pull request that fixed it. A finding that is open or partly open keeps
its identifier and one line naming its area; its detail is held privately until
it is fixed and is matched to this document by that identifier. Deployment
repositories were not rechecked from here, so nothing below describes how a
particular site is configured.

## Scope

**In: operational ingress.** Every path on which data enters OpenELIS while the
lab runs: analyzer results, orders, patients, referral results, EQA reports,
shipments, and the external FHIR doors (the facade and the co-resident store).
Setup imports done by an admin from a file are not operational and are listed
under "Out of scope".

**In: FHIR egress.** Every path on which OpenELIS data leaves as FHIR: the store
push, the subscriptions and data export to a consolidated server, FHIR Pipes,
referral Tasks, EQA submissions, and the read doors (the facade and the
order-entry form read).

**Out, by decision.** Catalog, locations, holidays, breakpoint and OCL imports
and the Generic Sample Order CSV import (setup or admin actions behind a session
and a role). Notifications (SMS, email, WhatsApp), the XML result exporter, the
malaria and aggregate indicator reporting, the data submitter, and the Odoo
invoice call. These are out of scope because they are not FHIR. Some of them
carry patient data out of the lab and need their own review; #5043 covers the
email sender's defaults and transport.

## The rules

1. Microbiology analyzer traffic is not separate from the main analyzer path.
2. No path lets an unstaged result into OpenELIS or into the co-resident FHIR
   store. A result from a machine, a partner lab or a FHIR client is staged, and
   a person accepts it before it is a clinical result.
3. One identity per service, no shared private keys; trust is an explicit pin of
   the peer's certificate (the Bridge pairing model). The co-resident store is
   the accepted exception ("should stay as-is").
4. Data leaves only through a named door: a known peer, OpenELIS's own identity
   on the link, status-marked resources, and a record of what was sent. The
   `/fhir/*` facade only reads.

The owner set rules 1 to 3 and the facade's read-only decision on 8 Oct 2026.
Rule 4's wording stands for now and goes to the team for review.

## What good looks like

- Instrument results pass a review step before release to the patient record
  (CLSI AUTO10-A, AUTO15). In OpenELIS that step is the Analyzer Results page
  (`analyzer_results`, then accept) and result validation.
- A FHIR server decides, per interaction, whether this client may create, update
  or delete this resource, including inside a transaction bundle, and
  authenticates clients by mutual TLS, keys or signed tokens (HL7 FHIR R4,
  Security). On HAPI that is an `AuthorizationInterceptor` with default deny.
- One machine, one identity, one door: a machine's credential reaches the one
  endpoint that stages its data and nothing else. The Bridge pairing model is
  this: the Bridge's own certificate, pinned by OpenELIS, is its identity.
- Outbound links carry one named identity per peer, over TLS, and leave an audit
  record (FHIR R4 `AuditEvent`; US Core requires audit of every transaction). A
  rest-hook Subscription endpoint is an outbound link.
- A health check probes the path deliveries take. A green probe on another path
  hides a dead delivery path (Bridge #44).

## Inventory A: operational ingress

| #   | Path                                                                                                        | Peer                                    | Identity                                                                                                                                                                                            | Writes                                                                                                                                                  | Staged or reviewed?                                                                   |
| --- | ----------------------------------------------------------------------------------------------------------- | --------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------- |
| A1  | `POST /analyzer/fhir`                                                                                       | Analyzer Bridge                         | The paired Bridge's certificate, on a security chain of its own (`BRIDGE_INGRESS_PATHS` in `SecurityConfig`). No user account and no password reaches it (#4657)                                    | Staged analyzer results and delivery receipts; control rows follow the QC path                                                                          | Patient rows staged                                                                   |
| A2  | `POST /rest/AnalyzerResults`                                                                                | Reviewer on the Analyzer Results page   | The analyzer import role or an administrator (`AnalyzerResultsController`)                                                                                                                          | Promotes staged rows to results; rows for microbiology tests transfer to their case in the same transaction (`MicroIncomingAnalyzerAdapter`, #4819)     | The accept step                                                                       |
| A3  | `/fhir/*` HAPI facade (`FhirRestfulServer`, nine providers)                                                 | External FHIR clients                   | An account holding a FHIR reader role, per resource type (#4893)                                                                                                                                    | Nothing. The providers carry read and search only; a create, update, patch, delete or transaction is refused for every account, administrators included | Not applicable                                                                        |
| A4  | A separate microbiology analyzer event path                                                                 | No caller outside the test suite        | Open, F5. Detail held privately                                                                                                                                                                     | Open, F5                                                                                                                                                | Open, F5                                                                              |
| A5  | Scheduled Task pull from each configured remote FHIR store                                                  | Partner OpenELIS or an EMR              | The named partner credential configured for that destination, or none; never the local store's login or the install's certificate (#5044). Nothing is pulled while external orders are switched off | Orders as electronic orders; patients; returned referral results, held for Accept                                                                       | Orders and results staged. One item on how imported resources are stored is open, F7  |
| A6  | Referral accept (`PUT /rest/reference-lab-results/referrals/{id}/accept`)                                   | Lab user                                | Results, Validation or Administrator role                                                                                                                                                           | Results; the analysis is finalized (`ReferenceLabResultsServiceImpl`)                                                                                   | Reception (OGC-803): a person accepts; the reference lab already validated            |
| A7  | EQA reports: participant reports polled from the local store, score reports from each configured remote one | Participating labs and the EQA provider | The local store's trust; the named partner credential for a remote store (#5044)                                                                                                                    | Scoring and score records, applied on arrival (`EQAFhirExchangeServiceImpl`, `EQAFhirExchangeScheduler`)                                                | Not clinical results; applied without a person                                        |
| A8  | Client registry search (`PatientSearchRestController`)                                                      | External client registry                | The registry's own configured account                                                                                                                                                               | Search results; the patient is created locally when the user picks the row                                                                              | A person picks the row                                                                |
| A9  | Shipment poll of SupplyDelivery from each configured remote store (`ShipmentFhirImportService`)             | Partner store                           | The named partner credential (#5044)                                                                                                                                                                | Shipping boxes                                                                                                                                          | Operational data, not results                                                         |
| A10 | The co-resident FHIR store, reached directly                                                                | OpenELIS itself; a consolidated puller  | The store's own transport trust, which is separate from the facade's permissions (`docs/fhir-access.md`, "Internal FHIR storage"). Each install has its own key (#4792)                             | Whatever its clients send                                                                                                                               | Accepted exception to rule 3, by decision. Open items under F2, held privately        |
| A11 | Administrator re-push of samples to the store (`POST /rest/fhir/replay`)                                    | Administrator                           | Administrator role (`FhirReplayRestController`)                                                                                                                                                     | A fresh push of OpenELIS's own data                                                                                                                     | Not applicable. The HL7 order servlets are removed (#4657). One dead path is open, F8 |

Network exposure. The shipped proxy forwards the API path to OpenELIS, so A1 and
A3 can be reached from outside the lab network: A1 only with the paired Bridge
certificate (#4657), A3 only for reads by an account that holds a reader role
(#4893). The database port is no longer published to the host (#3447). The
remaining exposure items are held privately under A10 and F5.

## Inventory B: FHIR egress

| #   | Path                                                                                                                                                                                                                              | Peer                                                                         | Identity                                                                                                                                                                                                                            | What leaves                                                                                                                                      |
| --- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ---------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------ |
| B1  | Store push: every persist builds a transaction bundle for the configured store (`FhirPersistanceServiceImpl`). The Observation status is `final` only when the analysis is Finalized (`ObservationTransformServiceImpl`)          | The co-resident store, or a shared store when a lab points the setting there | The install's certificate and the local store login for the co-resident store. Any other destination gets only the credential of the named partner configured for it, over HTTPS (`FhirClientFactory`, #5044)                       | Patient, ServiceRequest, Specimen, Observation, DiagnosticReport, Task, Practitioner, Organization, Encounter, Questionnaire; status-marked (F3) |
| B2  | Subscriptions and data export: at start `RegisterFhirHooksTask` registers one rest-hook Subscription per configured resource type on the store and an export task for the subscriber; the export runs on a schedule and on demand | The consolidated server                                                      | The named partner credential, over HTTPS. A subscriber address that is not HTTPS stops startup; `fhir.subscriber.allowHTTP` ships as `false` and its override is for isolated test environments (#5043, #5044). Open items under F9 | The configured resource types: the patient record                                                                                                |
| B3  | A consolidated server's pull from the co-resident store                                                                                                                                                                           | The consolidated server                                                      | Open, F2. Detail held privately                                                                                                                                                                                                     | Store contents                                                                                                                                   |
| B4  | Referral out: `FhirReferralServiceImpl` writes Task and ServiceRequest to the local store; completion, lost and rejected are Task updates; the partner's Task pull reads them                                                     | Partner OpenELIS                                                             | The store's trust on the way out; the named partner credential when OpenELIS writes back to a peer (#5044)                                                                                                                          | Task, ServiceRequest, Patient, Specimen                                                                                                          |
| B5  | EQA submissions: a transaction bundle to each configured remote store and the local one (`EQAFhirSubmissionServiceImpl`)                                                                                                          | The EQA provider's store                                                     | The named partner credential (#5044)                                                                                                                                                                                                | DiagnosticReport and Observations (EQA, not patient results)                                                                                     |
| B6  | `/fhir/*` facade reads and searches                                                                                                                                                                                               | Integrations with a reader account                                           | FHIR Results Reader, FHIR Patient Reader or FHIR Reference Reader, default deny (`FhirReadAuthorizationInterceptor`, #4893); a page holds at most 500 resources (#4980). One audit-trail item is open, F10                          | The resource types the account's reader roles name                                                                                               |
| B7  | `GET /rest/fhir/Questionnaire/{id}` (`FhirQueryRestController`)                                                                                                                                                                   | The Generic Sample Order screens                                             | A signed-in session. The identifier must be a UUID and the route serves form definitions only; the general store proxy is removed (#4893)                                                                                           | A form definition; no patient data                                                                                                               |
| B8  | UI providers reading the store directly (`PatientDashBoardProvider`, `LabOrderSearchProvider`)                                                                                                                                    | Internal                                                                     | The webapp's own client                                                                                                                                                                                                             | Reads only; noted for completeness                                                                                                               |

## Findings

Finding numbers are stable identifiers; the roadmap and the private list use the
same ones.

| Finding | Area                                              | Status       | Landed in                                |
| ------- | ------------------------------------------------- | ------------ | ---------------------------------------- |
| F1      | Writes through the FHIR facade                    | Fixed        | #4893                                    |
| F2      | Trust around the co-resident store and the Bridge | Partly fixed | #4657, #4792, #4851                      |
| F3      | Validation state in the store                     | No finding   |                                          |
| F4      | The Bridge's credential and the reviewer role     | Fixed        | #4657                                    |
| F5      | A separate microbiology analyzer path             | Open         | Accept-step transfer in #4819            |
| F6      | Bridge delivery address and health                | Fixed        | Bridge #81 (3.3.1), #4657, #4663         |
| F7      | How imported partner resources are stored         | Open         | Credential handling on the pull in #5044 |
| F8      | Dead and stale surface                            | Partly fixed | #4657                                    |
| F9      | The link to a consolidated server                 | Partly fixed | #5043, #5044                             |
| F10     | Reads of the store's data                         | Partly fixed | #4893, #4980                             |

### F1. The FHIR facade does not write (fixed, #4893)

A3. The nine facade providers carry `@Read` and `@Search` methods only. A
create, update, patch, delete or transaction bundle is refused for every
account, administrators included, so no result, order, specimen, patient or
analyzer row can be written or cancelled through `/fhir/*`. The server registers
`FhirReadAuthorizationInterceptor`, a HAPI `AuthorizationInterceptor` with
default deny, before the search-parameter check. The inbound Observation
transform and its numeric-value check left with the write path, so no code
builds a result from an incoming Observation. `FhirBoundaryTest` holds the
boundary: no provider exposes a write, even to an administrator. Merged 6 Nov
2026; rule 2 holds on this path. Triage 19, 69, 102.

### F2. The co-resident store's trust, and the Bridge's distance from it (partly fixed)

A10, B3. Landed:

- Every install generates its own TLS key at first start
  (`scripts/certs/ensure-install-keys.sh`); no key is shared between installs
  (#4792, merged 25 Oct 2026).
- The Bridge has its own identity. The shipped analyzer overlay runs it on the
  production profile with no user name, no password and no insecure-TLS switch
  (#4657, merged 12 Oct 2026), and the Bridge generates and keeps its own key
  pair, which OpenELIS pins at pairing.
- The install's private stores are readable by the Tomcat services' group only,
  the Bridge runs as a different user, and the overlay mounts the stores volume
  read-only (#4851, merged 6 Nov 2026).

Open: items on the store's trust model and on how the stack's services share key
material remain. Their detail is held privately under F2 until they are fixed.
The store's shared trust with OpenELIS is the accepted exception to rule 3 by
decision.

### F3. The store holds every result with its validation state (no finding)

B1. The pushed Observation's status is `final` only when the analysis is
Finalized and `preliminary` otherwise, and a DiagnosticReport is written only
when Finalized. That is the owner's intended model ("the fhir store should hold
the observation but have different states based on if it's validated or not").
Nothing to change; consumers filter on status.

### F4. The Bridge cannot accept the rows it stages (fixed, #4657)

A1, A2. `/analyzer/fhir` sits on a security chain of its own that admits one
role, held only by a request carrying the paired Bridge's certificate
(`AnalyzerBridgeCertificateFilter`, `AnalyzerBridgeAuthenticationToken`). The
chain is stateless and takes no password, so no user account reaches the
endpoint, and the Bridge's identity holds no user role, so it cannot accept,
retry or dismiss what it staged. Accepting stays with the human reviewer role.
Merged 12 Oct 2026; rule 2 holds. The reviewer role keeps its name for now; its
display name and documentation are roadmap step S3.

### F5. Microbiology has its own analyzer path (open)

A4. A path for microbiology analyzer data exists beside the main analyzer path,
against rule 1. Its detail is held privately under F5 until it is removed
(roadmap step S2). Landed toward the target: when a reviewer accepts staged rows
for microbiology tests on the Analyzer Results page, they transfer into the
microbiology case workflow in the same transaction (#4819, merged 4 Nov 2026).

### F6. Bridge delivery and health share one address (fixed)

The Bridge takes one OpenELIS base URL; results go to `{uri}/analyzer/fhir` and
the forwarding health check reads `{uri}/health`, so the two cannot point at
different places, and the health detail names the URL it probed (Bridge #81,
released in Bridge 3.3.1 on 10 Oct 2026; closes Bridge #44). The shipped overlay
sets that one address and gives the Bridge the stack's trust store, with no
insecure-TLS switch (#4657 and #4663, merged 12 Oct 2026). Once paired, the
Bridge delivers and probes with a client that accepts only the OpenELIS
certificate pinned at pairing, and OpenELIS accepts only the Bridge certificate
it pinned. Results OpenELIS has not accepted stay in the Bridge's outbox and are
retried. Triage 1.

### F7. Secondary inbound paths (open in one part)

A5, A6. Referral Accept finalizing the analysis is the OGC-803 reception model
("the reference lab already validated; no local revalidation step"): a person
accepts, rule 2 holds, not a finding. The facade's DiagnosticReport delete went
with F1 (#4893). On the Task pull, the local store's login is no longer sent to
a partner (#5044). Open: one item on how imported partner resources are stored.
Its detail is held privately under F7 until it is fixed (roadmap step S9).

### F8. Dead and stale surface (partly fixed)

The HL7 order servlets are deleted and the security configuration no longer
names Bridge endpoints that do not exist (#4657, merged 12 Oct 2026). Open: two
dead-surface cleanup items remain. Their detail is held privately under F8
(roadmap step S3).

### F9. The link to a consolidated server (partly fixed)

B1, B2, B4, A5. Landed:

- A remote FHIR destination never receives the local store's login or the
  install's client certificate. Each destination is a named partner with its own
  Basic or Bearer credential, matched on its base URL; a destination with no
  partner entry gets an anonymous request. Requests stay inside the configured
  base URL and do not follow redirects (`FhirClientFactory`,
  `docs/upgrades/outbound-delivery.md`; #5044, merged 15 Nov 2026).
- External FHIR endpoints require HTTPS. The shipped
  `volume/properties/common.properties` sets
  `org.openelisglobal.fhir.subscriber.allowHTTP=false`, the code default is the
  same, and a subscriber address that is not HTTPS stops startup. The override
  admits only the configured subscriber, anonymously, for isolated testing
  (#5043, merged 15 Nov 2026).
- The manual export triggers answer to administrators only.

Open: items on per-link identity and on the record of what was sent remain.
Their detail is held privately under F9 (roadmap steps S8 and S11). How deployed
sites have configured this link is not checkable from this repository.

### F10. Reads of the store's data (partly fixed)

B6, B7. Landed:

- Signing in does not grant FHIR reads. Each read needs a permission for its
  resource type, held through one of three roles: FHIR Results Reader
  (Observation, DiagnosticReport, Specimen, ServiceRequest), FHIR Patient Reader
  (Patient) and FHIR Reference Reader (Practitioner, Organization, Location,
  Device). The interceptor denies by default and included resources need their
  own grant (`FhirReadAuthorizationInterceptor`, `docs/fhir-access.md`; #4893,
  merged 6 Nov 2026).
- The general `/rest/fhir/{resourceType}` proxy to the store is removed. The one
  route left serves an order-entry form definition by UUID to a signed-in user
  and cannot return patient data (`FhirQueryRestController`,
  `FhirQuestionnaireBoundaryTest`; #4893).
- A search page holds at most 500 resources (`BaseFhirBundleProvider`; #4980,
  merged 25 Nov 2026). Triage 19, 64, 84.

Open: one audit-trail item remains. Its detail is held privately under F10
(roadmap step S4).

### Noted, no finding

- EQA reports (A7) are applied without a person. They are quality-assurance
  data, not patient results, so rule 2 does not apply; how a report is
  authorised is the EQA epic's to decide.
- The client registry search (A8) can fill in a missing identifier for a
  registry patient. A person still picks the row. That is a data-integrity
  question for the identity work, not this plan.

## Target: named doors in, named doors out

```
IN                                                           OUT
instrument ─ASTM/HL7/FILE─▶ Bridge ─cert─▶ /analyzer/fhir ─▶ analyzer_results (staged)
                                                             │ reviewer accepts (human role)
partner store ─Task pull, OE's own identity─▶ orders and     │
                                   referral results (staged) │
                                                             ▼
                                        Result ─▶ validation ─▶ store (status-marked)
                                                                   │
                 consolidated server ◀─ export over TLS, one identity per link ─┤
                 FHIR Pipes          ◀─ mTLS, its own certificate ──────────────┤
                 integrations        ◀─ /fhir/* reads, role + scope, audited ───┘
```

- Machines reach `/analyzer/fhir` and nothing else, authenticated by the paired
  certificate. Microbiology instruments are Bridge profiles like any other;
  their results stage in `analyzer_results`.
- The facade does not write. Its reads sit behind a role and resource-type
  scopes and leave an audit record per call; `/rest/fhir` keeps the one read the
  UI needs and nothing else.
- The co-resident store is reached only by the services meant to use it, each
  with its own certificate.
- Every outbound link to a consolidated server or partner carries OpenELIS's own
  identity, pinned by the peer, over TLS; plain `http://` is refused.
- The Bridge takes one OpenELIS base URL and verifies that it is OpenELIS.

## Decisions and plan

Decisions and the ordered remediation live in the
[data exchange roadmap](../../specs/roadmaps/data-exchange-roadmap.md); this
audit is its evidence. The roadmap's "What the investigations found" holds the
research behind the decisions.

## Out of scope

Named above under Scope, with reasons. Also: XSS findings and the
client-registry identity question.
