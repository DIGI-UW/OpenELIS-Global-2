package org.openelisglobal.reports.dataexport;

import static org.junit.Assert.*;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.qaevent.valueholder.NcEvent;
import org.openelisglobal.qaevent.valueholder.NceSpecimen;
import org.openelisglobal.qaevent.valueholder.NceType;
import org.openelisglobal.reports.dataexport.dao.NonConformanceExportDAO;
import org.openelisglobal.reports.dataexport.form.ExportFilter;
import org.openelisglobal.reports.dataexport.form.ExportSnapshot;
import org.openelisglobal.reports.dataexport.form.ReportSourceConfig;
import org.openelisglobal.reports.dataexport.service.ReportingCatalogService;
import org.openelisglobal.sampleitem.service.SampleItemServiceImpl;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

@Transactional
public class NonConformanceExportMappingIntegrationTest extends BaseWebContextSensitiveTest {
    @Autowired
    private NonConformanceExportDAO occurrences;
    @Autowired
    private ReportingCatalogService catalog;
    @PersistenceContext
    private EntityManager entityManager;

    @Before
    public void fixture() throws Exception {
        executeDataSetWithStateManagement("testdata/reporting-sample-testing.xml");
    }

    @Test
    public void bundledDefinitionUsesTheCommonCatalogWithExplicitColumnSelection() {
        var definition = catalog.definition("NON_CONFORMANCE");
        assertEquals("eventOrRecordedDate", definition.dateAnchor());
        assertEquals(List.of("TABLE"), definition.layouts());
        assertTrue(catalog.defaultColumns(definition, "TABLE").isEmpty());
        var fields = catalog.variables(definition, "TABLE").stream().map(field -> field.id()).toList();
        assertTrue(fields.containsAll(List.of("ncAccessionNumber", "rejectionReason", "rejectionDate", "rejectionStage",
                "rejectedBy", "ncDateBasis", "ncEventDate", "ncRecordedDate", "ncStatus")));
    }

    @Test
    public void knownEventDateWinsAndRecordedOnlyEventsRemainEligible() {
        var known = event("2026-05-05", "2026-05-08");
        var recorded = event(null, "2026-05-05");
        var outside = event("2026-05-04", "2026-05-05");
        var undated = event(null, null);
        entityManager.flush();
        try (var rows = occurrences.events(request("2026-05-05", "2026-05-05"))) {
            var ids = rows.map(NonConformanceExportDAO.EventRow::eventId).toList();
            assertTrue(ids.containsAll(List.of(known.getId(), recorded.getId())));
            assertFalse(ids.contains(outside.getId()));
            assertFalse(ids.contains(undated.getId()));
        }
    }

    @Test
    public void rangeIncludesBothDaysAndDoesNotCollapseEqualEvents() {
        var first = event("2026-05-05", null);
        var last = event(null, "2026-05-06");
        var equal = event(null, "2026-05-06");
        var before = event(null, "2026-05-04");
        var after = event("2026-05-07", null);
        entityManager.flush();
        try (var rows = occurrences.events(request("2026-05-05", "2026-05-06"))) {
            var ids = rows.map(NonConformanceExportDAO.EventRow::eventId).toList();
            assertTrue(ids.containsAll(List.of(first.getId(), last.getId(), equal.getId())));
            assertFalse(ids.contains(before.getId()));
            assertFalse(ids.contains(after.getId()));
        }
    }

    @Test
    public void specimenReasonUsesItsOwnCatalogAndLegacyOccurrenceStaysSeparate() throws Exception {
        executeDataSetWithStateManagement("testdata/reporting-nonconformance.xml");
        var specimen = entityManager.find(SampleItem.class, "1");
        specimen.setRejected(true);
        specimen.setRejectReasonId("90001");
        var first = event(null, "2026-05-05");
        var repeated = event(null, "2026-05-05");
        for (var event : List.of(first, repeated)) {
            event.setNceTypeId(90001);
            var link = new NceSpecimen();
            link.setNceId(event.getId());
            link.setSampleItemId(1);
            entityManager.persist(link);
        }
        entityManager.flush();
        try (var rows = occurrences.events(request("2026-05-05", "2026-05-05"))) {
            var matched = rows.filter(row -> List.of(first.getId(), repeated.getId()).contains(row.eventId())).toList();
            assertEquals(2, matched.size());
            assertNotEquals(matched.get(0).linkId(), matched.get(1).linkId());
            for (var row : matched) {
                assertEquals("1", row.specimenId());
                assertEquals("12345", row.accession());
                assertEquals("Haemolysed", row.reason());
            }
        }
        try (var rows = occurrences.rejections(request("2026-05-05", "2026-05-05"), false)) {
            var legacy = rows.toList();
            assertEquals(1, legacy.size());
            assertEquals("90001", legacy.get(0).id());
            assertEquals("Haemolysed", legacy.get(0).reason());
            assertEquals("1", legacy.get(0).specimenId());
        }
    }

