package org.openelisglobal.address;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import javax.xml.parsers.DocumentBuilderFactory;
import org.hibernate.SessionFactory;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.hibernate.cfg.Configuration;
import org.hibernate.metamodel.spi.MetamodelImplementor;
import org.hibernate.persister.entity.AbstractEntityPersister;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;
import org.openelisglobal.address.valueholder.AddressPart;
import org.openelisglobal.address.valueholder.OrganizationAddress;
import org.openelisglobal.barcode.valueholder.BarcodeLabelInfo;
import org.openelisglobal.county.valueholder.County;
import org.openelisglobal.label.valueholder.Label;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * ORM validation (Constitution V.4) for the address, county and label entities
 * moved from hbm.xml to annotations. Builds a SessionFactory without a
 * database, pins every column to the one the removed hbm.xml mapped, and checks
 * that production loads the annotated classes and that Liquibase creates the
 * version columns the annotations add, since production runs no hbm2ddl.
 */
public class AddressAndLabelHibernateMappingValidationTest {

    private static final List<Class<?>> MIGRATED = Arrays.asList(AddressPart.class, OrganizationAddress.class,
            BarcodeLabelInfo.class, County.class, Label.class);

    private static SessionFactory sessionFactory;

    @BeforeClass
    public static void buildSessionFactory() {
        Configuration configuration = new Configuration();
        MIGRATED.forEach(configuration::addAnnotatedClass);
        configuration.addResource("hibernate/hbm/Region.hbm.xml");
        configuration.addResource("hibernate/hbm/Scriptlet.hbm.xml");
        configuration.setProperty("hibernate.dialect", "org.hibernate.dialect.PostgreSQLDialect");
        configuration.setProperty("hibernate.hbm2ddl.auto", "none");
        sessionFactory = configuration.buildSessionFactory(
                new StandardServiceRegistryBuilder().applySettings(configuration.getProperties()).build());
    }

    @AfterClass
    public static void closeSessionFactory() {
        if (sessionFactory != null) {
            sessionFactory.close();
        }
    }

    @Test
    public void everyMigratedEntityIsRegistered() {
        for (Class<?> entity : MIGRATED) {
            assertNotNull(entity.getSimpleName() + " should be registered",
                    sessionFactory.getMetamodel().entity(entity));
        }
    }

    @Test
    public void addressPartKeepsItsColumnsAndGainsTheLastUpdatedVersion() {
        AbstractEntityPersister persister = persister(AddressPart.class);
        assertEquals("address_part", lower(persister.getTableName()));
        assertColumns(persister.getIdentifierColumnNames(), "id");
        assertColumns(persister.getPropertyColumnNames("partName"), "part_name");
        assertColumns(persister.getPropertyColumnNames("displayOrder"), "display_order");
        assertColumns(persister.getPropertyColumnNames("nameKey"), "display_key");
        assertEquals("last_updated", lower(persister.getVersionColumnName()));
    }

    @Test
    public void organizationAddressKeepsItsCompositeKeyColumns() {
        AbstractEntityPersister persister = persister(OrganizationAddress.class);
        assertEquals("organization_address", lower(persister.getTableName()));
        assertEquals(new HashSet<>(Arrays.asList("organization_id", "address_part_id")),
                new HashSet<>(Arrays.asList(lowered(persister.getIdentifierColumnNames()))));
        assertColumns(persister.getPropertyColumnNames("type"), "type");
        assertColumns(persister.getPropertyColumnNames("value"), "value");
        assertEquals("last_updated", lower(persister.getVersionColumnName()));
    }

    @Test
    public void barcodeLabelInfoKeepsItsColumns() {
        AbstractEntityPersister persister = persister(BarcodeLabelInfo.class);
        assertEquals("barcode_label_info", lower(persister.getTableName()));
        assertColumns(persister.getIdentifierColumnNames(), "id");
        assertColumns(persister.getPropertyColumnNames("code"), "code");
        assertColumns(persister.getPropertyColumnNames("numPrinted"), "numprinted");
        assertColumns(persister.getPropertyColumnNames("type"), "type");
        assertEquals("lastupdated", lower(persister.getVersionColumnName()));
    }

