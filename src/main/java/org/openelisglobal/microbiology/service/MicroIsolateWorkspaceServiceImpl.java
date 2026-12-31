package org.openelisglobal.microbiology.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.openelisglobal.common.constants.Constants;
import org.openelisglobal.common.util.IdValuePair;
import org.openelisglobal.method.valueholder.Method;
import org.openelisglobal.microbiology.dao.*;
import org.openelisglobal.microbiology.form.*;
import org.openelisglobal.microbiology.valueholder.*;
import org.openelisglobal.organization.service.OrganizationService;
import org.openelisglobal.referral.dao.ReferralDAO;
import org.openelisglobal.referral.service.*;
import org.openelisglobal.sampleitem.service.SampleItemService;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.openelisglobal.test.service.TestSectionService;
import org.openelisglobal.typeofsample.service.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional(readOnly = true)
public class MicroIsolateWorkspaceServiceImpl implements MicroIsolateWorkspaceService {
    private static final ObjectMapper JSON = new ObjectMapper();
    @org.springframework.beans.factory.annotation.Autowired
    private org.openelisglobal.systemuser.service.SystemUserService displayUsers;
    private final org.openelisglobal.method.service.MethodService methods;
    private final MicroCaseAmendmentDAO amendments;
    private final MicroCaseDAO cases;
    private final MicroIsolateDAO isolates;
    private final MicroCaseInoculationDAO cultures;
    private final MicroCaseActivityDAO activities;
    private final MicroOrganismDAO organisms;
    private final MicroCaseAnalysisDAO analyses;
    private final MicrobiologyCaseAccessService access;
    private final MicroIsolateService identification;
    private final SampleItemService sampleItems;
    private final TypeOfSampleService sampleTypes;
    private final TypeOfSampleTestService sampleTests;
    private final MicroCaseMembershipService membership;
    private final MicroCaseResultService results;
    private final ReferralDAO referrals;
    private final ReferralSetService referralSets;
    private final OrganizationService organizations;
    private final ReferralReasonService reasons;
    private final TestSectionService units;
    private final MicroCaseContextService caseContext;
    private final MicroReferringResultService referring;
    private final MicroReferralDiscrepancyService discrepancies;

    public MicroIsolateWorkspaceServiceImpl(org.openelisglobal.method.service.MethodService methods,
            MicroCaseAmendmentDAO amendments, MicroCaseDAO cases, MicroIsolateDAO isolates,
            MicroCaseInoculationDAO cultures, MicroCaseActivityDAO activities, MicroOrganismDAO organisms,
            MicroCaseAnalysisDAO analyses, MicrobiologyCaseAccessService access, MicroIsolateService identification,
            SampleItemService sampleItems, TypeOfSampleService sampleTypes, TypeOfSampleTestService sampleTests,
            MicroCaseMembershipService membership, MicroCaseResultService results, ReferralDAO referrals,
            ReferralSetService referralSets, OrganizationService organizations, ReferralReasonService reasons,
            TestSectionService units, MicroCaseContextService caseContext, MicroReferringResultService referring,
            MicroReferralDiscrepancyService discrepancies) {
        this.caseContext = caseContext;
        this.referring = referring;
        this.methods = methods;
        this.amendments = amendments;
        this.cases = cases;
        this.isolates = isolates;
        this.cultures = cultures;
        this.activities = activities;
        this.organisms = organisms;
        this.analyses = analyses;
        this.access = access;
        this.identification = identification;
        this.sampleItems = sampleItems;
        this.sampleTypes = sampleTypes;
        this.sampleTests = sampleTests;
        this.membership = membership;
        this.results = results;
        this.referrals = referrals;
        this.referralSets = referralSets;
        this.organizations = organizations;
        this.reasons = reasons;
        this.units = units;
        this.discrepancies = discrepancies;
    }