    /**
     * OGC-1507 BR-4: an event's type prints in the language of the user who asked
     * for the export; a job stored before the language was captured prints English.
     */
    @Test
    public void anEventsTypePrintsInTheLanguageOfTheUserWhoAskedForTheExport() {
        var type = new NceType();
        type.setName("QC failure");
        type.setDisplayKey("nce.type.qc_failure");
        type.setActive(true);
        entityManager.persist(type);
        var event = event(null, "2026-05-05");
        event.setNceTypeId(type.getId());
        entityManager.flush();

        try (var rows = occurrences.events(request("2026-05-05", "2026-05-05", "fr-FR"))) {
            assertEquals("Échec du contrôle qualité",
                    rows.filter(row -> row.eventId().equals(event.getId())).findFirst().orElseThrow().reason());
        }
        try (var rows = occurrences.events(request("2026-05-05", "2026-05-05"))) {
            assertEquals("QC failure",
                    rows.filter(row -> row.eventId().equals(event.getId())).findFirst().orElseThrow().reason());
        }
    }

    /**
     * OGC-1680 review: the Rejection Stage names the reporting lab unit as the
     * screens do in the user's language, as Sample & Testing names it.
     */
    @Test
    public void theRejectionStageNamesTheLabUnitInTheLanguageOfTheUser() {
        var event = event(null, "2026-05-05");
        entityManager.flush();

        try (var rows = occurrences.events(request("2026-05-05", "2026-05-05", "en"))) {
            assertEquals("Test Localization 1",
                    rows.filter(row -> row.eventId().equals(event.getId())).findFirst().orElseThrow().stage());
        }
        try (var rows = occurrences.events(request("2026-05-05", "2026-05-05", "fr-FR"))) {
            assertEquals("TB",
                    rows.filter(row -> row.eventId().equals(event.getId())).findFirst().orElseThrow().stage());
        }
    }

    /**
     * OGC-1652: a rejection names where the specimen came from, found through its
     * lab number, and an event with no specimen leaves the Location columns blank.
     */
    @Test
    public void aRejectionCarriesWhereItsSpecimenCameFrom() throws Exception {
        executeDataSetWithStateManagement("testdata/reporting-nonconformance.xml");
        ExportLocationFixture.attach(entityManager, "1");
        var specimen = entityManager.find(SampleItem.class, "1");
        specimen.setRejected(true);
        specimen.setRejectReasonId("90001");
        event(null, "2026-05-05");
        entityManager.flush();
        entityManager.clear();
        var definition = catalog.definition("NON_CONFORMANCE");
        var available = catalog.variables(definition, "TABLE").stream()
                .collect(java.util.stream.Collectors.toMap(v -> v.id(), java.util.function.Function.identity()));
        var fields = List.of("ncRecordSource", "ncAccessionNumber", "referringSite", "wardDept",
                "area:" + ExportLocationFixture.REGION_TYPE);
        var snapshot = new ExportSnapshot(definition, "TABLE", fields.stream().map(available::get).toList(),
                new ExportFilter("2026-05-05", "2026-05-05", List.of("1"), List.of(), List.of()), "UTC", List.of());
        var output = new java.io.StringWriter();

        catalog.source(definition.source()).write(output, snapshot);

        String csv = output.toString();
        assertTrue(csv, csv.contains("Recorded rejection,12345,Alotau Hospital,Maternity Ward,Southern Region\r\n"));
        assertTrue(csv, csv.contains("Non-conformance event,,,,\r\n"));
    }