    @Test
    public void countyKeepsItsColumnsAndRegionJoin() {
        AbstractEntityPersister persister = persister(County.class);
        assertEquals("county", lower(persister.getTableName()));
        assertColumns(persister.getIdentifierColumnNames(), "id");
        assertColumns(persister.getPropertyColumnNames("county"), "county");
        assertColumns(persister.getPropertyColumnNames("region"), "region_id");
        assertEquals("lastupdated", lower(persister.getVersionColumnName()));
    }

    @Test
    public void labelKeepsItsColumnsAndScriptletJoin() {
        AbstractEntityPersister persister = persister(Label.class);
        assertEquals("label", lower(persister.getTableName()));
        assertColumns(persister.getIdentifierColumnNames(), "id");
        assertColumns(persister.getPropertyColumnNames("labelName"), "name");
        assertColumns(persister.getPropertyColumnNames("description"), "description");
        assertColumns(persister.getPropertyColumnNames("printerType"), "printer_type");
        assertColumns(persister.getPropertyColumnNames("scriptlet"), "scriptlet_id");
        assertEquals("lastupdated", lower(persister.getVersionColumnName()));
    }

    @Test
    public void migratedEntitiesHaveNoGetterConflicts() {
        for (Class<?> entity : MIGRATED) {
            Set<String> getters = new HashSet<>();
            Set<String> isGetters = new HashSet<>();
            for (Method method : entity.getMethods()) {
                if (method.getParameterCount() != 0 || method.getName().equals("getClass")) {
                    continue;
                }
                if (method.getName().startsWith("get") && method.getName().length() > 3) {
                    getters.add(method.getName().substring(3));
                } else if (method.getName().startsWith("is") && method.getName().length() > 2) {
                    isGetters.add(method.getName().substring(2));
                }
            }
            getters.retainAll(isGetters);
            assertTrue(entity.getSimpleName() + " has both get and is getters for " + getters, getters.isEmpty());
        }
    }

    @Test
    public void productionLoadsTheAnnotatedClassesInsteadOfTheHbmFiles() throws Exception {
        String persistence = resource("persistence/persistence.xml");
        String hibernateCfg = resource("hibernate/hibernate.cfg.xml");
        for (Class<?> entity : MIGRATED) {
            assertTrue(entity.getName() + " should be listed in persistence.xml",
                    persistence.contains("<class>" + entity.getName() + "</class>"));
            String hbm = "hibernate/hbm/" + entity.getSimpleName() + ".hbm.xml";
            assertFalse(hbm + " should not be mapped in hibernate.cfg.xml", hibernateCfg.contains(hbm));
            assertNull(hbm + " should be deleted", getClass().getClassLoader().getResource(hbm));
        }
    }

    @Test
    public void liquibaseAddsTheLastUpdatedColumnsTheAnnotationsVersionOn() throws Exception {
        assertTrue("base.xml should include 162-address-last-updated.xml",
                resource("liquibase/3.5.x.x/base.xml").contains("file=\"162-address-last-updated.xml\""));
        Document changelog = parse("liquibase/3.5.x.x/162-address-last-updated.xml");
        Set<String> added = new HashSet<>();
        NodeList addColumns = changelog.getElementsByTagNameNS("*", "addColumn");
        for (int i = 0; i < addColumns.getLength(); i++) {
            Element addColumn = (Element) addColumns.item(i);
            NodeList columns = addColumn.getElementsByTagNameNS("*", "column");
            for (int j = 0; j < columns.getLength(); j++) {
                added.add(addColumn.getAttribute("tableName") + "." + ((Element) columns.item(j)).getAttribute("name"));
            }
        }
        assertEquals(new HashSet<>(Arrays.asList("organization_address.last_updated", "address_part.last_updated")),
                added);
    }

    private static AbstractEntityPersister persister(Class<?> entity) {
        return (AbstractEntityPersister) ((MetamodelImplementor) sessionFactory.getMetamodel()).entityPersister(entity);
    }

    private static void assertColumns(String[] actual, String... expected) {
        assertArrayEquals(expected, lowered(actual));
    }

    private static String[] lowered(String[] columns) {
        return Arrays.stream(columns).map(AddressAndLabelHibernateMappingValidationTest::lower).toArray(String[]::new);
    }

    private static String lower(String value) {
        return value.toLowerCase(Locale.ROOT);
    }

    private String resource(String path) throws Exception {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(path)) {
            assertNotNull(path + " should be on the classpath", in);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private Document parse(String path) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(path)) {
            assertNotNull(path + " should be on the classpath", in);
            return factory.newDocumentBuilder().parse(in);
        }
    }
}
