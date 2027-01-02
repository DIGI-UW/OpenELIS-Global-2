# Data exchange roadmap

Named doors in, named doors out. Data enters OpenELIS on one path per kind
of data and every result is staged before a person accepts it; data leaves
as FHIR only through a door with a known peer, OpenELIS's own identity on the
link, and a record of what was sent.

Evidence: [data-exchange-audit.md](../../docs/planning/data-exchange-audit.md)
(inventories A and B, findings F1 to F10) and
[fhir-facade-review.md](../../docs/planning/fhir-facade-review.md). The
analyzer baseline roadmap's Rules and Repo working agreements apply here too
([analyzer-baseline-roadmap.md](analyzer-baseline-roadmap.md)).

Status as of OpenELIS `develop` at `fd0856f` (17 Dec 2026), with the Analyzer
Bridge at 3.5.0. This repository is public: a step whose finding is fixed
names the pull request that landed it; a step whose finding is open or partly
open names its area only, and the detail is held privately under the
finding's identifier (audit, "How findings are published").

Scope, set 8 Oct 2026: "operational ingress, and FHIR-based outgress for
now", without the Generic Sample Order CSV import. Setup imports and the
non-FHIR senders are named out of scope in the audit, with the reason.

Each step is a PR against `develop`. A step that has landed names its pull
request under Steps.

## Rules

1. Microbiology analyzer traffic is not separate from the main analyzer path.
2. No path lets an unstaged result into OpenELIS or into the co-resident
   FHIR store. A result from a machine, a partner lab or a FHIR client is
   staged, and a person accepts it before it is a clinical result.
3. One identity per service, no shared private keys; trust is an explicit pin
   of the peer's certificate (the Bridge pairing model). The co-resident
   store is the accepted exception (decision 8 Oct 2026).
4. Data leaves only through a named door: a known peer, OpenELIS's own
   identity on the link, status-marked resources, and a record of what was
   sent. The `/fhir/*` facade only reads.

Standards these rules answer to: CLSI AUTO10-A and AUTO15 (instrument
results are reviewed before release); HL7 FHIR R4 Security (authenticate
clients, decide each create, update and delete per interaction, audit); HAPI
`AuthorizationInterceptor` with default deny.

## Decisions (the owner's words)

8 Oct 2026:

- Scope: "we are not auditing just results ingress, but FHIR-based and/or
  data coming in to OE2 any way, and also outgress too"; then "I would rather
  focus on operational ingress, and FHIR-based outgress for now", and "drop
  the CSV order import".
- Co-resident store: "should stay as-is: it's role is basically a synced
  internal fhir representation, even if the boundary is a bit fuzzy today".
  The store holds every Observation "but have different states based on if
  it's validated or not"; it does (`ObservationTransformServiceImpl`).
- Remote peers: own identity "is the right one", but "I don't want more
  friction/blocking for dev-based setup, so it should be clear how to get
  things set up for dev vs. prod", and "hesitant about retiring the certgen
  service without some really good thought/planning".
- Facade: "should not allow external writes for now"; its goal "is to provide
  a FHIR endpoint for OpenELIS data for various general integrations...but
  it needs to be secure and scoped".
- Microbiology: no separate pathway ("ridiculous"); "once they're verified,
  they should go into the microbio workflows"; micro V2 is "a great place for
  it"; on the separate event endpoint: "Delete the endpoint now".
- Security branch #4657: "i want the 4657 to land on top of the stack". It
  merged on 12 Oct 2026.
