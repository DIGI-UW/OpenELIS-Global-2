package org.openelisglobal.microbiology.service;

import java.util.Comparator;
import org.openelisglobal.microbiology.dao.MicroAntibioticDAO;
import org.openelisglobal.microbiology.dao.MicroIsolateDAO;
import org.openelisglobal.microbiology.dao.MicroOrganismDAO;
import org.openelisglobal.microbiology.dao.MicroReferringAstResultDAO;
import org.openelisglobal.microbiology.form.MicroReferringResultForm;
import org.openelisglobal.microbiology.valueholder.MicroAntibiotic;
import org.openelisglobal.microbiology.valueholder.MicroOrganism;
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
