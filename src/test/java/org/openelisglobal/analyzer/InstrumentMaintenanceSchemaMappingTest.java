package org.openelisglobal.analyzer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;

import java.io.InputStream;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import javax.xml.parsers.DocumentBuilderFactory;
import org.hibernate.SessionFactory;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.hibernate.cfg.Configuration;
import org.hibernate.metamodel.spi.MetamodelImplementor;
import org.hibernate.persister.entity.AbstractEntityPersister;
import org.junit.Test;
import org.openelisglobal.analyzer.valueholder.AnalyzerMaintenanceCertificate;
import org.openelisglobal.analyzer.valueholder.AnalyzerMaintenanceEvent;
import org.openelisglobal.analyzer.valueholder.AnalyzerRequiredCheck;
import org.openelisglobal.analyzer.valueholder.AnalyzerServiceRemoval;
import org.openelisglobal.analyzer.valueholder.AnalyzerServiceStatusChange;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * OGC-1015: the maintenance log and service status tables, checked column by
 * column against the Liquibase changelogs that create them. The integration
 * tests run with hbm2ddl update, which silently adds a mapped column the
 * changelog forgot, so only this check sees a gap that production, which runs
 * no hbm2ddl, answers with a 500 on the first read.
 */
public class InstrumentMaintenanceSchemaMappingTest {

    private static final String CHANGES = "liquibase/3.6.x.x/changes/";
    private static final String MAINTENANCE_LOG = CHANGES + "20270101T1700-OGC-1015-maintenance-log.xml";
    private static final String SERVICE_STATUS = CHANGES + "20270101T1800-OGC-1015-service-status.xml";

    private static final Map<Class<?>, String> CHANGELOG_OF = new LinkedHashMap<>();
    static {
        CHANGELOG_OF.put(AnalyzerMaintenanceEvent.class, MAINTENANCE_LOG);
        CHANGELOG_OF.put(AnalyzerMaintenanceCertificate.class, MAINTENANCE_LOG);
        CHANGELOG_OF.put(AnalyzerRequiredCheck.class, SERVICE_STATUS);
        CHANGELOG_OF.put(AnalyzerServiceRemoval.class, SERVICE_STATUS);
        CHANGELOG_OF.put(AnalyzerServiceStatusChange.class, SERVICE_STATUS);
    }

    @Test
    public void everyColumnTheEntitiesMapIsOneTheirChangelogCreates() throws Exception {
        Configuration configuration = new Configuration();
        CHANGELOG_OF.keySet().forEach(configuration::addAnnotatedClass);
        configuration.setProperty("hibernate.dialect", "org.hibernate.dialect.PostgreSQLDialect");
        configuration.setProperty("hibernate.hbm2ddl.auto", "none");
        try (SessionFactory sessionFactory = configuration.buildSessionFactory(
                new StandardServiceRegistryBuilder().applySettings(configuration.getProperties()).build())) {
            for (Map.Entry<Class<?>, String> entry : CHANGELOG_OF.entrySet()) {
                AbstractEntityPersister persister = (AbstractEntityPersister) ((MetamodelImplementor) sessionFactory
                        .getMetamodel()).entityPersister(entry.getKey());
                String table = unqualified(persister.getTableName());
                Set<String> created = createdColumns(entry.getValue(), table);
                assertFalse(entry.getValue() + " should create " + table, created.isEmpty());
                Set<String> missing = mappedColumns(persister);
                missing.removeAll(created);
                assertEquals(entry.getKey().getSimpleName() + " maps columns " + table + " does not have",
                        new TreeSet<String>(), missing);
            }
        }
    }

    private static Set<String> mappedColumns(AbstractEntityPersister persister) {
        Set<String> columns = new TreeSet<>();
        Arrays.stream(persister.getIdentifierColumnNames()).map(InstrumentMaintenanceSchemaMappingTest::lower)
                .forEach(columns::add);
        if (persister.isVersioned()) {
            columns.add(lower(persister.getVersionColumnName()));
        }
        for (int i = 0; i < persister.getPropertyNames().length; i++) {
            String[] propertyColumns = persister.getPropertyColumnNames(i);
            if (propertyColumns != null) {
                Arrays.stream(propertyColumns).filter(column -> column != null)
                        .map(InstrumentMaintenanceSchemaMappingTest::lower).forEach(columns::add);
            }
        }
        return columns;
    }

    private Set<String> createdColumns(String changelog, String table) throws Exception {
        Document document = parse(changelog);
        Set<String> columns = new TreeSet<>();
        for (String tag : new String[] { "createTable", "addColumn" }) {
            NodeList changes = document.getElementsByTagNameNS("*", tag);
            for (int i = 0; i < changes.getLength(); i++) {
                Element change = (Element) changes.item(i);
                if (!table.equals(lower(change.getAttribute("tableName")))) {
                    continue;
                }
                NodeList declared = change.getElementsByTagNameNS("*", "column");
                for (int j = 0; j < declared.getLength(); j++) {
                    columns.add(lower(((Element) declared.item(j)).getAttribute("name")));
                }
            }
        }
        return columns;
    }

    private Document parse(String path) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(path)) {
            assertNotNull(path + " should be on the classpath", in);
            return factory.newDocumentBuilder().parse(in);
        }
    }

    private static String unqualified(String table) {
        String name = table.substring(table.lastIndexOf('.') + 1);
        return lower(name.replace("\"", ""));
    }

    private static String lower(String value) {
        return value.toLowerCase(Locale.ROOT);
    }
}
