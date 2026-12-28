package org.openelisglobal.microbiology.service;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.hl7.fhir.r4.model.CodeableConcept;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.Observation;
import org.hl7.fhir.r4.model.Observation.ObservationStatus;
import org.hl7.fhir.r4.model.Quantity;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.StringType;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.dataexchange.fhir.FhirConfig;
import org.openelisglobal.microbiology.dao.MicroAntibioticDAO;
import org.openelisglobal.microbiology.dao.MicroBreakpointStandardDAO;
import org.openelisglobal.microbiology.dao.MicroIsolateDAO;
import org.openelisglobal.microbiology.dao.MicroOrganismDAO;
import org.openelisglobal.microbiology.valueholder.MicroAntibiotic;
import org.openelisglobal.microbiology.valueholder.MicroAstReading;
import org.openelisglobal.microbiology.valueholder.MicroAstRun;
import org.openelisglobal.microbiology.valueholder.MicroIsolate;
import org.openelisglobal.microbiology.valueholder.MicroIsolateIdentificationEvent;
import org.openelisglobal.microbiology.valueholder.MicroOrganism;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.openelisglobal.systemuser.service.SystemUserService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MicroShippedIsolateFhirService {

    private static final String LOINC = "http://loinc.org";
    private static final String INTERPRETATION = "http://terminology.hl7.org/CodeSystem/v3-ObservationInterpretation";
    private static final Set<String> RETIRED_RUNS = Set.of("CANCELLED", "INVALIDATED");

    private record Latest(MicroAstRun run, MicroAstReading reading) {
    }

    private final MicroIsolateDAO isolates;
    private final MicroOrganismDAO organisms;
    private final MicroAntibioticDAO antibiotics;
    private final MicroBreakpointStandardDAO standards;
    private final MicroAstService ast;
    private final SystemUserService users;
    private final FhirConfig fhirConfig;

    public MicroShippedIsolateFhirService(MicroIsolateDAO isolates, MicroOrganismDAO organisms,
            MicroAntibioticDAO antibiotics, MicroBreakpointStandardDAO standards, MicroAstService ast,
            SystemUserService users, FhirConfig fhirConfig) {
        this.isolates = isolates;
        this.organisms = organisms;
        this.antibiotics = antibiotics;
        this.standards = standards;
        this.ast = ast;
        this.users = users;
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
        Map<String, Latest> latest = new HashMap<>();
        for (var run : ast.getRunsForIsolate(isolate.getId())) {
            if (RETIRED_RUNS.contains(run.getStatus()))
                continue;
            for (var reading : ast.latestReadings(run.getId())) {
                if (reading.getEnteredInErrorAt() == null)
                    latest.merge(reading.getAntibioticId(), new Latest(run, reading),
                            (a, b) -> b.reading().getCreatedAt().after(a.reading().getCreatedAt()) ? b : a);
            }
        }
        latest.values().stream()
                .map(l -> antibiotics.get(l.reading().getAntibioticId())
                        .map(antibiotic -> agent(l, antibiotic, specimen)).orElse(null))
                .filter(o -> o != null).sorted(Comparator.comparing(o -> o.getCode().getText()))
                .forEach(observations::add);
        return observations;
    }

    private Observation organism(MicroIsolate isolate, MicroOrganism organism, Reference specimen) {
        var observation = base("organism:" + isolate.getId(), specimen);
        observation.setStatus("CONFIRMED".equals(isolate.getIdentificationStatus()) ? ObservationStatus.FINAL
                : ObservationStatus.PRELIMINARY);
        observation.setCode(
                new CodeableConcept(new Coding(LOINC, "11475-1", "Microorganism identified in Specimen by Culture")));
        observation.setValue(new CodeableConcept(
                new Coding(system("whonet_organism"), organism.getWhonetCode(), organism.getDisplayName()))
                .setText(organism.getDisplayName()));
        if (isolate.getIdentificationMethod() != null)
            observation.setMethod(new CodeableConcept().setText(isolate.getIdentificationMethod()));
        isolate.getIdentificationHistory().stream()
                .max(Comparator.comparingLong(MicroIsolateIdentificationEvent::getEventSequence))
                .ifPresent(event -> performer(observation, event.getChangedBy()));
        return observation;
    }

    private Observation agent(Latest latest, MicroAntibiotic antibiotic, Reference specimen) {
        var reading = latest.reading();
        var observation = base("ast:" + reading.getId(), specimen);
        observation.setStatus(
                "REVIEWED".equals(latest.run().getStatus()) ? ObservationStatus.FINAL : ObservationStatus.PRELIMINARY);
        observation.setCode(new CodeableConcept(
                new Coding(system("whonet_antibiotic"), antibiotic.getWhonetCode(), antibiotic.getDisplayName()))
                .setText(antibiotic.getDisplayName()));
        if (reading.getRawValue() != null)
            observation.setValue(new Quantity().setValue(reading.getRawValue()).setUnit(reading.getUnits()));
        var interpretation = code(
                reading.getOverrideInterpretation() == null || reading.getOverrideInterpretation().isBlank()
                        ? reading.getInterpretation()
                        : reading.getOverrideInterpretation());
        if (interpretation != null)
            observation.addInterpretation(new CodeableConcept(new Coding(INTERPRETATION, interpretation, null)));
        observation.setMethod(new CodeableConcept().setText(reading.getMethod()));
        if (latest.run().getBreakpointStandardId() != null)
            standards.get(latest.run().getBreakpointStandardId())
                    .ifPresent(standard -> observation.addExtension(standardExtension(),
                            new StringType(standard.getAuthority() + " " + standard.getVersion())));
        performer(observation, reading.getCreatedBy());
        return observation;
    }

    private Observation base(String key, Reference specimen) {
        var observation = new Observation();
        observation.setId(UUID.nameUUIDFromBytes(("microbiology:" + key).getBytes(StandardCharsets.UTF_8)).toString());
        observation.setSpecimen(specimen);
        String site = ConfigurationProperties.getInstance().getPropertyValue(Property.SiteName);
        if (site != null && !site.isBlank())
            observation.addPerformer().setDisplay(site);
        return observation;
    }

    private void performer(Observation observation, String userId) {
        var name = MicrobiologyUserDisplayResolver.resolve(users, userId, new HashMap<>());
        if (name != null)
            observation.addPerformer().setDisplay(name);
    }

    private String system(String name) {
        return fhirConfig.getOeFhirSystem() + "/" + name;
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
