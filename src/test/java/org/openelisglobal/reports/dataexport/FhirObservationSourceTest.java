package org.openelisglobal.reports.dataexport;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.rest.client.api.IGenericClient;
import ca.uhn.fhir.rest.client.exceptions.FhirClientConnectionException;
import ca.uhn.fhir.rest.gclient.ICriterion;
import ca.uhn.fhir.rest.gclient.ICriterionInternal;
import ca.uhn.fhir.rest.gclient.IGetPage;
import ca.uhn.fhir.rest.gclient.IGetPageTyped;
import ca.uhn.fhir.rest.gclient.IQuery;
import ca.uhn.fhir.rest.gclient.IUntypedQuery;
import java.io.StringReader;
import java.io.StringWriter;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.hl7.fhir.instance.model.api.IBaseBundle;
import org.hl7.fhir.r4.model.Annotation;
import org.hl7.fhir.r4.model.BooleanType;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.Bundle.BundleLinkComponent;
import org.hl7.fhir.r4.model.CodeableConcept;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.DateTimeType;
import org.hl7.fhir.r4.model.InstantType;
import org.hl7.fhir.r4.model.IntegerType;
import org.hl7.fhir.r4.model.Observation;
import org.hl7.fhir.r4.model.Observation.ObservationStatus;
import org.hl7.fhir.r4.model.OperationOutcome;
import org.hl7.fhir.r4.model.Period;
import org.hl7.fhir.r4.model.Quantity;
import org.hl7.fhir.r4.model.Quantity.QuantityComparator;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.StringType;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.dataexchange.fhir.FhirConfig;
import org.openelisglobal.dataexchange.fhir.FhirUtil;
import org.openelisglobal.reports.dataexport.form.ExportFilter;
import org.openelisglobal.reports.dataexport.form.ExportRecord;
import org.openelisglobal.reports.dataexport.form.ExportSnapshot;
import org.openelisglobal.reports.dataexport.form.ReportSourceConfig;
import org.openelisglobal.reports.dataexport.form.ReportingVariable;
import org.openelisglobal.reports.dataexport.service.FhirObservationSource;
import org.openelisglobal.reports.dataexport.service.ReportSourceConfigCodec;
import org.openelisglobal.reports.dataexport.service.ReportingCsvWriter;
import org.openelisglobal.reports.dataexport.service.ReportingException;
import org.springframework.core.io.ClassPathResource;

public class FhirObservationSourceTest {

    private static final String OE_SYSTEM = "https://lab.example.org/fhir";
    private static final String SECTION_SYSTEM = OE_SYSTEM + "/test_section";
    private static final FhirContext FHIR_R4 = FhirContext.forR4();

    private FhirConfig fhirConfig;
    private FhirUtil fhirUtil;
    private ReportingCsvWriter csvWriter;
    private FhirObservationSource source;
    private IGenericClient client;
    private IQuery<Bundle> typedQuery;
    private List<ICriterion<?>> capturedCriteria;

    @SuppressWarnings("unchecked")
    @Before
    public void setUp() {
        fhirConfig = mock(FhirConfig.class);
        fhirUtil = mock(FhirUtil.class);
        csvWriter = new ReportingCsvWriter();
        source = new FhirObservationSource(fhirConfig, fhirUtil, csvWriter);

        when(fhirConfig.getLocalFhirStorePath()).thenReturn("https://fhir.openelis.org:8443/fhir/");
        when(fhirConfig.getOeFhirSystem()).thenReturn(OE_SYSTEM);

        client = mock(IGenericClient.class);
        when(fhirUtil.getLocalFhirClient()).thenReturn(client);

        IUntypedQuery<IBaseBundle> untypedQuery = mock(IUntypedQuery.class);
        IQuery<IBaseBundle> baseQuery = mock(IQuery.class);
        typedQuery = mock(IQuery.class);
        capturedCriteria = new ArrayList<>();

        when(client.search()).thenReturn(untypedQuery);
        when(untypedQuery.forResource(Observation.class)).thenReturn(baseQuery);
        when(baseQuery.where(any(ICriterion.class))).thenAnswer(inv -> {
            capturedCriteria.add(inv.getArgument(0));
            return baseQuery;
        });
        when(baseQuery.and(any(ICriterion.class))).thenAnswer(inv -> {
            capturedCriteria.add(inv.getArgument(0));
            return baseQuery;
        });
        when(baseQuery.count(anyInt())).thenReturn(baseQuery);
        when(baseQuery.returnBundle(Bundle.class)).thenReturn(typedQuery);
    }

