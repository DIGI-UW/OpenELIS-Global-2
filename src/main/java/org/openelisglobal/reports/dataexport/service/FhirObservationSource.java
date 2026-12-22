package org.openelisglobal.reports.dataexport.service;

import ca.uhn.fhir.model.api.TemporalPrecisionEnum;
import ca.uhn.fhir.rest.client.api.IGenericClient;
import ca.uhn.fhir.rest.server.exceptions.BaseServerResponseException;
import java.io.IOException;
import java.io.Writer;
import java.time.ZoneId;
import java.util.Collections;
import java.util.Date;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.stream.Collectors;
import org.apache.commons.lang3.StringUtils;
import org.hl7.fhir.instance.model.api.IBaseBundle;
import org.hl7.fhir.r4.model.Annotation;
import org.hl7.fhir.r4.model.BooleanType;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.Bundle.BundleEntryComponent;
import org.hl7.fhir.r4.model.CodeableConcept;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.DateTimeType;
import org.hl7.fhir.r4.model.IntegerType;
import org.hl7.fhir.r4.model.Observation;
import org.hl7.fhir.r4.model.Quantity;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.StringType;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.dataexchange.fhir.FhirConfig;
import org.openelisglobal.dataexchange.fhir.FhirUtil;
import org.openelisglobal.reports.dataexport.form.ExportField;
import org.openelisglobal.reports.dataexport.form.ExportRecord;
import org.openelisglobal.reports.dataexport.form.ExportSnapshot;
import org.openelisglobal.reports.dataexport.form.ReportSourceConfig;
import org.openelisglobal.reports.dataexport.form.ReportingVariable;
import org.springframework.stereotype.Component;

/**
 * Custom Data Export source that streams FHIR R4 {@link Observation} resources
 * from the configured local HAPI FHIR store, scoped to the requester's
 * permitted lab sections via {@code Observation.category}.
 */
@Component
public class FhirObservationSource implements ReportingSource {

    private static final String ID = "FHIR_OBSERVATIONS";
    private static final String LOINC_SYSTEM = "http://loinc.org";
    private static final String TEST_SECTION_SUFFIX = "/test_section";
    private static final String DATE_BASIS_EFFECTIVE = "effective";
    private static final String DATE_BASIS_ISSUED = "issued";
    private static final int PAGE_SIZE = 200;

    private final FhirConfig fhirConfig;
    private final FhirUtil fhirUtil;
    private final ReportingCsvWriter csv;