    @Override
    public MicroIsolateWorkspaceForm get(String caseId, String actor) {
        if (actor == null || actor.isBlank())
            throw new AccessDeniedException("Authenticated system user required");
        var c = requireCase(caseId);
        boolean mutable = mutable(c);
        boolean writer = mutable && access.hasLabUnitRole(actor, c.getLabUnitId(), Constants.ROLE_RESULTS);
        boolean validator = mutable && access.hasLabUnitRole(actor, c.getLabUnitId(), Constants.ROLE_VALIDATION);
        var sources = cultures.getSources(caseId);
        var names = new HashMap<String, String>();
        var form = new MicroIsolateWorkspaceForm();
        var all = isolates.getWorkspace(caseId);
        form.isolates = all.stream().map(i -> {
            var sample = sources.stream().filter(s -> s.getId().equals(i.getSampleItemId())).findFirst().orElse(null);
            var history = i.getIdentificationHistory().stream()
                    .map(e -> new MicroIsolateWorkspaceForm.Identification(e.getId(), e.getNewOrganismId(),
                            organismName(e.getNewOrganismId(), e.getNewOrganismText()),
                            status(e.getNewIdentificationStatus()), e.getNewIdentificationMethod(),
                            e.getNewIdentificationConfidence(), e.getIdentifiedAt(), e.getChangedBy(), e.getChangedAt(),
                            e.getReason(), e.getAmendmentId(),
                            MicrobiologyUserDisplayResolver.resolve(displayUsers, e.getChangedBy(), names)))
                    .toList();
            return new MicroIsolateWorkspaceForm.Isolate(i.getId(), i.getIsolateLabel(), i.getSourceCultureId(),
                    i.getSourceCulture() == null ? null : i.getSourceCulture().getContainerIdentifier(),
                    i.getSourceSampleItemId(), i.getSampleItemId(), sample == null ? null : label(sample),
                    i.getGramStain(), i.getColonyMorphology(), significance(i.getSignificance()), i.getOrganismId(),
                    organismName(i.getOrganismId(), i.getPreliminaryOrganismText()),
                    status(i.getIdentificationStatus()), i.getIdentificationMethod(), i.getIdentificationConfidence(),
                    i.getIdentifiedAt(), i.getCreatedBy(), i.getCreatedAt(),
                    received(i, sources)
                            && senderCarrier(i, all, sources).map(j -> j.getId().equals(i.getId())).orElse(true),
                    i.getReceivedFromOrganizationId(), organizationName(i.getReceivedFromOrganizationId()),
                    i.getOriginalSpecimenTypeId(), i.getReportedOrganismId(), i.getReportedOrganismText(),
                    reportedName(i), mismatch(i), discrepancies.organism(i), discrepancies.compare(i.getId()),
                    i.getMismatchAcknowledgedBy(), i.getMismatchAcknowledgedAt(), writer && !identified(i),
                    validator && identified(i), validator && mismatch(i), version(i), history, performingLab(i),
                    organizationName(performingLab(i).performingLabId()),
                    MicrobiologyUserDisplayResolver.resolve(displayUsers, i.getMismatchAcknowledgedBy(), names));
        }).toList();
        var linked = referrals.getWorkspaceReferrals(sources.stream().map(SampleItem::getId).distinct().toList());
        form.referred = linked.stream().anyMatch(r -> r.getStatus() == null || !r.getStatus().isTerminal());
        form.referringOrganizationId = caseContext.referringSiteId(c.getSampleId());
        all.stream().filter(i -> i.getReceivedFromOrganizationId() != null)
                .forEach(i -> form.referringResults.put(i.getId(), referring.get(i.getId())));
        form.referrals = linked.stream()
                .map(r -> new MicroIsolateWorkspaceForm.Referral(r.getId(), r.getAnalysis().getSampleItem().getId(),
                        r.getAnalysis().getTest().getName(),
                        r.getOrganization() == null ? null : r.getOrganization().getOrganizationName(),
                        r.getStatus() == null ? null : r.getStatus().name(), referralSentAt(r),
                        r.getSubcontract() == null ? null : r.getSubcontract().getSubcontractNotes()))
                .toList();
        return form;
    }