    @Test
    public void singlePageExportMapsAllThirteenColumnsAndValueTypes() throws Exception {
        Observation qtyObs = new Observation();
        qtyObs.setId("obs-qty");
        qtyObs.setStatus(ObservationStatus.FINAL);
        qtyObs.addCategory(new CodeableConcept().addCoding(new Coding(SECTION_SYSTEM, "10", "Biochemistry"))
                .setText("Biochemistry"));
        qtyObs.setCode(new CodeableConcept()
                .addCoding(new Coding("http://loinc.org", "2345-7", "Glucose [Mass/volume] in Serum or Plasma"))
                .setText("Glucose"));
        qtyObs.setValue(new Quantity().setComparator(QuantityComparator.LESS_OR_EQUAL).setValue(new BigDecimal("5.40"))
                .setUnit("mmol/L"));
        qtyObs.addInterpretation(new CodeableConcept().addCoding(new Coding().setCode("N").setDisplay("Normal")));
        qtyObs.setEffective(new DateTimeType(Date.from(Instant.parse("2026-05-05T14:30:00Z"))));
        qtyObs.setIssued(Date.from(Instant.parse("2026-05-05T15:00:00Z")));
        qtyObs.setSubject(new Reference("Patient/pat-1"));
        qtyObs.setSpecimen(new Reference("Specimen/spec-1"));
        qtyObs.addBasedOn(new Reference("ServiceRequest/sr-1"));
        qtyObs.addNote(new Annotation().setText("Fasting specimen"));
        qtyObs.addNote(new Annotation().setText("Verified"));

        Observation ccObs = new Observation();
        ccObs.setId("obs-cc");
        ccObs.setStatus(ObservationStatus.PRELIMINARY);
        ccObs.addCategory(new CodeableConcept().addCoding(new Coding(SECTION_SYSTEM, "12", null)));
        ccObs.setCode(new CodeableConcept().addCoding(new Coding("http://snomed.info/sct", "10828004", "Positive"))
                .addCoding(new Coding("http://loinc.org", "75622-1", "HIV-1 Ab")));
        ccObs.setValue(new CodeableConcept().addCoding(new Coding("http://snomed.info/sct", "260373001", "Detected")));
        ccObs.setEffective(new DateTimeType(Date.from(Instant.parse("2026-05-05T16:00:00Z"))));

        Observation strObs = new Observation();
        strObs.setId("obs-str");
        strObs.setStatus(ObservationStatus.FINAL);
        strObs.addCategory(
                new CodeableConcept().addCoding(new Coding(SECTION_SYSTEM, "15", null)).setText("Microbiology"));
        strObs.setCode(new CodeableConcept().setText("Gram Stain"));
        strObs.setValue(new StringType("Gram positive cocci"));
        strObs.setEffective(new DateTimeType("2026-12-01"));

        Observation instantObs = new Observation();
        instantObs.setId("obs-inst");
        instantObs.setStatus(ObservationStatus.FINAL);
        instantObs.addCategory(new CodeableConcept().addCoding(new Coding(SECTION_SYSTEM, "15", "Microbiology")));
        instantObs.setCode(new CodeableConcept().setText("Culture"));
        instantObs.setValue(new StringType("No growth"));
        instantObs.setEffective(new InstantType(Date.from(Instant.parse("2026-05-05T18:45:00Z"))));

        Bundle bundle = new Bundle();
        bundle.addEntry().setResource(qtyObs);
        bundle.addEntry().setResource(ccObs);
        bundle.addEntry().setResource(strObs);
        bundle.addEntry().setResource(instantObs);
        when(typedQuery.execute()).thenReturn(bundle);

        StringWriter output = new StringWriter();
        long rows = source.write(output, snapshot(allFields(), List.of("10", "12", "15"), null));

        assertEquals(4L, rows);
        List<CSVRecord> records = parseCsv(output.toString());
        assertEquals(4, records.size());

        CSVRecord r0 = records.get(0);
        assertEquals("obs-qty", r0.get("Observation ID"));
        assertEquals("final", r0.get("Status"));
        assertEquals("Biochemistry", r0.get("Lab Section"));
        assertEquals("2345-7", r0.get("LOINC Code"));
        assertEquals("Glucose", r0.get("Test Name"));
        assertEquals("<=5.40", r0.get("Result Value"));
        assertEquals("mmol/L", r0.get("Result Unit"));
        assertEquals("Normal", r0.get("Interpretation"));
        assertEquals("2026-05-05T10:30-04:00", r0.get("Effective Date"));
        assertEquals("2026-05-05T11:00-04:00", r0.get("Issued Date"));
        assertEquals("Patient/pat-1", r0.get("Patient Reference"));
        assertEquals("Specimen/spec-1", r0.get("Specimen Reference"));
        assertEquals("Fasting specimen; Verified", r0.get("Note"));

        CSVRecord r1 = records.get(1);
        assertEquals("12", r1.get("Lab Section"));
        assertEquals("75622-1", r1.get("LOINC Code"));
        assertEquals("Positive", r1.get("Test Name"));
        assertEquals("Detected", r1.get("Result Value"));

        CSVRecord r2 = records.get(2);
        assertEquals("Microbiology", r2.get("Lab Section"));
        assertEquals("", r2.get("LOINC Code"));
        assertEquals("Gram positive cocci", r2.get("Result Value"));
        assertEquals("2026-12-01", r2.get("Effective Date"));

        CSVRecord r3 = records.get(3);
        assertEquals("obs-inst", r3.get("Observation ID"));
        assertEquals("2026-05-05T14:45-04:00", r3.get("Effective Date"));
    }

