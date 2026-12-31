package org.openelisglobal.microbiology.service;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import org.hl7.fhir.r4.model.CodeableConcept;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.DateTimeType;
import org.hl7.fhir.r4.model.Observation;
import org.hl7.fhir.r4.model.Observation.ObservationStatus;
import org.hl7.fhir.r4.model.Quantity;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.StringType;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.dataexchange.fhir.FhirConfig;
import org.openelisglobal.microbiology.dao.MicroAntibioticDAO;
import org.openelisglobal.microbiology.dao.MicroAstRunDAO;
import org.openelisglobal.microbiology.dao.MicroBreakpointStandardDAO;
import org.openelisglobal.microbiology.dao.MicroIsolateDAO;
import org.openelisglobal.microbiology.dao.MicroOrganismDAO;
import org.openelisglobal.microbiology.valueholder.MicroAntibiotic;
import org.openelisglobal.microbiology.valueholder.MicroAstReading;
import org.openelisglobal.microbiology.valueholder.MicroIsolate;
import org.openelisglobal.microbiology.valueholder.MicroIsolateIdentificationEvent;
import org.openelisglobal.microbiology.valueholder.MicroOrganism;
import org.openelisglobal.organization.service.OrganizationService;
import org.openelisglobal.samplehuman.service.SampleHumanService;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.openelisglobal.systemuser.service.SystemUserService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MicroShippedIsolateFhirService {

    private static final String LOINC = "http://loinc.org";
    private static final String INTERPRETATION = "http://terminology.hl7.org/CodeSystem/v3-ObservationInterpretation";
    private final MicroIsolateDAO isolates;
    private final MicroOrganismDAO organisms;
    private final MicroAntibioticDAO antibiotics;
    private final MicroBreakpointStandardDAO standards;
    private final MicroAstReportChoiceService choices;
    private final MicroAstRunDAO runs;
    private final SystemUserService users;
    private final OrganizationService organizations;
    private final SampleHumanService sampleHumans;
    private final FhirConfig fhirConfig;

    public MicroShippedIsolateFhirService(MicroIsolateDAO isolates, MicroOrganismDAO organisms,
            MicroAntibioticDAO antibiotics, MicroBreakpointStandardDAO standards, MicroAstReportChoiceService choices,
            MicroAstRunDAO runs, SystemUserService users, OrganizationService organizations,
            SampleHumanService sampleHumans, FhirConfig fhirConfig) {
        this.isolates = isolates;
        this.organisms = organisms;
        this.antibiotics = antibiotics;
        this.standards = standards;
        this.choices = choices;
        this.runs = runs;
        this.users = users;
        this.organizations = organizations;
        this.sampleHumans = sampleHumans;
        this.fhirConfig = fhirConfig;
    }

    public String standardExtension() {
        return fhirConfig.getOeFhirSystem() + "/StructureDefinition/breakpoint-standard";
    }

    @Transactional(readOnly = true)
    public List<Observation> observations(SampleItem item) {
        var isolate = isolates.getAllMatching("sampleItemId", item.getId()).stream()
                .filter(i -> i.getCancelledAt() == null).findFirst().orElse(null);
        if (isolate == null)
            return List.of();
        var specimen = new Reference("Specimen/" + item.getFhirUuidAsString());
        List<Observation> observations = new ArrayList<>();
        if (isolate.getOrganismId() != null)
            organisms.get(isolate.getOrganismId()).ifPresent(o -> observations.add(organism(isolate, o, specimen)));
        choices.reportedOrLatest(isolate.getId()).values().stream()
                .map(reading -> antibiotics.get(reading.getAntibioticId())
                        .map(antibiotic -> agent(reading, antibiotic, specimen)).orElse(null))
                .filter(o -> o != null).sorted(Comparator.comparing(o -> o.getCode().getText()))
                .forEach(observations::add);
        var patient = sampleHumans.getPatientForSample(item.getSample());
        if (patient != null)
            observations.forEach(o -> o.setSubject(new Reference("Patient/" + patient.getFhirUuidAsString())));
        return observations;
    }

    private Observation organism(MicroIsolate isolate, MicroOrganism organism, Reference specimen) {
        var observation = base("organism:" + isolate.getId(), specimen, isolate.getIdentificationLabId());
        observation.setStatus("CONFIRMED".equals(isolate.getIdentificationStatus()) ? ObservationStatus.FINAL
                : ObservationStatus.PRELIMINARY);
        observation.setCode(
                new CodeableConcept(new Coding(LOINC, "11475-1", "Microorganism identified in Specimen by Culture")));
        observation.setValue(concept("whonet_organism", organism.getWhonetCode(), organism.getDisplayName()));
        if (isolate.getIdentifiedAt() != null)
            observation.setEffective(new DateTimeType(isolate.getIdentifiedAt()));
        if (isolate.getIdentificationMethod() != null)
            observation.setMethod(new CodeableConcept().setText(isolate.getIdentificationMethod()));
        isolate.getIdentificationHistory().stream()
                .max(Comparator.comparingLong(MicroIsolateIdentificationEvent::getEventSequence))
                .ifPresent(event -> performer(observation, event.getChangedBy()));
        return observation;
    }

    private Observation agent(MicroAstReading reading, MicroAntibiotic antibiotic, Reference specimen) {
        var run = runs.get(reading.getAstRunId()).orElseThrow();
        var observation = base("ast:" + run.getIsolateId() + ":" + antibiotic.getId(), specimen,
                run.getPerformingLabId());
        observation.setStatus(
                "REVIEWED".equals(run.getStatus()) ? ObservationStatus.FINAL : ObservationStatus.PRELIMINARY);
        observation.setCode(concept("whonet_antibiotic", antibiotic.getWhonetCode(), antibiotic.getDisplayName()));
        observation.setEffective(new DateTimeType(reading.getCreatedAt()));
        if (reading.getRawValue() != null)
            observation.setValue(new Quantity().setValue(reading.getRawValue()).setUnit(reading.getUnits()));
        var interpretation = code(
                reading.getOverrideInterpretation() == null || reading.getOverrideInterpretation().isBlank()
                        ? reading.getInterpretation()
                        : reading.getOverrideInterpretation());
        if (interpretation != null)
            observation.addInterpretation(new CodeableConcept(new Coding(INTERPRETATION, interpretation, null)));
        if (reading.getMethod() != null)
            observation.setMethod(new CodeableConcept().setText(reading.getMethod()));
        if (run.getBreakpointStandardId() != null)
            standards.get(run.getBreakpointStandardId())
                    .ifPresent(standard -> observation.addExtension(standardExtension(),
                            new StringType(standard.getAuthority() + " " + standard.getVersion())));
        performer(observation, reading.getCreatedBy());
        return observation;
    }

    private Observation base(String key, Reference specimen, String labId) {
        var observation = new Observation();
        observation.setId(UUID.nameUUIDFromBytes(("microbiology:" + key).getBytes(StandardCharsets.UTF_8)).toString());
        observation.setSpecimen(specimen);
        var lab = labId == null ? null : organizations.getOrganizationById(labId);
        String site = labId == null ? ConfigurationProperties.getInstance().getPropertyValue(Property.SiteName)
                : lab == null ? labId : lab.getOrganizationName();
        if (site != null && !site.isBlank())
            observation.addPerformer().setDisplay(site);
        return observation;
    }

    private void performer(Observation observation, String userId) {
        var name = MicrobiologyUserDisplayResolver.resolve(users, userId, new HashMap<>());
        if (name != null)
            observation.addPerformer().setDisplay(name);
    }

    private CodeableConcept concept(String system, String code, String display) {
        var concept = new CodeableConcept().setText(display);
        if (code != null && !code.isBlank())
            concept.addCoding(new Coding(fhirConfig.getOeFhirSystem() + "/" + system, code, display));
        return concept;
    }

    private static String code(String interpretation) {
        if (interpretation == null)
            return null;
        return switch (interpretation) {
        case "SUSCEPTIBLE" -> "S";
        case "SUSCEPTIBLE_DOSE_DEPENDENT" -> "SDD";
        case "INTERMEDIATE" -> "I";
        case "RESISTANT" -> "R";
        default -> null;
        };
    }
}