    private java.sql.Timestamp referralSentAt(org.openelisglobal.referral.valueholder.Referral referral) {
        var subcontract = referral.getSubcontract();
        return subcontract != null && subcontract.getHandoffDatetime() != null ? subcontract.getHandoffDatetime()
                : referral.getSentDate();
    }

    @Override
    public MicroIsolateWorkspaceForm.Options options(String caseId) {
        var c = requireCase(caseId);
        var f = new MicroIsolateWorkspaceForm.Options();
        f.methods = methods.getAllActiveMethods().stream().filter(m -> !Method.SOURCE_PLUGIN.equals(m.getSource()))
                .map(m -> new IdValuePair(m.getId(), m.getMethodName())).toList();
        f.sampleTypes = sampleTypes.getAll().stream().filter(t -> t.getIsActive() && t.isMicrobiologyIsolate())
                .map(t -> new IdValuePair(t.getId(), t.getDescription())).toList();
        f.originalSpecimenTypes = sampleTypes.getAll().stream()
                .filter(t -> t.getIsActive() && !t.isMicrobiologyIsolate())
                .map(t -> new IdValuePair(t.getId(), t.getDescription())).toList();
        f.organizations = organizations.getActiveOrganizations().stream()
                .map(o -> new IdValuePair(o.getId(), o.getOrganizationName())).toList();
        f.referralOrganizations = referralLabs().stream().map(o -> new IdValuePair(o.getId(), o.getOrganizationName()))
                .toList();
        f.antibiotics = referring.agentOptions();
        f.reasons = reasons.getAllReferralReasons().stream().map(r -> new IdValuePair(r.getId(), r.getLocalizedName()))
                .toList();
        f.sources = cultures.getSources(caseId).stream().filter(s -> !s.isRejected())
                .map(s -> new MicroIsolateWorkspaceForm.Source(s.getId(), label(s), s.getTypeOfSampleId())).toList();
        f.tests = units.getTestsInSection(c.getLabUnitId()).stream()
                .filter(t -> t.isActive() && Boolean.TRUE.equals(t.getOrderable()))
                .map(t -> new MicroIsolateWorkspaceForm.Test(t.getId(), t.getName(),
                        sampleTests.getTypeOfSampleTestsForTest(t.getId()).stream()
                                .map(org.openelisglobal.typeofsample.valueholder.TypeOfSampleTest::getTypeOfSampleId)
                                .toList()))
                .toList();
        return f;
    }

    @Override
    @Transactional
    public MicroIsolateWorkspaceForm pick(String caseId, MicroIsolateWorkspaceRequestForm r, String actor) {
        var c = writeCase(caseId, actor, Constants.ROLE_RESULTS);
        if (r == null)
            bad("REQUIRED");
        var row = cultures.getRows(caseId).stream().filter(i -> i.getId().equals(r.cultureId)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("MICROBIOLOGY_ISOLATE_CULTURE_REQUIRED"));
        if (!"GROWTH".equals(row.getOutcome()))
            bad("GROWTH_REQUIRED");
        if ("RECEIVED_ISOLATE".equals(row.getPositiveSource()))
            bad("RECEIVED_SOURCE");
        source(caseId, row.getSourceSampleItemId());
        text(r.gramStain, 255, false);
        text(r.colonyMorphology, 255, false);
        var existing = isolates.getAllMatching("caseId", caseId);
        int number = 1;
        while (true) {
            final String label = "ISO-" + number;
            if (existing.stream().noneMatch(i -> label.equals(i.getIsolateLabel())))
                break;
            number++;
        }
        var isolate = new MicroIsolate();
        isolate.setCaseId(caseId);
        isolate.setIsolateLabel("ISO-" + number);
        isolate.setSourceCultureId(row.getId());
        isolate.setSourceCulture(row);
        isolate.setSourceSampleItemId(row.getSourceSampleItemId());
        isolate.setGramStain(trim(r.gramStain));
        isolate.setColonyMorphology(trim(r.colonyMorphology));
        isolate.setSignificance(parseSignificance(r.significance).name());
        isolate.setCreatedBy(actor);
        isolate.setCreatedAt(MicroCaseServiceImpl.now());
        isolate.setSysUserId(actor);
        var amendment = amendments.getOpenByCaseId(caseId);
        if (amendment != null)
            isolate.setAmendmentId(amendment.getId());
        isolates.insert(isolate);
        audit(caseId, "ISOLATE_CREATED",
                isolate.getGramStain() == null ? "Isolate " + isolate.getIsolateLabel() + " added"
                        : "Gram stain for " + isolate.getIsolateLabel() + ": " + isolate.getGramStain(),
                json("isolateId", isolate.getId()), actor);
        if (amendment == null)
            c.setStage(MicroCaseStage.IDENTIFICATION.name());
        c.setSysUserId(actor);
        cases.update(c);
        return get(caseId, actor);
    }