    /**
     * OGC-1656: a specimen rejected at order entry records only its reason note, no
     * rejection occurrence. It is a rejection row: its lab number, when it was
     * received, its sample type, the reason and when it was rejected. With the Test
     * column chosen it is one row per test ordered on it.
     */
    @Test
    public void aSpecimenRejectedAtOrderEntryIsARowAndOneRowPerTestWhenTestIsChosen() throws Exception {
        rejectAtOrderEntry();
        entityManager.createNativeQuery("INSERT INTO clinlims.analysis (id, sampitem_id, test_sect_id, test_id,"
                + " revision, status_id, analysis_type, lastupdated) VALUES (99951, 1, 1, 2, 1, 4, 'ROUTINE', now())")
                .executeUpdate();
        entityManager.flush();
        entityManager.clear();

        String rows = write(List.of("ncAccessionNumber", "ncRequestDate", "ncSampleType", "rejectionReason",
                "rejectionDate", "ncRecordSource"));
        assertEquals(rows, 1, rows.split("Rejected specimen", -1).length - 1);
        assertTrue(rows, rows
                .contains("12345,2023-11-15,Test Localization 1,Insufficient volume,2026-05-05,Rejected specimen\r\n"));

        String byTest = write(List.of("ncAccessionNumber", "ncTest", "ncRecordSource"));
        assertTrue(byTest, byTest.contains("12345,Test Localization 1,Rejected specimen\r\n"));
        assertTrue(byTest, byTest.contains("12345,Test Localization 2,Rejected specimen\r\n"));
    }

    /**
     * OGC-1656: a rejected specimen that already has a recorded rejection
     * occurrence is that occurrence's row, not a second one.
     */
    @Test
    public void aSpecimenWithARecordedRejectionIsNotCountedTwice() throws Exception {
        executeDataSetWithStateManagement("testdata/reporting-nonconformance.xml");
        rejectAtOrderEntry();
        entityManager.flush();

        try (var rows = occurrences.specimenRejections(request("2026-05-05", "2026-05-05"))) {
            assertEquals(0, rows.count());
        }
        try (var rows = occurrences.rejections(request("2026-05-05", "2026-05-05"), false)) {
            assertEquals(1, rows.count());
        }
    }

    /**
     * OGC-1656 review: the Test column stays inside the requester's lab sections. A
     * test from another section on the same rejected specimen is not a row.
     */
    @Test
    public void perTestRowsStayInsideTheRequestersLabSections() throws Exception {
        rejectAtOrderEntry();
        entityManager.createNativeQuery("INSERT INTO clinlims.analysis (id, sampitem_id, test_sect_id, test_id,"
                + " revision, status_id, analysis_type, lastupdated) VALUES (99951, 1, 2, 2, 1, 4, 'ROUTINE', now())")
                .executeUpdate();
        entityManager.flush();
        entityManager.clear();

        String byTest = write(List.of("ncAccessionNumber", "ncTest", "ncRecordSource"));

        assertTrue(byTest, byTest.contains("12345,Test Localization 1,Rejected specimen\r\n"));
        assertFalse(byTest, byTest.contains("Test Localization 2"));
    }

    /**
     * OGC-1656 review: Sample rejections lists rejected specimens only, as the CSV
     * Rejection Report does. Non-Conformance keeps every event and occurrence.
     */
    @Test
    public void sampleRejectionsListsRejectedSpecimensOnly() throws Exception {
        executeDataSetWithStateManagement("testdata/reporting-nonconformance.xml");
        event("2026-05-05", "2026-05-05");
        entityManager.flush();
        List<String> columns = List.of("ncAccessionNumber", "rejectionReason", "ncRecordSource");

        String beforeRejection = write("SAMPLE_REJECTIONS", columns);
        assertFalse(beforeRejection, beforeRejection.contains("12345"));
        assertFalse(beforeRejection, beforeRejection.contains("Non-conformance event"));
        String everything = write("NON_CONFORMANCE", columns);
        assertTrue(everything, everything.contains("Non-conformance event"));
        assertTrue(everything, everything.contains("12345,Haemolysed,Recorded rejection\r\n"));

        rejectAtOrderEntry();
        entityManager.flush();
        String rejections = write("SAMPLE_REJECTIONS", columns);
        assertTrue(rejections, rejections.contains("12345,Haemolysed,Recorded rejection\r\n"));
        assertFalse(rejections, rejections.contains("Non-conformance event"));
    }

    @Test
    public void anEarlierOccurrenceDoesNotHideALaterOrderEntryRejection() throws Exception {
        assertOrderEntryRejectionWithOccurrenceAt("2026-02-05T12:00:00Z");
    }

