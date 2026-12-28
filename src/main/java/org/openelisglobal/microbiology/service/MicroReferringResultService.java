package org.openelisglobal.microbiology.service;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import org.openelisglobal.common.util.IdValuePair;
import org.openelisglobal.microbiology.dao.MicroAntibioticDAO;
import org.openelisglobal.microbiology.dao.MicroIsolateDAO;
import org.openelisglobal.microbiology.dao.MicroOrganismDAO;
import org.openelisglobal.microbiology.dao.MicroReferringAstResultDAO;
import org.openelisglobal.microbiology.form.MicroIsolateWorkspaceRequestForm;
import org.openelisglobal.microbiology.form.MicroReferringResultForm;
import org.openelisglobal.microbiology.valueholder.MicroAntibiotic;
import org.openelisglobal.microbiology.valueholder.MicroIsolate;
import org.openelisglobal.microbiology.valueholder.MicroOrganism;
import org.openelisglobal.microbiology.valueholder.MicroReferringAstResult;
import org.openelisglobal.organization.service.OrganizationService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class MicroReferringResultService {
    private final MicroIsolateDAO isolates;
    private final MicroReferringAstResultDAO results;
    private final MicroOrganismDAO organisms;
    private final MicroAntibioticDAO antibiotics;
    private final OrganizationService organizations;

    public MicroReferringResultService(MicroIsolateDAO isolates, MicroReferringAstResultDAO results,
            MicroOrganismDAO organisms, MicroAntibioticDAO antibiotics, OrganizationService organizations) {
        this.isolates = isolates;
        this.results = results;
        this.organisms = organisms;
        this.antibiotics = antibiotics;
        this.organizations = organizations;
    }

    private static final List<String> METHODS = List.of("DISK", "MIC");
    private static final List<String> INTERPRETATIONS = List.of("SUSCEPTIBLE", "SUSCEPTIBLE_DOSE_DEPENDENT",
            "INTERMEDIATE", "RESISTANT");

    public List<IdValuePair> agentOptions() {
        return antibiotics.getActiveAntibiotics().stream().map(a -> new IdValuePair(a.getId(), a.getDisplayName()))
                .sorted(Comparator.comparing(IdValuePair::getValue)).toList();
    }

    @Transactional
    public int save(MicroIsolate isolate, List<MicroIsolateWorkspaceRequestForm.ReferringAst> rows, String actor) {
        var seen = new HashSet<String>();
        for (var row : rows == null ? List.<MicroIsolateWorkspaceRequestForm.ReferringAst>of() : rows) {
            if (row == null || row.antibioticId() == null || !seen.add(row.antibioticId())
                    || antibiotics.get(row.antibioticId()).isEmpty()
                    || row.method() != null && !METHODS.contains(row.method()) || row.interpretation() == null
                    || !INTERPRETATIONS.contains(row.interpretation()) || !validValue(row.rawValue())
                    || row.standard() != null && row.standard().length() > 100)
                throw new IllegalArgumentException("MICROBIOLOGY_ISOLATE_REFERRING_AST");
        }
        var existing = results.getAllMatching("isolateId", isolate.getId());
        for (var result : existing)
            if (!seen.contains(result.getAntibioticId()))
                results.delete(result);
        var now = new Timestamp(System.currentTimeMillis());
        for (var row : rows == null ? List.<MicroIsolateWorkspaceRequestForm.ReferringAst>of() : rows) {
            var result = existing.stream().filter(r -> r.getAntibioticId().equals(row.antibioticId())).findFirst()
                    .orElseGet(MicroReferringAstResult::new);
            boolean created = result.getEnteredAt() == null;
            String standard = row.standard() == null || row.standard().isBlank() ? null : row.standard().trim();
            if (!created && Objects.equals(result.getMethod(), row.method())
                    && Objects.equals(result.getInterpretation(), row.interpretation())
                    && Objects.equals(result.getStandard(), standard)
                    && (result.getRawValue() == null ? row.rawValue() == null
                            : row.rawValue() != null && result.getRawValue().compareTo(row.rawValue()) == 0))
                continue;
            result.setIsolateId(isolate.getId());
            result.setAntibioticId(row.antibioticId());
            result.setMethod(row.method());
            result.setRawValue(row.rawValue());
            result.setInterpretation(row.interpretation());
            result.setStandard(standard);
            result.setEnteredBy(actor);
            result.setEnteredAt(now);
            result.setSysUserId(actor);
            if (created)
                results.insert(result);
            else
                results.update(result);
        }
        return seen.size();
    }

    private static boolean validValue(BigDecimal value) {
        return value == null || value.signum() >= 0 && value.stripTrailingZeros().scale() <= 4
                && value.precision() - value.scale() <= 8;
    }

    public MicroReferringResultForm get(String isolateId) {
        var isolate = isolates.get(isolateId).orElseThrow(() -> new IllegalArgumentException("Isolate not found"));
        var lab = isolate.getReceivedFromOrganizationId() == null ? null
                : organizations.get(isolate.getReceivedFromOrganizationId());
        var agents = results.getAllMatching("isolateId", isolateId).stream()
                .map(r -> new MicroReferringResultForm.Agent(r.getAntibioticId(),
                        antibiotics.get(r.getAntibioticId()).map(MicroAntibiotic::getDisplayName)
                                .orElse(r.getAntibioticId()),
                        r.getMethod(), r.getRawValue(), r.getInterpretation(), r.getStandard()))
                .sorted(Comparator.comparing(MicroReferringResultForm.Agent::antibioticName)).toList();
        return new MicroReferringResultForm(isolateId, isolate.getReceivedFromOrganizationId(),
                lab == null ? null : lab.getOrganizationName(), isolate.getOriginalSpecimenTypeId(),
                isolate.getReportedOrganismId(),
                isolate.getReportedOrganismId() == null ? isolate.getReportedOrganismText()
                        : organisms.get(isolate.getReportedOrganismId()).map(MicroOrganism::getDisplayName)
                                .orElse(isolate.getReportedOrganismText()),
                isolate.getReportedIdentificationMethod(), isolate.getReportedPerformer(), agents);
    }
}