    @SuppressWarnings("unchecked")
    @Test
    public void multiPagePaginationStreamsAcrossBundlesAndSkipsNonObservations() throws Exception {
        Observation obs1 = minimalObs("obs-1", "10", "Biochemistry");
        Observation obs2 = minimalObs("obs-2", "10", "Biochemistry");

        Bundle page1 = new Bundle();
        page1.addLink(new BundleLinkComponent().setRelation(IBaseBundle.LINK_NEXT)
                .setUrl("https://fhir.openelis.org/fhir?_getpages=abc&page=2"));
        page1.addEntry().setResource(new OperationOutcome());
        page1.addEntry().setResource(obs1);

        Bundle page2 = new Bundle();
        page2.addEntry().setResource(obs2);

        IGetPage getPage = mock(IGetPage.class);
        IGetPageTyped<Bundle> nextPageCall = mock(IGetPageTyped.class);
        when(typedQuery.execute()).thenReturn(page1);
        when(client.loadPage()).thenReturn(getPage);
        when(getPage.next(page1)).thenReturn(nextPageCall);
        when(nextPageCall.execute()).thenReturn(page2);

        StringWriter output = new StringWriter();
        long rows = source.write(output, snapshot(allFields(), List.of("10"), null));

        assertEquals(2L, rows);
        verify(client).loadPage();
        verify(getPage).next(page1);
        List<CSVRecord> records = parseCsv(output.toString());
        assertEquals(List.of("obs-1", "obs-2"), records.stream().map(r -> r.get("Observation ID")).toList());
    }