    public FhirObservationSource(FhirConfig fhirConfig, FhirUtil fhirUtil, ReportingCsvWriter csv) {
        this.fhirConfig = fhirConfig;
        this.fhirUtil = fhirUtil;
        this.csv = csv;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public List<String> dateBases() {
        return List.of(DATE_BASIS_EFFECTIVE, DATE_BASIS_ISSUED);
    }

    @Override
    public List<ReportingVariable> catalog() {
        return List.of(field("observationId", "Observation ID", "text"), field("status", "Status", "text"),
                field("labSection", "Lab Section", "text"), field("loincCode", "LOINC Code", "text"),
                field("testName", "Test Name", "text"), field("resultValue", "Result Value", "text"),
                field("resultUnit", "Result Unit", "text"), field("interpretation", "Interpretation", "text"),
                field("effectiveDate", "Effective Date", "datetime"), field("issuedDate", "Issued Date", "datetime"),
                field("patientReference", "Patient Reference", "text"),
                field("specimenReference", "Specimen Reference", "text"), field("note", "Note", "text"));
    }

    private static ReportingVariable field(String id, String label, String type) {
        return new ReportingVariable(id, label, type, "fhirObservations", false, List.of("TABLE"));
    }

    @Override
    public void validateConfiguration(ReportSourceConfig configuration) {
        if (!dateBases().contains(configuration.dateAnchor()) || !configuration.layouts().equals(List.of("TABLE"))
                || !configuration.catalogs().isEmpty()
                || !List.of("labSectionIds", "dateBasis").containsAll(configuration.filters())) {
            throw new IllegalArgumentException("reporting.definition.unsupportedMapping");
        }
        if (!catalog().stream().map(ReportingVariable::id).collect(Collectors.toSet())
                .containsAll(configuration.attributes())) {
            throw new IllegalArgumentException("reporting.definition.attributesInvalid");
        }
    }

    @Override
    public long write(Writer output, ExportSnapshot request) throws IOException {
        if (StringUtils.isBlank(fhirConfig.getLocalFhirStorePath())) {
            throw new ReportingException(503, "reporting.job.fhirStoreUnavailable");
        }
        List<ExportField> fields = request.variables().stream().map(ReportingVariable::exportField).toList();
        List<String> sectionIds = request.filterSpec().labSectionIds() == null ? List.of()
                : request.filterSpec().labSectionIds().stream().filter(StringUtils::isNotBlank).toList();
        if (sectionIds.isEmpty()) {
            return csv.write(output, ReportingCsvWriter.Layout.TABLE, fields, Collections.emptyIterator());
        }

        ZoneId zone = ZoneId.of(request.timezone());
        ExportDateRange range = ExportDateRange.of(request.filterSpec().dateFrom(), request.filterSpec().dateTo(), zone,
                Integer.MAX_VALUE);
        boolean requireIssued = DATE_BASIS_ISSUED.equals(request.filterSpec().dateBasis());
        String sectionSystem = fhirConfig.getOeFhirSystem() + TEST_SECTION_SUFFIX;

        IGenericClient client;
        Bundle firstPage;
        try {
            client = fhirUtil.getLocalFhirClient();
            // Standard FHIR R4 has no Observation.issued search parameter, so
            // Observation.DATE bounds
            // the server-side query and ObservationRecordIterator enforces obs.getIssued()
            // bounds
            // when dateBasis is "issued".
            firstPage = client.search().forResource(Observation.class)
                    .where(Observation.DATE.afterOrEquals().second(range.start().toString()))
                    .and(Observation.DATE.before().second(range.endExclusive().toString()))
                    .and(Observation.CATEGORY.exactly().systemAndValues(sectionSystem, sectionIds)).count(PAGE_SIZE)
                    .returnBundle(Bundle.class).execute();
        } catch (BaseServerResponseException | IllegalArgumentException e) {
            LogEvent.logError(getClass().getSimpleName(), "write",
                    "FHIR store query failed for FHIR_OBSERVATIONS: " + e.getMessage());
            LogEvent.logError(e);
            throw new ReportingException(503, "reporting.job.fhirStoreUnavailable");
        }

        Iterator<ExportRecord> records = new ObservationRecordIterator(client, firstPage, sectionSystem, zone,
                requireIssued, range);
        return csv.write(output, ReportingCsvWriter.Layout.TABLE, fields, records);
    }

    private static ExportRecord toExportRecord(Observation obs, String sectionSystem, ZoneId zone) {
        String id = obs.getIdElement().getIdPart();
        String basedOnRef = firstNonBlankReference(obs.getBasedOn());
        String specimenRef = obs.hasSpecimen() ? obs.getSpecimen().getReference() : null;
        String subjectRef = obs.hasSubject() ? obs.getSubject().getReference() : null;
        String groupId = firstNonBlank(specimenRef, basedOnRef, subjectRef, id);

        Map<String, String> attributes = new LinkedHashMap<>();
        attributes.put("observationId", id);
        attributes.put("status", obs.hasStatus() && obs.getStatus() != null ? obs.getStatus().toCode() : "");
        attributes.put("labSection", resolveLabSection(obs, sectionSystem));
        attributes.put("loincCode", resolveLoincCode(obs));
        attributes.put("testName", obs.hasCode() ? codeableConceptLabel(obs.getCode()) : null);
        populateValueAndUnit(obs, attributes, zone);
        attributes.put("interpretation", joinCodeableConcepts(obs.getInterpretation()));
        attributes.put("effectiveDate", resolveEffectiveDate(obs, zone));
        attributes.put("issuedDate", obs.hasIssued() ? formatTimestamp(obs.getIssued(), zone) : null);
        attributes.put("patientReference", subjectRef);
        attributes.put("specimenReference", specimenRef);
        attributes.put("note", joinNotes(obs.getNote()));

        return new ExportRecord(id, groupId, basedOnRef, attributes, Map.of());
    }

    private static String resolveLabSection(Observation obs, String sectionSystem) {
        for (CodeableConcept category : obs.getCategory()) {
            for (Coding coding : category.getCoding()) {
                if (sectionSystem.equals(coding.getSystem())) {
                    return firstNonBlank(coding.getDisplay(), category.getText(), coding.getCode());
                }
            }
        }
        return null;
    }

    private static String resolveLoincCode(Observation obs) {
        if (!obs.hasCode()) {
            return null;
        }
        for (Coding coding : obs.getCode().getCoding()) {
            if (LOINC_SYSTEM.equals(coding.getSystem()) && StringUtils.isNotBlank(coding.getCode())) {
                return coding.getCode();
            }
        }
        return null;
    }

    private static void populateValueAndUnit(Observation obs, Map<String, String> attributes, ZoneId zone) {
        if (!obs.hasValue()) {
            if (obs.hasDataAbsentReason()) {
                attributes.put("resultValue", codeableConceptLabel(obs.getDataAbsentReason()));
            }
            return;
        }
        if (obs.getValue() instanceof Quantity quantity) {
            String comparator = quantity.hasComparator() && quantity.getComparator() != null
                    ? quantity.getComparator().toCode()
                    : "";
            String number = quantity.hasValue() ? quantity.getValue().toPlainString() : "";
            String formatted = number.isEmpty() ? "" : comparator + number;
            attributes.put("resultValue", formatted.isEmpty() ? null : formatted);
            attributes.put("resultUnit",
                    StringUtils.isNotBlank(quantity.getUnit()) ? quantity.getUnit() : quantity.getCode());
        } else if (obs.getValue() instanceof CodeableConcept concept) {
            attributes.put("resultValue", codeableConceptLabel(concept));
        } else if (obs.getValue() instanceof StringType stringType) {
            attributes.put("resultValue", stringType.getValue());
        } else if (obs.getValue() instanceof BooleanType booleanType) {
            attributes.put("resultValue", booleanType.hasValue() ? Boolean.toString(booleanType.booleanValue()) : null);
        } else if (obs.getValue() instanceof IntegerType integerType) {
            attributes.put("resultValue", integerType.hasValue() ? Integer.toString(integerType.getValue()) : null);
        } else if (obs.getValue() instanceof DateTimeType dateTimeType) {
            attributes.put("resultValue", dateTimeType.hasValue() ? formatTimestamp(dateTimeType.getValue(), zone)
                    : dateTimeType.getValueAsString());
        }
    }

    private static String resolveEffectiveDate(Observation obs, ZoneId zone) {
        if (obs.hasEffectiveDateTimeType()) {
            DateTimeType dt = obs.getEffectiveDateTimeType();
            TemporalPrecisionEnum precision = dt.getPrecision();
            if (precision == TemporalPrecisionEnum.YEAR || precision == TemporalPrecisionEnum.MONTH
                    || precision == TemporalPrecisionEnum.DAY) {
                return dt.getValueAsString();
            }
            if (dt.getValue() != null) {
                return formatTimestamp(dt.getValue(), zone);
            }
        }
        if (obs.hasEffectiveInstantType() && obs.getEffectiveInstantType().getValue() != null) {
            return formatTimestamp(obs.getEffectiveInstantType().getValue(), zone);
        }
        if (obs.hasEffectivePeriod() && obs.getEffectivePeriod().hasStart()) {
            return formatTimestamp(obs.getEffectivePeriod().getStart(), zone);
        }
        return null;
    }

    private static String formatTimestamp(Date value, ZoneId zone) {
        return value == null ? null : value.toInstant().atZone(zone).toOffsetDateTime().toString();
    }

    private static String codeableConceptLabel(CodeableConcept concept) {
        if (concept == null) {
            return null;
        }
        if (StringUtils.isNotBlank(concept.getText())) {
            return concept.getText();
        }
        for (Coding coding : concept.getCoding()) {
            String label = firstNonBlank(coding.getDisplay(), coding.getCode());
            if (label != null) {
                return label;
            }
        }
        return null;
    }

    private static String joinCodeableConcepts(List<CodeableConcept> concepts) {
        if (concepts == null || concepts.isEmpty()) {
            return null;
        }
        String joined = concepts.stream().map(FhirObservationSource::codeableConceptLabel)
                .filter(StringUtils::isNotBlank).collect(Collectors.joining("; "));
        return joined.isEmpty() ? null : joined;
    }

    private static String joinNotes(List<Annotation> notes) {
        if (notes == null || notes.isEmpty()) {
            return null;
        }
        String joined = notes.stream().filter(Objects::nonNull).map(Annotation::getText).filter(StringUtils::isNotBlank)
                .collect(Collectors.joining("; "));
        return joined.isEmpty() ? null : joined;
    }

    private static String firstNonBlankReference(List<Reference> references) {
        if (references == null) {
            return null;
        }
        for (Reference ref : references) {
            if (ref != null && StringUtils.isNotBlank(ref.getReference())) {
                return ref.getReference();
            }
        }
        return null;
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (StringUtils.isNotBlank(value)) {
                return value;
            }
        }
        return null;
    }

