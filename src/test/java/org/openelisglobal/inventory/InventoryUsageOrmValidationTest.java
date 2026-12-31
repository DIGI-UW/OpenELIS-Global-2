package org.openelisglobal.inventory;

import static org.junit.Assert.assertNotNull;

import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.metamodel.EntityType;
import org.hibernate.SessionFactory;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.inventory.valueholder.InventoryUsage;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Constitution V.4 ORM validation test for {@link InventoryUsage} event
 * provenance fields added for #3530. Uses the Spring
 * {@link EntityManagerFactory} because {@code InventoryLot} carries a
 * pre-existing dual {@code @Version} alongside {@code BaseObject.lastupdated}
 * that standalone Hibernate {@code Configuration} rejects when building
 * {@code MetamodelImpl}.
 */
public class InventoryUsageOrmValidationTest extends BaseWebContextSensitiveTest {

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Test
    public void entityManagerFactory_registersInventoryUsageEventAttributes() {
        SessionFactory sf = entityManagerFactory.unwrap(SessionFactory.class);
        EntityType<InventoryUsage> usageType = sf.getMetamodel().entity(InventoryUsage.class);
        assertNotNull(usageType);
        assertNotNull(usageType.getAttribute("sourceType"));
        assertNotNull(usageType.getAttribute("sourceTestId"));
        assertNotNull(usageType.getAttribute("unit"));
        assertNotNull(usageType.getAttribute("voidedEventIds"));
        assertNotNull(usageType.getAttribute("quantityUsed"));
    }
}