    @Test
    public void labSectionRbacUsesSingleOrCategoryParamAndEmptySectionsShortCircuits() throws Exception {
        when(typedQuery.execute()).thenReturn(new Bundle());

        StringWriter populatedOut = new StringWriter();
        assertEquals(0L, source.write(populatedOut, snapshot(allFields(), List.of("7", "9", "12"), null)));

        List<ICriterionInternal> categoryCriteria = criteriaFor("category");
        assertEquals(1, categoryCriteria.size());
        assertEquals(SECTION_SYSTEM + "|7," + SECTION_SYSTEM + "|9," + SECTION_SYSTEM + "|12",
                categoryCriteria.get(0).getParameterValue(FHIR_R4));

        IGenericClient freshClient = mock(IGenericClient.class);
        when(fhirUtil.getLocalFhirClient()).thenReturn(freshClient);
        StringWriter emptyOut = new StringWriter();
        long rows = source.write(emptyOut, snapshot(allFields(), List.of(), null));

        assertEquals(0L, rows);
        verify(freshClient, never()).search();
        assertTrue(emptyOut.toString().startsWith("\uFEFFObservation ID,Status,"));
        assertEquals(0, parseCsv(emptyOut.toString()).size());
    }

    @SuppressWarnings("unchecked")
    @Test
    public void dateBasisEffectiveAndIssuedSearchDateAndIssuedFiltersClientSideAcrossPages() throws Exception {
        Observation withIssued1 = minimalObs("obs-issued-1", "10", "Biochemistry");
        withIssued1.setIssued(Date.from(Instant.parse("2026-05-05T12:00:00Z")));
        Observation withoutIssued = minimalObs("obs-no-issued", "10", "Biochemistry");
        Observation issuedBeforeStart = minimalObs("obs-issued-before", "10", "Biochemistry");
        issuedBeforeStart.setIssued(Date.from(Instant.parse("2026-05-05T03:59:59Z")));
        Observation withIssued2 = minimalObs("obs-issued-2", "10", "Biochemistry");
        withIssued2.setIssued(Date.from(Instant.parse("2026-05-05T14:00:00Z")));
        Observation issuedAtEnd = minimalObs("obs-issued-at-end", "10", "Biochemistry");
        issuedAtEnd.setIssued(Date.from(Instant.parse("2026-05-06T04:00:00Z")));

        Bundle page1 = new Bundle();
        page1.addLink(new BundleLinkComponent().setRelation(IBaseBundle.LINK_NEXT).setUrl("https://next"));
        page1.addEntry().setResource(withIssued1);
        page1.addEntry().setResource(withoutIssued);
        page1.addEntry().setResource(issuedBeforeStart);

        Bundle page2 = new Bundle();
        page2.addEntry().setResource(withIssued2);
        page2.addEntry().setResource(issuedAtEnd);

        IGetPage getPage = mock(IGetPage.class);
        IGetPageTyped<Bundle> nextCall = mock(IGetPageTyped.class);
        when(typedQuery.execute()).thenReturn(page1);
        when(client.loadPage()).thenReturn(getPage);
        when(getPage.next(page1)).thenReturn(nextCall);
        when(nextCall.execute()).thenReturn(page2);

        StringWriter effectiveOut = new StringWriter();
        assertEquals(5L, source.write(effectiveOut, snapshot(allFields(), List.of("10"), "effective")));
        assertEquals(List.of("obs-issued-1", "obs-no-issued", "obs-issued-before", "obs-issued-2", "obs-issued-at-end"),
                parseCsv(effectiveOut.toString()).stream().map(r -> r.get("Observation ID")).toList());

        List<ICriterionInternal> dateCriteria = criteriaFor("date");
        assertEquals(2, dateCriteria.size());
        assertEquals("ge2026-05-05T04:00:00Z", dateCriteria.get(0).getParameterValue(FHIR_R4));
        assertEquals("lt2026-05-06T04:00:00Z", dateCriteria.get(1).getParameterValue(FHIR_R4));
        assertTrue(criteriaFor("issued").isEmpty());

        capturedCriteria.clear();
        StringWriter issuedOut = new StringWriter();
        assertEquals(2L, source.write(issuedOut, snapshot(allFields(), List.of("10"), "issued")));
        assertEquals(List.of("obs-issued-1", "obs-issued-2"),
                parseCsv(issuedOut.toString()).stream().map(r -> r.get("Observation ID")).toList());
        assertEquals(2, criteriaFor("date").size());
        assertTrue(criteriaFor("issued").isEmpty());
    }