    @Override
    @Transactional
    public MicroIsolateWorkspaceForm act(String caseId, String isolateId, String action,
            MicroIsolateWorkspaceRequestForm r, String actor) {
        if (action == null)
            bad("ACTION");
        String role = List.of("reidentify", "acknowledge").contains(action) ? Constants.ROLE_VALIDATION
                : Constants.ROLE_RESULTS;
        var c = writeCase(caseId, actor, role);
        var i = requireIsolate(caseId, isolateId);
        if (r == null)
            bad("REQUIRED");
        switch (action) {
        case "identify", "reidentify" -> {
            if (identified(i) != "reidentify".equals(action))
                bad("IDENTIFICATION_ACTION");
            requireVersion(i, r.version);
            String method = Objects.equals(r.identificationMethod, i.getIdentificationMethod())
                    ? i.getIdentificationMethod()
                    : activeMethodName(r.identificationMethod);
            text(method, 80, true);
            text(r.reason, 2000, "reidentify".equals(action));
            if (r.identificationStatus == null || !List.of("PRELIMINARY", "FINAL").contains(r.identificationStatus))
                bad("STATUS");
            requireOrganism(r.organismId);
            if (r.identifiedAt == null || r.identifiedAt.after(MicroCaseServiceImpl.now()))
                bad("IDENTIFICATION_TIME");
            if (r.confidence != null
                    && (r.confidence.signum() < 0 || r.confidence.compareTo(new java.math.BigDecimal("100")) > 0
                            || r.confidence.stripTrailingZeros().scale() > 2))
                bad("CONFIDENCE");
            var sources = cultures.getSources(caseId);
            if (received(i, sources) && senderCarrier(i, isolates.getWorkspace(caseId), sources).isEmpty())
                bad("SENDER_REQUIRED");
            var lab = MicroPerformingLab.of(organizations, r.performingLabId, r.referenceLabNumber);
            var before = new MicroPerformingLab(i.getIdentificationLabId(), i.getIdentificationLabNumber());
            var updated = identification.updateIdentification(isolateId, r.organismId, null,
                    parseSignificance(r.significance),
                    "FINAL".equals(r.identificationStatus) ? MicroIsolateIdentificationStatus.CONFIRMED
                            : MicroIsolateIdentificationStatus.PRELIMINARY,
                    method, r.confidence, r.reason, r.identifiedAt, actor);
            if (!before.equals(lab)) {
                updated.setIdentificationLabId(lab.performingLabId());
                updated.setIdentificationLabNumber(lab.referenceLabNumber());
                isolates.update(updated);
                audit(caseId, "PERFORMING_LAB_CHANGED", null,
                        JSON.valueToTree(Map.of("isolateId", isolateId, "label", i.getIsolateLabel(), "before",
                                before.named(organizations), "after", lab.named(organizations))).toString(),
                        actor);
            }
        }
        case "sample-item" -> ensureSampleItem(c, i, r.sampleTypeId, r.purpose, actor);
        case "received-origin" -> {
            var sources = cultures.getSources(caseId);
            if (!received(i, sources) || identified(i) || senderCarrier(i, isolates.getWorkspace(caseId), sources)
                    .filter(j -> !j.getId().equals(i.getId())).isPresent())
                bad("RECEIVED_ORIGIN_LOCKED");
            if (r.sendingOrganizationId == null)
                bad("ORGANIZATION");
            var org = organizations.get(r.sendingOrganizationId);
            if (org == null || !"Y".equals(org.getIsActive()))
                bad("ORGANIZATION");
            if (trim(r.reportedOrganismId) != null)
                requireOrganism(r.reportedOrganismId);
            text(r.reportedOrganismText, 255, trim(r.reportedOrganismId) == null);
            text(r.reportedIdentificationMethod, 100, false);
            text(r.reportedPerformer, 255, false);
            var originalType = r.originalSpecimenTypeId == null ? null : sampleTypes.get(r.originalSpecimenTypeId);
            if (originalType == null || !originalType.getIsActive() || originalType.isMicrobiologyIsolate())
                bad("ORIGINAL_SPECIMEN_REQUIRED");
            i.setOriginalSpecimenTypeId(originalType.getId());
            i.setReceivedFromOrganizationId(org.getId());
            i.setReportedOrganismId(trim(r.reportedOrganismId));
            i.setReportedOrganismText(trim(r.reportedOrganismText));
            i.setReportedIdentificationMethod(trim(r.reportedIdentificationMethod));
            i.setReportedPerformer(trim(r.reportedPerformer));
            i.setSysUserId(actor);
            isolates.update(i);
            audit(caseId, "RECEIVED_ISOLATE_ORIGIN",
                    "Isolate " + i.getIsolateLabel() + " received from " + org.getOrganizationName(),
                    json("isolateId", isolateId), actor);
        }
        case "acknowledge" -> {
            requireVersion(i, r.version);
            if (!mismatch(i))
                bad("NO_MISMATCH");
            text(r.reason, 2000, true);
            i.setMismatchAcknowledgedBy(actor);
            i.setMismatchAcknowledgedAt(MicroCaseServiceImpl.now());
            i.setSysUserId(actor);
            isolates.update(i);
            audit(caseId, "IDENTIFICATION_MISMATCH_ACKNOWLEDGED", r.reason.trim(), null, actor);
        }
        case "referral" -> {
            var sample = ensureSampleItem(c, i, r.sampleTypeId, "REFERRAL", actor);
            r.sampleItemId = sample.getId();
            createReferral(c, r, "Isolate " + i.getIsolateLabel(), "isolateId", i.getId(), actor);
        }
        case "test" -> {
            var sample = ensureSampleItem(c, i, r.sampleTypeId, "TESTING", actor);
            addTest(caseId, sample.getId(), r.testId, actor);
        }
        case "referring-ast" -> {
            var sources = cultures.getSources(caseId);
            if (senderCarrier(i, isolates.getWorkspace(caseId), sources).filter(j -> j.getId().equals(i.getId()))
                    .isEmpty())
                bad("SENDER_REQUIRED");
            int agents = referring.save(i, r.referringAst, actor);
            audit(caseId, "REFERRING_AST_RECORDED",
                    "Referring laboratory AST recorded for isolate " + i.getIsolateLabel() + ": " + agents + " agents",
                    json("isolateId", isolateId), actor);
        }
        default -> bad("ACTION");
        }
        return get(caseId, actor);
    }

