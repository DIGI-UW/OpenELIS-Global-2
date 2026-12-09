package org.openelisglobal.configuration.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.List;
import javax.sql.DataSource;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.unitofmeasure.service.UnitOfMeasureService;
import org.openelisglobal.unitofmeasure.valueholder.UnitOfMeasure;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * OGC-1751: a loader called inside a caller's transaction, as test fixtures do,
 * runs its rows in that transaction, each behind a savepoint. A row in a
 * transaction of its own could not see the caller's uncommitted work and waited
 * forever on the locks the caller held (AntibiogramServiceIntegrationTest hung
 * in MicrobiologyTestFixtures).
 */
public class RowTransactionRunnerIntegrationTest extends BaseWebContextSensitiveTest {

    private static final String PREFIX = "RTR1751 ";

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private UnitOfMeasureService unitOfMeasureService;

    @Autowired
    private DataSource dataSource;

    private JdbcTemplate jdbc;

    @Before
    public void setUp() {
        jdbc = new JdbcTemplate(dataSource);
        cleanup();
    }

    @After
    public void tearDown() {
        cleanup();
    }

    @Test
    public void aRowInsideTheCallersTransactionSeesTheCallersUncommittedWork() {
        Integer seen = new TransactionTemplate(transactionManager).execute(status -> {
            status.setRollbackOnly();
            insertUnitByJdbc(PREFIX + "caller");
            try (RowTransactionRunner runner = new RowTransactionRunner(transactionManager)) {
                return runner.run(() -> countUnits());
            }
        });

        assertEquals(Integer.valueOf(1), seen);
    }

    @Test
    public void aRefusedRowRollsBackAlone_andTheRowsCommitOrRollBackWithTheCaller() {
        Integer inside = new TransactionTemplate(transactionManager).execute(status -> {
            status.setRollbackOnly();
            insertUnitByJdbc(PREFIX + "caller");
            try (RowTransactionRunner runner = new RowTransactionRunner(transactionManager)) {
                runner.run(() -> insertUnit(PREFIX + "a"));
                boolean refused = false;
                try {
                    runner.run(() -> insertUnit(PREFIX + "x".repeat(40)));
                } catch (RuntimeException e) {
                    refused = true;
                }
                assertTrue("the over-long name is refused", refused);
                runner.run(() -> insertUnit(PREFIX + "b"));
            }
            return countUnits();
        });

        assertEquals("the caller's row and the two accepted rows", Integer.valueOf(3), inside);
        assertEquals("they roll back with the caller", Integer.valueOf(0), countUnits());
    }

    @Test
    public void rowsRunInsideTheCallersTransactionCommitWithIt() {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            insertUnitByJdbc(PREFIX + "caller");
            try (RowTransactionRunner runner = new RowTransactionRunner(transactionManager)) {
                runner.run(() -> insertUnit(PREFIX + "a"));
                runner.run(() -> insertUnit(PREFIX + "b"));
            }
        });

        assertEquals(Integer.valueOf(3), countUnits());
    }

    @Test
    public void withoutACallersTransactionEachRowCommitsOnItsOwn() {
        boolean refused = false;
        try (RowTransactionRunner runner = new RowTransactionRunner(transactionManager)) {
            runner.run(() -> insertUnit(PREFIX + "own"));
            try {
                runner.run(() -> insertUnit(PREFIX + "x".repeat(40)));
            } catch (RuntimeException e) {
                refused = true;
            }
        }

        assertTrue("the over-long name is refused", refused);
        assertEquals(List.of(PREFIX + "own"), jdbc
                .queryForList("SELECT name FROM clinlims.unit_of_measure WHERE name LIKE 'RTR1751%'", String.class));
    }

    private String insertUnit(String name) {
        UnitOfMeasure unit = new UnitOfMeasure();
        unit.setUnitOfMeasureName(name);
        unit.setDescription(name);
        unit.setSysUserId("1");
        return unitOfMeasureService.insert(unit);
    }

    private void insertUnitByJdbc(String name) {
        jdbc.update("INSERT INTO clinlims.unit_of_measure (id, name, description, lastupdated)"
                + " VALUES (nextval('clinlims.unit_of_measure_seq'), ?, ?, NOW())", name, name);
    }

    private Integer countUnits() {
        return jdbc.queryForObject("SELECT count(*) FROM clinlims.unit_of_measure WHERE name LIKE 'RTR1751%'",
                Integer.class);
    }

    private void cleanup() {
        jdbc.update("DELETE FROM clinlims.unit_of_measure WHERE name LIKE 'RTR1751%'");
    }
}