    @Test
    public void blankLocalFhirStorePathThrowsReportingException503() {
        when(fhirConfig.getLocalFhirStorePath()).thenReturn("   ");
        ReportingException ex = assertThrows(ReportingException.class,
                () -> source.write(new StringWriter(), snapshot(allFields(), List.of("10"), null)));
        assertEquals(503, ex.status());
        assertEquals("reporting.job.fhirStoreUnavailable", ex.getMessage());
        verify(fhirUtil, never()).getLocalFhirClient();
    }

    @Test
    public void malformedLocalFhirStoreUriThrowsReportingException503() {
        when(fhirUtil.getLocalFhirClient())
                .thenThrow(new IllegalArgumentException("FHIR base URL must be an absolute HTTP(S) URL"));
        ReportingException ex = assertThrows(ReportingException.class,
                () -> source.write(new StringWriter(), snapshot(allFields(), List.of("10"), null)));
        assertEquals(503, ex.status());
        assertEquals("reporting.job.fhirStoreUnavailable", ex.getMessage());
    }

    @Test
    public void fhirConnectionErrorTranslatesToReportingException503() {
        when(typedQuery.execute()).thenThrow(new FhirClientConnectionException("connection refused"));
        ReportingException ex = assertThrows(ReportingException.class,
                () -> source.write(new StringWriter(), snapshot(allFields(), List.of("10"), null)));
        assertEquals(503, ex.status());
        assertEquals("reporting.job.fhirStoreUnavailable", ex.getMessage());
    }

    @SuppressWarnings("unchecked")
    @Test
    public void paginationErrorsTranslateTo503AndBlankNextLinkTerminatesWithoutLoadPage() throws Exception {
        Bundle blankNextPage = new Bundle();
        blankNextPage.addLink(new BundleLinkComponent().setRelation(IBaseBundle.LINK_NEXT).setUrl("   "));
        blankNextPage.addEntry().setResource(minimalObs("obs-only", "10", "Biochemistry"));
        when(typedQuery.execute()).thenReturn(blankNextPage);

        StringWriter out = new StringWriter();
        assertEquals(1L, source.write(out, snapshot(allFields(), List.of("10"), null)));
        assertEquals(List.of("obs-only"), parseCsv(out.toString()).stream().map(r -> r.get("Observation ID")).toList());
        verify(client, never()).loadPage();

        Bundle nextPage = new Bundle();
        nextPage.addLink(new BundleLinkComponent().setRelation(IBaseBundle.LINK_NEXT).setUrl("https://next"));
        nextPage.addEntry().setResource(minimalObs("obs-1", "10", "Biochemistry"));
        when(typedQuery.execute()).thenReturn(nextPage);

        IGetPage getPage = mock(IGetPage.class);
        IGetPageTyped<Bundle> nextCall = mock(IGetPageTyped.class);
        when(client.loadPage()).thenReturn(getPage);
        when(getPage.next(nextPage)).thenReturn(nextCall);
        when(nextCall.execute()).thenThrow(new FhirClientConnectionException("connection lost"));

        ReportingException connEx = assertThrows(ReportingException.class,
                () -> source.write(new StringWriter(), snapshot(allFields(), List.of("10"), null)));
        assertEquals(503, connEx.status());
        assertEquals("reporting.job.fhirStoreUnavailable", connEx.getMessage());

        doThrow(new IllegalArgumentException("invalid next link")).when(nextCall).execute();
        ReportingException argEx = assertThrows(ReportingException.class,
                () -> source.write(new StringWriter(), snapshot(allFields(), List.of("10"), null)));
        assertEquals(503, argEx.status());
        assertEquals("reporting.job.fhirStoreUnavailable", argEx.getMessage());
    }

