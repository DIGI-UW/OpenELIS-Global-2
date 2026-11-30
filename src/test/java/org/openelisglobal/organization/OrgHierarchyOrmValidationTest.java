package org.openelisglobal.organization;

import static org.junit.Assert.assertNotNull;

import org.hibernate.SessionFactory;
import org.hibernate.cfg.Configuration;
import org.junit.Test;
import org.openelisglobal.organization.valueholder.OrgDistrict;
import org.openelisglobal.organization.valueholder.OrgFacility;
import org.openelisglobal.organization.valueholder.OrgRegion;
import org.openelisglobal.organization.valueholder.OrgWard;

/**
 * ORM validation test for the Organizations Management hierarchy entities
 * (OGC-272). Verifies that Hibernate can build its SessionFactory for all four
 * new annotated entity classes without a live database connection.
 *
 * <p>
 * Constitution V.4: must run in &lt;5 seconds and require no database.
 */
public class OrgHierarchyOrmValidationTest {

    @Test
    public void orgHierarchyMappingBuildsWithoutDatabaseAccess() {
        Configuration config = new Configuration();
        config.addAnnotatedClass(OrgRegion.class);
        config.addAnnotatedClass(OrgDistrict.class);
        config.addAnnotatedClass(OrgFacility.class);
        config.addAnnotatedClass(OrgWard.class);

        config.setProperty("hibernate.dialect", "org.hibernate.dialect.PostgreSQLDialect");

        SessionFactory factory = config.buildSessionFactory();

        assertNotNull("SessionFactory must not be null", factory);
        assertNotNull(factory.getMetamodel().entity(OrgRegion.class));
        assertNotNull(factory.getMetamodel().entity(OrgDistrict.class));
        assertNotNull(factory.getMetamodel().entity(OrgFacility.class));
        assertNotNull(factory.getMetamodel().entity(OrgWard.class));

        factory.close();
    }
}
