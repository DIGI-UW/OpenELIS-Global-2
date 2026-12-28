# Generic ad-hoc reporting backend foundation

The reporting metadata and graph services provide read-only discovery of the
OpenELIS JPA model. They do not execute report queries or expose unrestricted
database access.

## ReportingMetadataService

`ReportingMetadataServiceImpl` obtains the JPA `Metamodel` from the
application's `EntityManagerFactory`. It enumerates JPA entity types and their
attributes, identifies primary keys and relationship cardinalities, and records
whether an attribute is basic, embedded, or associative. Discovery does not
execute entity queries.

Automatic discovery is technical metadata. Sensitive field-name heuristics and
binary/basic-blob types are not marked reportable. Internal/audit/authentication
entities are not marked reporting eligible. A later curated metadata mechanism
should refine these defaults.

## ReportingGraphService

`ReportingGraphServiceImpl` converts discovered entities and relationships into
an application-level graph. Nodes contain entity identity and eligibility; edges
retain source, target, property, cardinality, direction, optionality, and join
information. Bidirectional associations and multiple relationships between the
same entities remain separate edges.

The metadata and graph results are cached in memory. `refresh()` invalidates and
rebuilds the graph after persistence metadata changes (normally only module or
application startup). Traversal visits each node once in a visited-node set and
is bounded by a caller-provided depth.

## Future query planning

A future query planner can use graph paths and field metadata to select join
paths, but should still apply reporting eligibility and authorization policy.
Criteria execution should reuse `FhirCriteriaContext` and `FhirQueryContext`
rather than introduce another criteria abstraction. The reporting services
should produce metadata and join descriptions for the planner; they should not
replace Criteria API execution.

Examples of actual persistence classes include `Patient`,
`org.openelisglobal.patient.valueholder.Patient`, `Sample`
(`org.openelisglobal.sample.valueholder.Sample`), and `Test`
(`org.openelisglobal.test.valueholder.Test`). Actual metamodel entity names and
relationship paths depend on the configured persistence unit.
