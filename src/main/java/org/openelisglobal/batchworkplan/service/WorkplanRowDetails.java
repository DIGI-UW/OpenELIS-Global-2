package org.openelisglobal.batchworkplan.service;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.apache.commons.lang3.StringUtils;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.batchworkplan.dao.BatchWorkplanDAO;
import org.openelisglobal.common.formfields.FormFields;
import org.openelisglobal.common.formfields.FormFields.Field;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.QAService;
import org.openelisglobal.common.services.QAService.QAObservationType;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.common.services.StatusService.OrderStatus;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.common.util.IsoDateNormalizer;
import org.openelisglobal.observationhistory.service.ObservationHistoryService;
import org.openelisglobal.observationhistory.service.ObservationHistoryServiceImpl.ObservationType;
import org.openelisglobal.patient.service.PatientService;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.samplehuman.service.SampleHumanService;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.openelisglobal.sampleqaevent.service.SampleQaEventService;
import org.openelisglobal.sampleqaevent.valueholder.SampleQaEvent;
import org.springframework.stereotype.Component;

/**
 * What a workplan row shows beside the test (OGC-1807): whether the test is
 * nonconforming, by the same rule the Results and legacy Workplan pages use,
 * and the subject number and next visit date a printed workplan carries when
 * the Workplan print settings ask for them, the date in the site's date format
 * (it is stored as an ISO date). Worked out for a whole page of rows at once:
 * the nonconformity rule runs only on rows whose sample has a QA event or whose
 * specimen is on a nonconformity event, and the subject number and next visit
 * date are read once per sample, only while their setting is on. A row of an
 * EQA order carries the EQA badge and priority, read in one query per page.
 */
@Component
public class WorkplanRowDetails {

    private final BatchWorkplanDAO batchWorkplanDAO;
    private final IStatusService statusService;
    private final PatientService patientService;
    private final SampleHumanService sampleHumanService;
    private final ObservationHistoryService observationHistoryService;
    private final SampleQaEventService sampleQaEventService;

    public WorkplanRowDetails(BatchWorkplanDAO batchWorkplanDAO, IStatusService statusService,
            PatientService patientService, SampleHumanService sampleHumanService,
            ObservationHistoryService observationHistoryService, SampleQaEventService sampleQaEventService) {
        this.batchWorkplanDAO = batchWorkplanDAO;
        this.statusService = statusService;
        this.patientService = patientService;
        this.sampleHumanService = sampleHumanService;
        this.observationHistoryService = observationHistoryService;
        this.sampleQaEventService = sampleQaEventService;
    }

    /**
     * One row's details. Blank text stands for a value not asked for or not set.
     * {@code eqaSample} marks a row of an EQA order, with its EQA priority, for the
     * badge the legacy Workplan pages showed.
     */
    public record Details(boolean nonconforming, String subjectNumber, String nextVisitDate, boolean eqaSample,
            String eqaPriority) {
        static final Details NONE = new Details(false, null, null, false, null);
    }

    /** The details of each analysis, keyed by analysis id. */
    public Map<String, Details> of(Collection<Analysis> analyses) {
        Map<String, Details> details = new HashMap<>();
        if (analyses == null || analyses.isEmpty()) {
            return details;
        }
        Map<String, Sample> samples = analyses.stream().map(WorkplanRowDetails::sampleOf).filter(Objects::nonNull)
                .collect(Collectors.toMap(Sample::getId, sample -> sample, (first, second) -> first));
        Set<String> withQaEvents = batchWorkplanDAO.getSampleIdsWithQaEvents(samples.keySet());
        Set<String> withNce = batchWorkplanDAO.getSampleItemIdsWithNce(analyses.stream().map(Analysis::getSampleItem)
                .filter(Objects::nonNull).map(SampleItem::getId).collect(Collectors.toSet()));
        boolean bySection = FormFields.getInstance().useField(Field.QaEventsBySection);
        Map<String, List<SampleQaEvent>> sectionEvents = new HashMap<>();
        Map<String, String> eqaPriorities = batchWorkplanDAO.getEqaPrioritiesBySampleIds(samples.keySet());
        Map<String, String> subjectNumbers = settingOn(Property.SUBJECT_ON_WORKPLAN)
                ? perSample(samples, this::subjectNumber)
                : Map.of();
        Map<String, String> nextVisits = settingOn(
                Property.NEXT_VISIT_DATE_ON_WORKPLAN)
                        ? perSample(samples,
                                sample -> IsoDateNormalizer.toDisplayFormat(observationHistoryService
                                        .getRawValueForSample(ObservationType.NEXT_VISIT_DATE, sample.getId())))
                        : Map.of();
        for (Analysis analysis : analyses) {
            Sample sample = sampleOf(analysis);
            if (sample == null) {
                details.put(analysis.getId(), Details.NONE);
                continue;
            }
            boolean nonconforming = byDeprecatedStatus(sample, analysis);
            if (!nonconforming
                    && (withQaEvents.contains(sample.getId()) || withNce.contains(analysis.getSampleItem().getId()))) {
                nonconforming = QAService.isAnalysisParentNonConforming(analysis);
            }
            if (!nonconforming && bySection && withQaEvents.contains(sample.getId())) {
                nonconforming = qaEventForSection(analysis, sectionEvents.computeIfAbsent(sample.getId(),
                        id -> sampleQaEventService.getSampleQaEventsBySample(sample)));
            }
            boolean eqa = eqaPriorities.containsKey(sample.getId());
            details.put(analysis.getId(),
                    new Details(nonconforming, subjectNumbers.get(sample.getId()), nextVisits.get(sample.getId()), eqa,
                            eqa ? StringUtils.trimToNull(eqaPriorities.get(sample.getId())) : null));
        }
        return details;
    }

    private static Sample sampleOf(Analysis analysis) {
        return analysis.getSampleItem() == null ? null : analysis.getSampleItem().getSample();
    }

    private boolean byDeprecatedStatus(Sample sample, Analysis analysis) {
        return statusService.matches(analysis.getStatusId(), AnalysisStatus.NonConforming_depricated)
                || (sample.getStatusId() != null && sample.getStatusId()
                        .equals(statusService.getStatusID(OrderStatus.NonConforming_depricated)));
    }

    /**
     * A QA event recorded against the analysis's lab unit, for sites that group
     * nonconformities by unit, as the legacy Workplan pages did.
     */
    private static boolean qaEventForSection(Analysis analysis, List<SampleQaEvent> events) {
        if (analysis.getTestSection() == null || events == null) {
            return false;
        }
        for (SampleQaEvent event : events) {
            String section = new QAService(event).getObservationValue(QAObservationType.SECTION);
            if (StringUtils.isNotBlank(section) && section.equals(analysis.getTestSection().getNameKey())) {
                return true;
            }
        }
        return false;
    }

    private String subjectNumber(Sample sample) {
        return patientService.getSubjectNumber(sampleHumanService.getPatientForSample(sample));
    }

    private static Map<String, String> perSample(Map<String, Sample> samples, Function<Sample, String> read) {
        Map<String, String> values = new HashMap<>();
        samples.forEach((id, sample) -> {
            String value = read.apply(sample);
            if (StringUtils.isNotBlank(value)) {
                values.put(id, value);
            }
        });
        return values;
    }

    private static boolean settingOn(Property property) {
        return ConfigurationProperties.getInstance().isPropertyValueEqual(property, "true");
    }
}