    @Test
    public void mapsComparatorOnlyQuantityDataAbsentReasonAdditionalValueTypesAndEffectivePeriod() throws Exception {
        Observation comparatorOnlyObs = minimalObs("obs-comp-only", "10", "Biochemistry");
        comparatorOnlyObs.setValue(new Quantity().setComparator(QuantityComparator.LESS_THAN).setUnit("mg/L"));

        Observation absentObs = minimalObs("obs-absent", "10", "Biochemistry");
        absentObs.setDataAbsentReason(new CodeableConcept().addCoding(new Coding(
                "http://terminology.hl7.org/CodeSystem/data-absent-reason", "not-performed", "Not Performed")));

        Observation boolObs = minimalObs("obs-bool", "10", "Biochemistry");
        boolObs.setValue(new BooleanType(true));

        Observation intObs = minimalObs("obs-int", "10", "Biochemistry");
        intObs.setValue(new IntegerType(42));

        Observation dateTimeObs = minimalObs("obs-dt", "10", "Biochemistry");
        dateTimeObs.setValue(new DateTimeType(Date.from(Instant.parse("2026-05-05T17:15:00Z"))));
        dateTimeObs.setEffective(new Period().setStart(Date.from(Instant.parse("2026-05-05T08:00:00Z")))
                .setEnd(Date.from(Instant.parse("2026-05-05T09:00:00Z"))));

        Bundle bundle = new Bundle();
        bundle.addEntry().setResource(comparatorOnlyObs);
        bundle.addEntry().setResource(absentObs);
        bundle.addEntry().setResource(boolObs);
        bundle.addEntry().setResource(intObs);
        bundle.addEntry().setResource(dateTimeObs);
        when(typedQuery.execute()).thenReturn(bundle);

        StringWriter output = new StringWriter();
        assertEquals(5L, source.write(output, snapshot(allFields(), List.of("10"), null)));

        List<CSVRecord> records = parseCsv(output.toString());
        assertEquals("", records.get(0).get("Result Value"));
        assertEquals("mg/L", records.get(0).get("Result Unit"));
        assertEquals("Not Performed", records.get(1).get("Result Value"));
        assertEquals("true", records.get(2).get("Result Value"));
        assertEquals("42", records.get(3).get("Result Value"));
        assertEquals("2026-05-05T13:15-04:00", records.get(4).get("Result Value"));
        assertEquals("2026-05-05T04:00-04:00", records.get(4).get("Effective Date"));
    }

    @SuppressWarnings("unchecked")
    @Test
    public void groupIdFallbackChainProducesValidExportRecords() throws Exception {
        Observation withSpecimen = minimalObs("obs-spec", "10", "Bio");
        withSpecimen.setSpecimen(new Reference("Specimen/s1"));
        withSpecimen.addBasedOn(new Reference("ServiceRequest/sr1"));
        withSpecimen.setSubject(new Reference("Patient/p1"));

        Observation withBasedOn = minimalObs("obs-bo", "10", "Bio");
        withBasedOn.addBasedOn(new Reference("ServiceRequest/sr2"));
        withBasedOn.setSubject(new Reference("Patient/p2"));

        Observation withSubject = minimalObs("obs-subj", "10", "Bio");
        withSubject.setSubject(new Reference("Patient/p3"));

        Observation bareObs = minimalObs("obs-bare", "10", "Bio");

        Bundle bundle = new Bundle();
        bundle.addEntry().setResource(withSpecimen);
        bundle.addEntry().setResource(withBasedOn);
        bundle.addEntry().setResource(withSubject);
        bundle.addEntry().setResource(bareObs);
        when(typedQuery.execute()).thenReturn(bundle);

        ReportingCsvWriter spyCsv = spy(new ReportingCsvWriter());
        FhirObservationSource spiedSource = new FhirObservationSource(fhirConfig, fhirUtil, spyCsv);
        List<ExportRecord> emitted = new ArrayList<>();

        doAnswer(inv -> {
            Iterator<ExportRecord> it = inv.getArgument(3);
            List<ExportRecord> copy = new ArrayList<>();
            while (it.hasNext()) {
                ExportRecord rec = it.next();
                emitted.add(rec);
                copy.add(rec);
            }
            return csvWriter.write(inv.getArgument(0), inv.getArgument(1), inv.getArgument(2), copy.iterator());
        }).when(spyCsv).write(any(), eq(ReportingCsvWriter.Layout.TABLE), any(), any(Iterator.class));

        long rows = spiedSource.write(new StringWriter(), snapshot(allFields(), List.of("10"), null));
        assertEquals(4L, rows);
        assertEquals("Specimen/s1", emitted.get(0).groupId());
        assertEquals("ServiceRequest/sr1", emitted.get(0).eventId());
        assertEquals("ServiceRequest/sr2", emitted.get(1).groupId());
        assertEquals("ServiceRequest/sr2", emitted.get(1).eventId());
        assertEquals("Patient/p3", emitted.get(2).groupId());
        assertEquals(null, emitted.get(2).eventId());
        assertEquals("obs-bare", emitted.get(3).groupId());
        assertEquals(null, emitted.get(3).eventId());
    }