    @Override
    @Transactional
    public MicroIsolateWorkspaceForm refer(String caseId, MicroIsolateWorkspaceRequestForm r, String actor) {
        var c = writeCase(caseId, actor, Constants.ROLE_RESULTS);
        if (r == null)
            bad("REQUIRED");
        var specimen = source(caseId, r.sampleItemId);
        createReferral(c, r, "Specimen "
                + Objects.requireNonNullElse(specimen.getExternalId(), specimen.getSample().getAccessionNumber()),
                "sampleItemId", specimen.getId(), actor);
        return get(caseId, actor);
    }

    private static MicroPerformingLab performingLab(MicroIsolate i) {
        if (identified(i))
            return new MicroPerformingLab(i.getIdentificationLabId(), i.getIdentificationLabNumber());
        var culture = i.getSourceCulture();
        return culture == null ? new MicroPerformingLab(null, null)
                : new MicroPerformingLab(culture.getPerformingLabId(), culture.getReferenceLabNumber());
    }

    private List<org.openelisglobal.organization.valueholder.Organization> referralLabs() {
        return organizations.getOrganizationsByTypeName("organizationName", "referralLab").stream()
                .filter(o -> "Y".equals(o.getIsActive())).toList();
    }

    private void createReferral(MicroCase c, MicroIsolateWorkspaceRequestForm r, String subject, String subjectKey,
            String subjectId, String actor) {
        if (r.referral == null)
            bad("REFERRAL_REQUIRED");
        var item = r.referral;
        if (item.getReferredInstituteId() == null)
            bad("ORGANIZATION");
        var receivingLab = organizations.get(item.getReferredInstituteId());
        if (receivingLab == null || !"Y".equals(receivingLab.getIsActive())
                || referralLabs().stream().noneMatch(o -> o.getId().equals(receivingLab.getId())))
            bad("ORGANIZATION");
        item.setReferralReasonId(trim(item.getReferralReasonId()));
        if (item.getReferralReasonId() != null && reasons.getMatch("id", item.getReferralReasonId()).isEmpty())
            bad("REFERRAL_REASON");
        text(item.getSubcontractNotes(), 2000, false);
        item.setReferredSendDate(trim(item.getReferredSendDate()));
        if (item.getReferredSendDate() != null) {
            var format = new java.text.SimpleDateFormat(org.openelisglobal.common.util.DateUtil.getDateFormat());
            format.setLenient(false);
            var position = new java.text.ParsePosition(0);
            var sent = format.parse(item.getReferredSendDate(), position);
            if (sent == null || position.getIndex() != item.getReferredSendDate().length()
                    || sent.after(MicroCaseServiceImpl.now()))
                bad("REFERRAL_DATE");
        }
        text(item.getAgreementReference(), 100, false);
        text(item.getCocContactName(), 100, false);
        text(item.getCocContactPhone(), 50, false);
        text(item.getCocContactEmail(), 255, false);
        var analysis = addTest(c.getId(), r.sampleItemId, r.testId, actor);
        if (referrals.getWorkspaceReferrals(List.of(r.sampleItemId)).stream()
                .anyMatch(f -> analysis.getId().equals(f.getAnalysis().getId())
                        && (f.getStatus() == null || !f.getStatus().isTerminal())))
            bad("REFERRAL_EXISTS");
        item.setReferralId(null);
        item.setReferredTestId(r.testId);
        var referral = referralSets.createDraftForAnalysis(analysis, item, actor);
        audit(c.getId(), "ISOLATE_REFERRED", subject + " referred to " + receivingLab.getOrganizationName(),
                json(subjectKey, subjectId, "referralId", referral.getId()), actor);
    }

