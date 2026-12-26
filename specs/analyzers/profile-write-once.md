# Profiles say each thing once

Status: decided 17 December 2026; not started in code. Bridge first, then the
mock server, then OpenELIS. Item 11 of [the analyzer roadmap](roadmap.md).

## Why

The two largest profiles the Bridge ships are large by accident.
`cepheid-genexpert-astm` is 43,060 bytes; 60% of it is coded answers and
translations, and 82% of those are the same blocks repeated on each test and
part. `mindray-bc5380` is 21,855 bytes; 47% of it is one vendor citation
written on each of its 42 tests. Every profile and template also writes out
connection fields that are the same everywhere, and fields that nothing reads.
Measured on Bridge `develop` `8f7ac81`.

## Decisions (17 December 2026, the user's words)

- Declaring each answer once: "uhh how do we not do this???"
- Translations: "this should only be if we need it. not in scope for the work,
  if anything we would have indonesian trainlations". The shipped GeneXpert
  profile keeps its translations, written once: "Keep them".
- Removing the fields nothing reads: "Include it".
- The tests that read the profile files directly: "Record it", meaning they
  learn the new forms and gain guards against checking nothing. No
  written-out copies of the profiles are kept for them.

## What a profile file may state once

A file may use three forms. Each is optional, and a file that uses none is
read exactly as today.

**Answers.** `value_codes` and `translations` may sit at the top of the
profile, keyed by value, with the shape they have on a test or part. A test or
part that lists a value and has no entry of its own for it takes the
profile's entry: codes for each value in `values`, translations for each value
in `values` or `run_failure_values`. An entry on the test or part replaces the
profile's entry for that value only.

```json
"value_codes": {
  "DETECTED": [
    { "system": "http://loinc.org", "code": "LA11882-0" },
    { "system": "http://snomed.info/sct", "code": "260373001" }
  ]
},
"translations": { "INVALID": ["NON VALIDE", "UNGÜLTIG", "ERRO"] },
"default_test_mappings": [
  {
    "test_code": "HIVVL",
    "values": ["DETECTED", "NOT DETECTED", "INVALID"],
    "translations": { "INVALID": ["NON VALIDE", "UNGÜLTIG", "INVALIDO"] }
  }
]
```

**Citation.** `source` may sit at the top of the profile. A test without a
`source` takes it whole; a test's `source` may state only the field that
differs, `document` or `section`, and takes the other from the profile.

**Connection fields.** The Bridge's contract folder holds one standard field
for each common key (`dataFlow`, `transport`, `connectionRole`, `host`,
`senderId`, `port`, `serialPort`, `numberFormat`, `directory`,
`filePattern`). An entry in `connectionFields` that holds only `key` takes the
standard field for that key; any other entry is used as written. The order of
the list is kept.

## How the Bridge reads it

The Bridge expands a file into today's written-out shape as it loads it,
before it computes fingerprints, validates or serves the profile: for shipped
files, persisted revisions and drafts alike. So:

- The profile the Bridge serves is the one the file would be written out in
  full. OpenELIS, of any version, sees no difference, and the draft editor
  always works on the written-out profile.
- A shortened file and its written-out twin have the same fingerprints, so a
  distro copy that is written out is still the same revision as core's (point
  12 of [the spec](spec.md)).
- The validator checks the expanded profile as it does today, each test and
  part on its own. A rule that holds within one test, such as one translated
  text belonging to one value, is not applied across the profile's shared
  block: GeneXpert's Ukrainian text for DETECTED is also its text for
  POSITIVE, on different tests.
- The written form is also checked: a shared answer that no test or part
  lists, or a key-only connection field with no standard field, fails
  validation and the profile is set aside with that reason, like any other
  invalid file.

The Bridge's `docs/profile-authoring.md` describes the forms in the same pull
request that teaches the Bridge to read them.

## Readers of the raw files

Three tests read the shipped files from the Bridge submodule instead of asking
a running Bridge, so expansion at load does not reach them. Each learns the
forms, and two gain guards so they cannot pass while checking nothing:

- `HarnessDictionaryIntegrationTest` (OpenELIS) binds every answer of every
  shipped profile by its codes. A test helper applies the answer form before
  the profile is parsed. It reads every file in the profile folder instead of
  a hand-kept list, which today names five of the six shipped profiles.
- `AnalyzerBridgeContractConsumerTest` (OpenELIS) checks that every connection
  field label exists in `en.json`. It reads the standard fields from the
  Bridge's contract folder as well as each profile's own, and fails when a
  profile yields no labels.
- `test_fixtures_match_profile.py` (analyzer mock server) reads each test's
  and part's translations. Its helper applies the profile's shared
  translations the same way.

## Fields nothing reads

After the three forms, the contract stops requiring 13 fields and keeps
accepting them, so no distro file that carries one stops loading:
`analyzer_name`, `category`, `profileMeta.confidence`, `profileMeta.version`,
`capabilities.inboundResults`, `capabilities.connectionTest`,
`configDefaults.aggregationMode`, `configDefaults.flagMappings`,
`configDefaults.transforms`, `configDefaults.sheetIndex`,
`sheet_detection.strategy`, `communication.mode` and `assay`. No Bridge or
OpenELIS code reads them. `configDefaults.hasHeader`, `protocol.format` and
`protocol.version` stay: the mock server reads them.

Shipped profiles and templates stop writing them, which changes their
fingerprints once; nothing is refused because a fingerprint changed (point 12
of the spec). The draft editor on the Analyzer Types page stops showing inputs
for them. This covers item 10's `profileMeta.version`.

## Order and acceptance

1. Bridge: the three forms, tests first. Each form expands to exactly its
   written-out twin, a local entry included, and the file as written
   validates. No profile changes here.
2. Bridge: the shipped profiles and templates use the forms. The pinned
   fingerprints in `ShippedProfileCatalogTest` do not change, and the baseline
   profile tests pass with no expectation edited. GeneXpert is under 20,000
   bytes and Mindray under 13,000.
3. Bridge: the 13 fields stop being required. A profile validates with them
   and without them, and no shipped profile or template carries one.
4. Mock server: the fixture test applies shared translations.
5. Madagascar's and PNG's own catalogs load on the new Bridge build with no
   change to a distro file.
6. Bridge release, then OpenELIS: the Bridge and mock pins move, the two tests
   learn the forms and gain their guards, the draft editor loses the retired
   inputs. The dictionary test covers every shipped profile; the label test
   fails when one label is removed from `en.json`. An analyzer set up and
   active on the old Bridge stays active on the new one and its next result
   reaches review with no confirmation asked.

Not in this work: the Indonesia profiles, removing the Bridge's older reading
paths (Madagascar's GeneXpert profile still needs one), and rewriting distro or
site profiles, which keep loading as they are.