- The small SecurityConfig and overlay items: "I do them after #4657 merges".
- F1, the facade's writes: "this touches on our messy approach to fhir right
  now. We should have one translation interface that goes OE2 datamodel <>
  FHIR, and this should be used universally, but external
  creates/updates/writes etc. should be gated and for now likely removed
  except when going through the proper entrypoints". So: every facade write
  goes (#4893); one translation layer, used by the facade's reads, the store
  push, the Task pull and `/analyzer/fhir` alike (S10).
- F2, the Bridge's trust: decided. The decision's wording is kept with the
  private detail for F2.
- F4, the reviewer role: "Keep the role, fix the name and docs".
- F6, the Bridge's target: "idk why it's specific to one legacy line - the
  bridge should check it targeting the right endpoint, and start but show
  'Down' otherwise". So: no check for a legacy string; the Bridge probes
  `{uri}/health`, starts either way, and reports forwarding health DOWN
  naming the probed URL until the probe answers.
- S10, the translators: "I want an audit, along with when and why they were
  implemented. this duplication is a big issues. GSoC this summer was working
  on the fhir facade, so i want an updated view of what's up".
- Facade scope: "Role plus resource-type scopes".
- Facade audit trail: decided. The decision's wording is kept with the
  private detail for F10.
- F7, the secondary paths: "i need reasons for why it's designed this way
  today (from docs, commit history or w/e) and some research on what the
  right appraoch most likely is" before deciding. After S9a: "Keep
  reception". Referral Accept stays the OGC-803 reception model and is not a
  finding; the facade's DiagnosticReport delete left with S4; the remaining
  import item goes with the data exchange hardening (S9).
- S8 sources: "Distro repositories" and "Slack". The facade review's
  questions for the distros: "i want you to do a non-interactive
  investigation"; answered from the distro repositories and Slack, not by
  asking the team.
- S8, the remote-peer pattern, after the inventory: "OpenELIS's own identity,
  pinned by the peer". Each link carries one identity of its own. Dev:
  nothing changes. Prod: one documented step per peer link. Basic remains the
  bootstrap for a peer that cannot pin.
- S10, after S10a: "Gate the entry points, reuse the translators". The
  orchestrator keeps event sequencing and persistence; the facade's HTTP
  writes go (S4); the FHIR-to-OpenELIS translation stays in the per-resource
  services and the proper inbound doors use it.
- Rule 4, the egress rule: "keep for now will review with team".
- Sequencing: "pause until review with team".

## Open decisions

- Rule 4's wording: the owner keeps it for now and the team reviews it.

## Steps

Status: `[ ]` open, `[~]` in progress or partly landed, `[x]` done.

```
- [x] S1 Pairing and the Bridge's own door [#4657, merged 12 Oct 2026]: /analyzer/fhir sits on its own chain for the paired certificate only; the Bridge has no user account (F4 fixed); the overlay carries no password, no insecure TLS switch and no dev profile; the HL7 order servlets are removed; analyzer setup belongs to Global Admin; decimals in bundles and calculations are bounded
- [ ] S2 The separate microbiology analyzer path goes [after S1]: open (F5); detail held privately
- [~] S3 Dead and stale surface, and the reviewer role's name: the stale Bridge-endpoints comment and the HL7 order servlets are gone (#4657); the reviewer role's display name and its documentation as a human role no machine holds are still to do (F4); two dead-surface cleanup items are open (F8), detail held privately
- [x] S4a The facade's callers, from the distro repositories and Slack [research; see "What the investigations found"]
- [~] S4 The facade and the store's read doors: every create, update and delete on all nine providers is removed, and three reader roles (results, patients, reference) become allow rules in an AuthorizationInterceptor with default deny (#4893, merged 6 Nov 2026); the general /rest/fhir proxy is removed and the Questionnaire read the Generic Sample Order screens need stays open to a session user (#4893); a search page holds at most 500 resources (#4980, merged 25 Nov 2026) (F1 fixed); one audit-trail item is open (F10), detail held privately
- [~] S5 No shared key in the Bridge: the Bridge generates and keeps its own identity and the shipped overlay runs it without the dev profile (#4657); every install has its own TLS key (#4792, merged 25 Oct 2026); the install's private stores are readable by the Tomcat services' group only and the Bridge mounts the stores volume read-only (#4851, merged 6 Nov 2026); remaining items are open (F2), detail held privately
- [x] S6 One base URL in the Bridge [Bridge #81 in Bridge 3.3.1, merged 10 Oct 2026; overlay in #4657 and #4663, merged 12 Oct 2026]: forward-http-server.uri is the OpenELIS base, /analyzer/fhir and /health derive from it and health-uri is no longer read; forwarding health reports DOWN naming the probed URL until {uri}/health answers; once paired the Bridge accepts only the OpenELIS certificate it pinned; undelivered results stay in the outbox and retry; closes Bridge #44 (F6 fixed)
- [x] S10a The translators, audited [see "What the investigations found"]
- [ ] S10 One translation each way [one resource per PR with a round-trip test]: the per-resource services under fhir/service are the layer for both directions; the orchestrator keeps event sequencing and persistence; referral Accept and the Task pull map FHIR to OpenELIS through those services instead of their own code; EQA's exchange code follows when its epic allows; the Bridge bundle parser stays as the ingress validator; writes happen only behind gated entry points. The facade's inbound Observation transform left with #4893, so the inbound direction starts from the Task pull and referral code
- [~] S7 Micro V2 landing [micro V2, OGC-1383]: rows a reviewer accepts on the Analyzer Results page for microbiology tests transfer into the microbiology case workflow in the same transaction (#4819, merged 4 Nov 2026); the rest waits for S2 (F5)
- [~] S8 Remote peers [pattern decided: OpenELIS's own identity, pinned by the peer]: a remote FHIR destination gets only the credential of the named partner configured for it, never the local store's login or the install's certificate, over HTTPS (#5044, merged 15 Nov 2026; docs/upgrades/outbound-delivery.md); the decided per-link identity is open (F2, F9), detail held privately
- [x] S9a Why the secondary paths are built as they are [see "What the investigations found"]
- [ ] S9 Secondary [after S9a]: one item on the Task import is open (F7); detail held privately
- [~] S11 The export door: the subscriber endpoint is HTTPS only, fhir.subscriber.allowHTTP ships as false and a non-HTTPS subscriber stops startup (#5043, merged 15 Nov 2026); the export authenticates as the named partner (#5044); the manual triggers answer to administrators; remaining items are open (F9), detail held privately
```

Not changed, by decision: the co-resident store's trust; the status-marked
push of Observations at result entry; referral Accept as the reception step.

## What the investigations found

S4a and S8, 8 Oct 2026, from the DIGI-UW deployment repositories and Slack.
Deployment configuration cannot be rechecked from this repository, so only
the conclusions that shaped the steps are kept here; the site-level detail is
held privately.

- **Facade callers.** No deployment configures a facade client. One external
  integration reads order and reference resources through the facade with an
  account of its own; no write through the facade was evidenced anywhere.
  After #4893 that account needs the matching reader roles
  (docs/upgrades/fhir-read-access.md).
- **Remote peers.** A "consolidated server" is a separate FHIR store fed one
  of two ways, per `DIGI-UW/openelis-consolidated-server`: labs point their
  store setting at the shared store and push, or FHIR Pipes pulls from each
  lab's co-resident store. So the remote-peer decision (S8) is about two
  links: a lab pushing to a shared store, and a consolidated server pulling
  from a lab's store. The subscription and data export path (audit B2) is a
  third link to the same server. After #5044 a lab that pushes to a shared
  store configures a named partner for it
  (docs/upgrades/outbound-delivery.md).

S10a, the translators, from GitHub's history:

- **One layer already, not two.** #3595 (8 Sep 2026) split the 2,000-line
  `FhirTransformServiceImpl` into an orchestrator that delegates to
  per-resource services under `fhir/service` (Patient, Observation,
  ServiceRequest, Specimen, DiagnosticReport, Practitioner, Organization,
  Task, Common). The store push and the facade's providers use the same
  services. What sits outside the layer is the transform methods still local
  to the orchestrator, the EQA exchange code (#4140, Sep 2026) and the
  referral FHIR code (2021 onward). The Bridge bundle parser
  (`AnalyzerNormalizedResultContract`, Sep 2026) validates a contract; it is
  not a model translator.
- **The facade's history and intent.** #2723 (19 Feb 2026, "Internal Fhir
  implementation") registered the HAPI servlet. #2922 (26 Feb 2026) added the
  Observation provider "enabling real-time interoperability with systems like
  OpenMRS without external sync scripts". #3595 (Sep) was "a prerequisite for
  implementing a FHIR facade search"; a follow-up (8 Sep) made every search
  answer from the database. #3555 (7 Sep) added the DiagnosticReport provider
  "enabling OpenELIS to process and persist incoming FHIR lab results using
  the existing result workflow": the facade was built as a two-way door,
  results in as well as out. #4893 (6 Nov 2026) made it read-only, as the
  owner decided.

S9a, why the secondary paths are built as they are:

- **Referral Accept finalizes directly.** Came to develop in the
  demo-silnas sync (#3946, 21 Aug 2026). The reason is recorded in OGC-803:
  "Reception (NOT revalidation) … Set Analysis status to validated
  (released) … The reference lab already validated; no local revalidation
  step." The result is staged until a person accepts it (rule 2 holds); the
  skipped step is deliberate. Decision: keep it, named as the reception
  model in the audit, not a finding.
- **DiagnosticReport delete through the facade.** From #3555 (7 Sep 2026),
  part of the facade's two-way design. Removed with the facade's other writes
  (#4893).
- **The Task import.** Its design dates from the 2021 lab-to-lab referral
  work. One item on it is open (F7); the research and the decided fix are
  held privately with that finding and wait for the data exchange hardening
  (S9).

## Done when

1. Every machine result reaches OpenELIS through `/analyzer/fhir` and is
   staged; no other analyzer path exists and the facade does not write.
2. The Bridge holds no OpenELIS private key; its only credential is its own
   certificate, pinned at pairing.
3. The facade is read-only, scoped by role, audited per call, and
   documented as the one "out" door for integrations; `/rest/fhir` serves the
   UI's Questionnaire read and nothing else.
4. One OpenELIS base URL configures Bridge delivery and health, and the
   Bridge delivers only to the OpenELIS it has verified.
5. Every link to a consolidated server or partner (push, pull, subscription,
   export) carries OpenELIS's own identity over TLS, and the pattern is
   written down for dev and prod.