    private org.openelisglobal.analysis.valueholder.Analysis addTest(String caseId, String sampleItemId, String testId,
            String actor) {
        if (options(caseId).tests.stream().noneMatch(t -> t.id().equals(testId)))
            bad("TEST");
        var body = new MicroCaseAddTestsForm();
        body.sampleItemId = sampleItemId;
        body.placement = "ADDITIONAL";
        body.testIds = List.of(testId);
        results.addTests(caseId, body, actor);
        return analyses.getAnalyses(caseId).stream()
                .filter(a -> a.getSampleItem().getId().equals(sampleItemId) && a.getTest().getId().equals(testId)
                        && analyses.getByCaseAndAnalysis(caseId, a.getId()).getCultureId() == null)
                .findFirst().orElseThrow(() -> new IllegalStateException("Isolate analysis missing"));
    }

    private SampleItem ensureSampleItem(MicroCase c, MicroIsolate i, String typeId, String purpose, String actor) {
        if (purpose == null || !List.of("LABEL", "REFERRAL", "TESTING").contains(purpose))
            bad("SAMPLE_PURPOSE");
        if (i.getSampleItemId() != null)
            return source(c.getId(), i.getSampleItemId());
        var origin = source(c.getId(), i.getSourceSampleItemId());
        if (typeId == null)
            bad("SAMPLE_TYPE");
        var type = sampleTypes.get(typeId);
        if (type == null || !type.getIsActive() || !type.isMicrobiologyIsolate())
            bad("SAMPLE_TYPE");
        // writeCase already holds the order lock, serializing item numbering.
        var sample = new SampleItem();
        sample.setSample(origin.getSample());
        sample.setParentSampleItem(origin);
        sample.setTypeOfSample(type);
        sample.setStatusId(origin.getStatusId());
        sample.setReceivedDate(MicroCaseServiceImpl.now());
        int sort = sampleItems.getSampleItemsBySampleId(origin.getSample().getId()).stream()
                .mapToInt(s -> Integer.parseInt(s.getSortOrder())).max().orElse(0) + 1;
        sample.setSortOrder(String.valueOf(sort));
        sample.setQuantity(1.0);
        sample.setFhirUuid(UUID.randomUUID());
        sample.setExternalId(origin.getSample().getAccessionNumber() + "-" + sort);
        sample.setSysUserId(actor);
        sample.setId(sampleItems.insert(sample));
        membership.addSample(c.getId(), sample.getId(), actor);
        i.setSampleItemId(sample.getId());
        i.setSysUserId(actor);
        isolates.update(i);
        audit(c.getId(), "ISOLATE_SAMPLE_CREATED",
                "Isolate " + i.getIsolateLabel() + " sample " + sample.getExternalId() + " created for "
                        + Map.of("LABEL", "labelling", "REFERRAL", "referral", "TESTING", "testing").get(purpose),
                json("isolateId", i.getId(), "sampleItemId", sample.getId(), "purpose", purpose), actor);
        return sample;
    }

