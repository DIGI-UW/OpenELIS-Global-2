package org.openelisglobal.report.adhoc;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import jakarta.persistence.EntityManagerFactory;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.springframework.beans.factory.annotation.Autowired;

public class ReportingMetadataServiceImplTest extends BaseWebContextSensitiveTest {

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    private ReportingMetadataServiceImpl metadataService;

    @Before
    public void setUpFixture() throws Exception {
        executeDataSetWithStateManagement("testdata/reporting-sample-testing.xml");
        metadataService = new ReportingMetadataServiceImpl(entityManagerFactory);
    }

    @Test
    public void discoversEntitiesFromThePersistenceMetamodel() {
        assertFalse(metadataService.getAvailableEntities().isEmpty());
        assertTrue(metadataService.getAvailableEntities().stream()
                .anyMatch(entity -> entity.javaType().getName().startsWith("org.openelisglobal.")));
    }

    @Test
    public void unknownEntityIsNotExposed() {
        assertTrue(metadataService.getEntity("Unknown").isEmpty());
        assertTrue(metadataService.getFields("Unknown").isEmpty());
        assertTrue(metadataService.getRelationships("Unknown").isEmpty());
    }
}