    @Test
    public void anOccurrenceAtTheExclusiveEndDoesNotHideAnEarlierOrderEntryRejection() throws Exception {
        assertOrderEntryRejectionWithOccurrenceAt("2026-05-06T00:00:00Z");
    }

    @Test
    public void editingASpecimenWithoutAReasonNoteDoesNotRepeatItsRecordedRejection() throws Exception {
        entityManager.createQuery("update SampleItem set rejected = true, lastupdated = :edited where id = '1'")
                .setParameter("edited", Timestamp.from(Instant.parse("2026-05-06T12:00:00Z"))).executeUpdate();
        var editDay = request("2026-05-06", "2026-05-06");
        try (var rows = occurrences.specimenRejections(editDay)) {
            assertEquals(List.of("1"), rows.map(NonConformanceExportDAO.SpecimenRejectionRow::specimenId).toList());
        }
        executeDataSetWithStateManagement("testdata/reporting-nonconformance.xml");
        try (var rows = occurrences.specimenRejections(editDay)) {
            assertEquals(0, rows.count());
        }
    }

    private void assertOrderEntryRejectionWithOccurrenceAt(String occurrenceTime) throws Exception {
        executeDataSetWithStateManagement("testdata/reporting-nonconformance.xml");
        entityManager.createQuery("update SampleQaEvent set enteredDate = :entered where id = '90001'")
                .setParameter("entered", Timestamp.from(Instant.parse(occurrenceTime))).executeUpdate();
        rejectAtOrderEntry();

        String csv = write("SAMPLE_REJECTIONS",
                List.of("ncAccessionNumber", "rejectionReason", "rejectionDate", "ncRecordSource"));
        assertEquals(csv, List.of("12345,Insufficient volume,2026-05-05,Rejected specimen"),
                csv.lines().skip(1).toList());
    }

    private void rejectAtOrderEntry() {
        var specimen = entityManager.find(SampleItem.class, "1");
        specimen.setRejected(true);
        specimen.setRejectReasonId("479201");
        entityManager.flush();
        entityManager
                .createNativeQuery("INSERT INTO clinlims.note (id, sys_user_id, reference_id, reference_table,"
                        + " note_type, subject, text, lastupdated) VALUES (99901, 1, 1, CAST(:table AS numeric), 'R',"
                        + " 'Sample', 'Insufficient volume', timestamp '2026-05-05 10:00:00')")
                .setParameter("table", SampleItemServiceImpl.getSampleItemTableReferenceId()).executeUpdate();
    }

    private String write(List<String> fieldIds) throws Exception {
        return write("NON_CONFORMANCE", fieldIds);
    }

    private String write(String reportType, List<String> fieldIds) throws Exception {
        var definition = catalog.definition(reportType);
        var available = catalog.variables(definition, "TABLE").stream()
                .collect(java.util.stream.Collectors.toMap(v -> v.id(), java.util.function.Function.identity()));
        var snapshot = new ExportSnapshot(definition, "TABLE", fieldIds.stream().map(available::get).toList(),
                new ExportFilter("2026-05-05", "2026-05-05", List.of("1"), List.of(), List.of()), "UTC", List.of());
        var output = new java.io.StringWriter();
        catalog.source(definition.source()).write(output, snapshot);
        return output.toString();
    }

    private NcEvent event(String happened, String recorded) {
        var event = new NcEvent();
        event.setDateOfEvent(happened == null ? null : Date.valueOf(happened));
        event.setReportDate(recorded == null ? null : Date.valueOf(recorded));
        event.setReportingUnitId(1);
        event.setName("Synthetic reporting date fixture");
        entityManager.persist(event);
        return event;
    }

    private ExportSnapshot request(String from, String to) {
        return request(from, to, null);
    }

    private ExportSnapshot request(String from, String to, String locale) {
        var definition = new ReportSourceConfig("NON_CONFORMANCE", 1, "Non-Conformance", "NON_CONFORMANCE",
                "eventOrRecordedDate", List.of("TABLE"), List.of("ncOccurrenceId"), List.of(), List.of("labSectionIds"),
                Map.of("TABLE", List.of()));
        return new ExportSnapshot(definition, "TABLE", List.of(),
                new ExportFilter(from, to, List.of("1"), List.of(), List.of()), "UTC", List.of(), locale);
    }
}