    @Test
    public void validateConfigurationAcceptsShippedJsonAndRejectsInvalidConfigurations() throws Exception {
        ReportSourceConfigCodec codec = new ReportSourceConfigCodec();
        ReportSourceConfig shipped;
        try (var input = new ClassPathResource("reporting/fhir-observations.json").getInputStream()) {
            shipped = codec.read(input, Set.of("FHIR_OBSERVATIONS"));
        }
        source.validateConfiguration(shipped);

        assertThrows(IllegalArgumentException.class,
                () -> source.validateConfiguration(new ReportSourceConfig("FHIR_OBSERVATIONS", 1, "FHIR Observations",
                        "FHIR_OBSERVATIONS", "collectionDate", List.of("TABLE"), shipped.attributes(), List.of(),
                        List.of("labSectionIds"), Map.of("TABLE", List.of()))));

        assertThrows(IllegalArgumentException.class,
                () -> source.validateConfiguration(new ReportSourceConfig("FHIR_OBSERVATIONS", 1, "FHIR Observations",
                        "FHIR_OBSERVATIONS", "effective", List.of("SPREADSHEET"), shipped.attributes(), List.of(),
                        List.of("labSectionIds"), Map.of("SPREADSHEET", List.of()))));

        assertThrows(IllegalArgumentException.class,
                () -> source.validateConfiguration(new ReportSourceConfig("FHIR_OBSERVATIONS", 1, "FHIR Observations",
                        "FHIR_OBSERVATIONS", "effective", List.of("TABLE"), List.of("unknownAttribute"), List.of(),
                        List.of("labSectionIds"), Map.of("TABLE", List.of()))));
    }

    private List<ICriterionInternal> criteriaFor(String paramName) {
        return capturedCriteria.stream().map(ICriterionInternal.class::cast)
                .filter(c -> paramName.equals(c.getParameterName())).toList();
    }

    private List<ReportingVariable> allFields() {
        return source.catalog();
    }

    private ExportSnapshot snapshot(List<ReportingVariable> fields, List<String> sections, String dateBasis) {
        ReportSourceConfig definition = new ReportSourceConfig("FHIR_OBSERVATIONS", 1, "FHIR Observations",
                "FHIR_OBSERVATIONS", "effective", List.of("TABLE"), fields.stream().map(ReportingVariable::id).toList(),
                List.of(), List.of("labSectionIds", "dateBasis"), Map.of("TABLE", List.of()));
        ExportFilter filter = new ExportFilter("2026-05-05", "2026-05-05", sections, List.of(), List.of(), dateBasis);
        return new ExportSnapshot(definition, "TABLE", fields, filter, "America/New_York", List.of());
    }

    private static Observation minimalObs(String id, String sectionId, String sectionName) {
        Observation obs = new Observation();
        obs.setId(id);
        obs.setStatus(ObservationStatus.FINAL);
        obs.addCategory(new CodeableConcept().addCoding(new Coding(SECTION_SYSTEM, sectionId, sectionName)));
        return obs;
    }

    private static List<CSVRecord> parseCsv(String csv) throws Exception {
        String withoutBom = csv.startsWith("\uFEFF") ? csv.substring(1) : csv;
        assertFalse(withoutBom.isEmpty());
        try (CSVParser parser = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).build()
                .parse(new StringReader(withoutBom))) {
            return parser.getRecords();
        }
    }
}