    private final class ObservationRecordIterator implements Iterator<ExportRecord> {

        private final IGenericClient client;
        private final String sectionSystem;
        private final ZoneId zone;
        private final boolean requireIssued;
        private final ExportDateRange range;
        private Bundle currentBundle;
        private Iterator<BundleEntryComponent> entryIterator;
        private ExportRecord nextRecord;

        private ObservationRecordIterator(IGenericClient client, Bundle firstPage, String sectionSystem, ZoneId zone,
                boolean requireIssued, ExportDateRange range) {
            this.client = client;
            this.currentBundle = firstPage;
            this.sectionSystem = sectionSystem;
            this.zone = zone;
            this.requireIssued = requireIssued;
            this.range = range;
            this.entryIterator = firstPage == null ? Collections.emptyIterator() : firstPage.getEntry().iterator();
        }

        @Override
        public boolean hasNext() {
            if (nextRecord == null) {
                nextRecord = advance();
            }
            return nextRecord != null;
        }

        @Override
        public ExportRecord next() {
            if (!hasNext()) {
                throw new NoSuchElementException();
            }
            ExportRecord current = nextRecord;
            nextRecord = null;
            return current;
        }

        private ExportRecord advance() {
            while (true) {
                while (entryIterator.hasNext()) {
                    BundleEntryComponent entry = entryIterator.next();
                    if (entry == null || !(entry.getResource() instanceof Observation obs)) {
                        continue;
                    }
                    if (StringUtils.isBlank(obs.getIdElement().getIdPart())) {
                        continue;
                    }
                    if (requireIssued) {
                        Date issued = obs.getIssued();
                        if (issued == null || issued.toInstant().isBefore(range.start())
                                || !issued.toInstant().isBefore(range.endExclusive())) {
                            continue;
                        }
                    }
                    return toExportRecord(obs, sectionSystem, zone);
                }
                Bundle.BundleLinkComponent nextLink = currentBundle == null ? null
                        : currentBundle.getLink(IBaseBundle.LINK_NEXT);
                if (nextLink == null || StringUtils.isBlank(nextLink.getUrl())) {
                    return null;
                }
                try {
                    currentBundle = client.loadPage().next(currentBundle).execute();
                } catch (BaseServerResponseException | IllegalArgumentException e) {
                    LogEvent.logError(FhirObservationSource.class.getSimpleName(), "advance",
                            "FHIR store pagination failed for FHIR_OBSERVATIONS: " + e.getMessage());
                    LogEvent.logError(e);
                    throw new ReportingException(503, "reporting.job.fhirStoreUnavailable");
                }
                entryIterator = currentBundle == null ? Collections.emptyIterator()
                        : currentBundle.getEntry().iterator();
            }
        }
    }
}
