package org.openelisglobal.microbiology;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.configuration.service.DomainConfigurationHandler;
import org.openelisglobal.inventory.service.InventoryItemService;
import org.openelisglobal.microbiology.fixture.MicrobiologyTestFixtures;
import org.openelisglobal.test.service.TestService;
import org.openelisglobal.testreagentlink.service.TestReagentLinkService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

public class MicroCultureMediaRollbackIntegrationTest extends BaseWebContextSensitiveTest {
    private static final String HEADER = "mediumName,units,trackLots,testCode,usageType\n";

    @Autowired
    private List<DomainConfigurationHandler> handlers;
    @Autowired
    private MicrobiologyTestFixtures fixtures;
    @Autowired
    private TestService tests;
    @Autowired
    private InventoryItemService items;
    @Autowired
    private TestReagentLinkService links;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @PersistenceContext
    private EntityManager entityManager;

    private String testId;
    private String testCode;
    private String medium;

    @Before
    public void aCommittedCultureTest() {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 7).toUpperCase();
        testCode = "MR" + suffix;
        medium = "Rollback agar " + suffix;
        var test = fixtures.createCatalogTest();
        testId = test.getId();
        test.setLocalCode(testCode);
        test.setSysUserId("1");
        tests.update(test);
    }

    @After
    public void removeWhatTheTestCreated() {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            links.getByTestId(testId).forEach(entityManager::remove);
            var stored = items.getByExactName(medium);
            if (stored != null) {
                entityManager.remove(stored);
            }
            entityManager.remove(entityManager.find(org.openelisglobal.test.valueholder.Test.class, testId));
        });
    }

    @Test
    public void aFileWithOneBadRowLoadsNothing() {
        String csv = HEADER + String.join(",", medium, "plate", "Y", testCode, "PRIMARY") + "\n"
                + String.join(",", medium + " 2", "plate", "Y", "NOSUCHTEST", "PRIMARY") + "\n";

        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, () -> handler()
                .processConfiguration(new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8)), "media.csv"));

        assertEquals("Line 3: unknown test NOSUCHTEST", refused.getMessage());
        assertNull(items.getByExactName(medium));
        assertEquals(0, links.getByTestId(testId).size());
    }

    private DomainConfigurationHandler handler() {
        return handlers.stream().filter(candidate -> "microbiology-media".equals(candidate.getDomainName())).findFirst()
                .orElseThrow(() -> new AssertionError("no configuration handler for the microbiology-media domain"));
    }
}
