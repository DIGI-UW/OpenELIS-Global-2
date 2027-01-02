# Clinical laboratory workload report

## Scope

This backend vertical slice executes a read-only clinical laboratory workload
report against the OpenELIS PostgreSQL/Testcontainers persistence unit. It does
not implement frontend rendering or export.

## Persistence model

The query starts from `org.openelisglobal.analysis.valueholder.Analysis` and
joins:

- `Analysis.testSection` to `org.openelisglobal.test.valueholder.TestSection`
- `Analysis.test` to `org.openelisglobal.test.valueholder.Test`

The XML/HBM mappings define `testSection` through `TEST_SECT_ID` and `test`
through `TEST_ID`. The report uses `Analysis.enteredDate` as the requested-date
filter, `TestSection.testSectionName` as laboratory, and `Test.name` as test.

The conceptual order/test/sample/lab chain is not required for this slice.
`Analysis` is the clinical order-test/order-test entity used by OpenELIS and has
the required test and laboratory relationships. `SampleItem` is not needed for
the workload count once each `Analysis` represents a requested test.

## Query structure

The report is grouped by laboratory name and test name and counts distinct
analysis IDs:

```text
FROM Analysis
INNER JOIN Analysis.testSection
INNER JOIN Analysis.test
WHERE Analysis.enteredDate BETWEEN :start AND :end
  AND (authorized test-section scope predicate)
GROUP BY TestSection.testSectionName, Test.name
```

The first report plan is intentionally constrained to the report fields
`laboratory`, `test`, and `numberOfTests`. Unsupported or duplicate fields are
rejected before Criteria API construction.

## Planning and graph resolution

`ReportingQueryPlanner` resolves `Analysis`, `TestSection`, and `Test` through
`ReportingMetadataService`, verifies `Analysis.enteredDate`, and resolves joins
through `ReportingGraphService.findRelationships`. Ambiguous or unsupported
relationships are rejected. The relationship graph supplies the join property;
the executor uses that validated model rather than client-supplied Java paths.

## Criteria API and FhirCriteriaContext

`ReportingQueryExecutor` reuses `FhirCriteriaContext` for:

- the main `CriteriaQuery`
- join registration and aliases
- parameterized predicates
- predicate application
- shared typed-query creation

Dynamic test-section and test joins, scalar projections, `COUNT(DISTINCT ...)`,
grouping, range predicates, pagination, and maximum result limits are composed
for this reporting executor. No shared FHIR behavior or FHIR query abstraction
was replaced.

## Authorization

The workload service resolves the current system user through
`UserContextHolder`, requires existing Reports or Global Administrator access
through `ReportingAccess`, and constrains non-global users to their authorized
report lab sections. A client laboratory scope is accepted only if
`ReportingAccess.requireScope` validates it. Global scope is represented
explicitly and is not an empty authorized-section set.

## Safeguards

- Read-only transaction and Criteria API query execution.
- Metadata validation before query construction.
- Parameterized date predicates.
- Maximum 500 rows per request, with bounded offset pagination.
- Join depth is fixed to the two relationships required by this report.
- Distinct analysis-ID counting avoids duplicate aggregate counts.

## Tests

The PostgreSQL integration test uses `BaseWebContextSensitiveTest`,
Testcontainers PostgreSQL, and DBUnit fixture
`testdata/reporting-sample-testing.xml`. It covers real aggregation, date
filtering, empty results, invalid fields, unauthorized scope, and no change to
the analysis row count.

Executed:

```text
mvn -Dtest='org.openelisglobal.report.adhoc.*Test' test
Tests run: 11, Failures: 0, Errors: 0, Skipped: 0
```

The 5-test clinical workload integration class passed against the existing
PostgreSQL/Testcontainers setup.

## Limitations

- Dynamic field selection is limited to the three fields in the first report.
- Laboratory is represented by `TestSection.testSectionName`, not a separate
  organization/lab identity.
- Requested test date is `Analysis.enteredDate`; other possible clinical request
  dates can require a separately approved report contract.
- Pagination is in-memory from the bounded database result set; the executor
  does not currently return a separate server-wide aggregate total.
