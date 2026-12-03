package org.openelisglobal.dataexchange.fhir;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import liquibase.change.Change;
import liquibase.change.core.RawSQLChange;
import liquibase.changelog.ChangeLogParameters;
import liquibase.changelog.ChangeSet;
import liquibase.changelog.DatabaseChangeLog;
import liquibase.parser.ChangeLogParserFactory;
import liquibase.precondition.Precondition;
import liquibase.precondition.core.ColumnExistsPrecondition;
import liquibase.precondition.core.IndexExistsPrecondition;
import liquibase.precondition.core.NotPrecondition;
import liquibase.precondition.core.PreconditionContainer;
import liquibase.resource.ClassLoaderResourceAccessor;
import org.junit.Test;

public class FhirUuidIndexesLiquibaseTest {

    private static final String BASE_CHANGELOG = "liquibase/base-changelog.xml";

    private record ExpectedIndex(String changeSetId, String tableName, String indexName) {
    }

    private static final List<ExpectedIndex> EXPECTED_INDEXES = List.of(
            new ExpectedIndex("059-add-analysis-fhir-uuid-index", "analysis", "idx_analysis_fhir_uuid"),
            new ExpectedIndex("059-add-result-fhir-uuid-index", "result", "idx_result_fhir_uuid"),
            new ExpectedIndex("059-add-sample-fhir-uuid-index", "sample", "idx_sample_fhir_uuid"),
            new ExpectedIndex("059-add-sample-item-fhir-uuid-index", "sample_item", "idx_sample_item_fhir_uuid"),
            new ExpectedIndex("059-add-patient-fhir-uuid-index", "patient", "idx_patient_fhir_uuid"));

    @Test
    public void baseChangelogParsesAndIncludesAllConcurrentFhirUuidIndexes() throws Exception {
        ClassLoaderResourceAccessor resourceAccessor = new ClassLoaderResourceAccessor();
        DatabaseChangeLog changelog = ChangeLogParserFactory.getInstance().getParser(BASE_CHANGELOG, resourceAccessor)
                .parse(BASE_CHANGELOG, new ChangeLogParameters(), resourceAccessor);

        Map<String, ChangeSet> byId = changelog.getChangeSets().stream()
                .filter(cs -> cs.getFilePath() != null && cs.getFilePath().endsWith("059-add-fhir-uuid-indexes.xml"))
                .collect(Collectors.toMap(ChangeSet::getId, Function.identity()));

        assertEquals(EXPECTED_INDEXES.size(), byId.size());

        for (ExpectedIndex expected : EXPECTED_INDEXES) {
            ChangeSet changeSet = byId.get(expected.changeSetId());
            assertNotNull("Missing changeset " + expected.changeSetId(), changeSet);
            assertEquals("openelisglobal", changeSet.getAuthor());
            assertFalse("runInTransaction must be false for CREATE INDEX CONCURRENTLY", changeSet.isRunInTransaction());

            PreconditionContainer preconditions = changeSet.getPreconditions();
            assertNotNull("Missing preconditions for " + expected.changeSetId(), preconditions);
            assertEquals(PreconditionContainer.FailOption.MARK_RAN, preconditions.getOnFail());

            List<Precondition> nested = preconditions.getNestedPreconditions();
            assertTrue("Expected columnExists precondition for " + expected.tableName(),
                    nested.stream().anyMatch(p -> p instanceof ColumnExistsPrecondition ce
                            && "clinlims".equals(ce.getSchemaName()) && expected.tableName().equals(ce.getTableName())
                            && "fhir_uuid".equals(ce.getColumnName())));
            assertTrue("Expected not(indexExists) precondition for " + expected.tableName(),
                    nested.stream()
                            .anyMatch(p -> p instanceof NotPrecondition not && not.getNestedPreconditions().stream()
                                    .anyMatch(inner -> inner instanceof IndexExistsPrecondition ie
                                            && "clinlims".equals(ie.getSchemaName())
                                            && expected.tableName().equals(ie.getTableName())
                                            && "fhir_uuid".equals(ie.getColumnNames()))));

            List<Change> changes = changeSet.getChanges();
            assertEquals(1, changes.size());
            assertTrue(changes.get(0) instanceof RawSQLChange);
            RawSQLChange createSql = (RawSQLChange) changes.get(0);
            assertEquals("postgresql", createSql.getDbms());
            assertFalse(createSql.isSplitStatements());
            assertEquals("CREATE INDEX CONCURRENTLY IF NOT EXISTS " + expected.indexName() + " ON clinlims."
                    + expected.tableName() + " (fhir_uuid)", createSql.getSql().trim());

            List<Change> rollbackChanges = changeSet.getRollback().getChanges();
            assertFalse("Missing rollback for " + expected.changeSetId(), rollbackChanges.isEmpty());
            assertEquals(1, rollbackChanges.size());
            assertTrue(rollbackChanges.get(0) instanceof RawSQLChange);
            RawSQLChange rollbackSql = (RawSQLChange) rollbackChanges.get(0);
            assertEquals("postgresql", rollbackSql.getDbms());
            assertFalse(rollbackSql.isSplitStatements());
            assertEquals("DROP INDEX CONCURRENTLY IF EXISTS clinlims." + expected.indexName(),
                    rollbackSql.getSql().trim());
        }
    }
}