    private MicroCase writeCase(String id, String actor, String role) {
        var original = requireCase(id);
        String orderId = original.getSampleId();
        if (orderId == null && original.getSampleItemId() != null) {
            orderId = sampleItems.get(original.getSampleItemId()).getSample().getId();
        }
        // Routing also locks the order before a case. Keep this ordering to avoid
        // deadlocks when an isolate child sample and routed order are saved together.
        if (orderId != null)
            cases.lockOrder(orderId);
        var c = cases.getForUpdate(id);
        if (c == null)
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if (actor == null || !access.hasLabUnitRole(actor, c.getLabUnitId(), role))
            throw new AccessDeniedException("Case lab unit rights required");
        MicroCaseMutationGuard.requireMutable(c);
        return c;
    }

    private MicroCase requireCase(String id) {
        return cases.get(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private MicroIsolate requireIsolate(String caseId, String id) {
        return isolates.getWorkspace(caseId).stream().filter(i -> i.getId().equals(id)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private SampleItem source(String caseId, String id) {
        return cultures.getSources(caseId).stream().filter(s -> s.getId().equals(id) && !s.isRejected()).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("MICROBIOLOGY_ISOLATE_SOURCE"));
    }

    private void requireOrganism(String id) {
        if (id == null || organisms.get(id).filter(o -> "Y".equals(o.getIsActive())).isEmpty())
            bad("ORGANISM");
    }

    static boolean received(MicroIsolate i, List<SampleItem> sources) {
        var culture = i.getSourceCulture();
        return culture != null
                && ("RECEIVED_ISOLATE".equals(culture.getPositiveSource()) || culture.getSourceInoculationId() == null
                        && sources.stream().anyMatch(s -> s.getId().equals(i.getSourceSampleItemId())
                                && MicroReceivedIsolateService.receivedIsolate(s)));
    }

    private static Optional<MicroIsolate> senderCarrier(MicroIsolate i, List<MicroIsolate> all,
            List<SampleItem> sources) {
        return all.stream()
                .filter(j -> Objects.equals(j.getSourceSampleItemId(), i.getSourceSampleItemId())
                        && received(j, sources) && j.getOriginalSpecimenTypeId() != null
                        && j.getReceivedFromOrganizationId() != null
                        && (j.getReportedOrganismId() != null || j.getReportedOrganismText() != null))
                .findFirst();
    }

    static boolean identified(MicroIsolate i) {
        return i.getOrganismId() != null || trim(i.getPreliminaryOrganismText()) != null;
    }

    private boolean mutable(MicroCase c) {
        try {
            MicroCaseMutationGuard.requireMutable(c);
            return true;
        } catch (MicroCaseLockedException e) {
            return false;
        }
    }

    private String version(MicroIsolate i) {
        return i.getLastupdated() == null ? "" : i.getLastupdated().toString();
    }

    private void requireVersion(MicroIsolate i, String expected) {
        if (!Objects.equals(version(i), expected))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "MICROBIOLOGY_ISOLATE_STALE");
    }

    public boolean mismatch(MicroIsolate i) {
        if (!identified(i))
            return false;
        if (i.getReportedOrganismId() != null)
            return !i.getReportedOrganismId().equals(i.getOrganismId());
        return trim(i.getReportedOrganismText()) != null && discrepancies.differs(i);
    }

    private String reportedName(MicroIsolate i) {
        return organismName(i.getReportedOrganismId(), trim(i.getReportedOrganismText()));
    }

    private String organismName(String id, String fallback) {
        return id == null ? fallback : organisms.get(id).map(MicroOrganism::getDisplayName).orElse(fallback);
    }

    private String organizationName(String id) {
        var org = id == null ? null : organizations.getOrganizationById(id);
        return org == null ? null : org.getOrganizationName();
    }

    private static String label(SampleItem sample) {
        return sample.getExternalId() == null ? sample.getSample().getAccessionNumber() + "-" + sample.getSortOrder()
                : sample.getExternalId();
    }

    private static String status(String value) {
        return value == null || value.isBlank() ? "PENDING" : "CONFIRMED".equals(value) ? "FINAL" : value;
    }

    private static String significance(String value) {
        return "CLINICALLY_SIGNIFICANT".equals(value) ? "SIGNIFICANT" : value;
    }

    private MicroIsolateSignificance parseSignificance(String value) {
        try {
            return MicroIsolateSignificance.valueOf(
                    value == null ? "UNKNOWN" : "SIGNIFICANT".equals(value) ? "CLINICALLY_SIGNIFICANT" : value);
        } catch (IllegalArgumentException e) {
            bad("SIGNIFICANCE");
            return null;
        }
    }

    private static String json(String... keysAndValues) {
        var fields = JSON.createObjectNode();
        for (int k = 0; k < keysAndValues.length; k += 2)
            fields.put(keysAndValues[k], keysAndValues[k + 1]);
        return fields.toString();
    }

    private void audit(String caseId, String type, String note, String structuredData, String actor) {
        var activity = new MicroCaseActivity();
        activity.setCaseId(caseId);
        activity.setActivityType(type);
        activity.setNote(note);
        activity.setStructuredData(structuredData);
        activity.setPerformedBy(actor);
        activity.setOccurredAt(MicroCaseServiceImpl.now());
        activity.setSysUserId(actor);
        activities.insert(activity);
    }

    private static String trim(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static void text(String value, int max, boolean required) {
        if ((required && trim(value) == null) || (value != null && value.length() > max))
            bad("TEXT");
    }

    private String activeMethodName(String methodId) {
        var method = methods.findById(methodId);
        if (method == null || !"Y".equals(method.getIsActive()))
            bad("METHOD");
        return method.getMethodName();
    }

    private static void bad(String code) {
        throw new IllegalArgumentException("MICROBIOLOGY_ISOLATE_" + code);
    }
}
