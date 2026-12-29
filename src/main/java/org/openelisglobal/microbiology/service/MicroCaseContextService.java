package org.openelisglobal.microbiology.service;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.apache.commons.validator.GenericValidator;
import org.openelisglobal.common.constants.Constants;
import org.openelisglobal.common.domain.Domain;
import org.openelisglobal.common.services.TableIdService;
import org.openelisglobal.microbiology.dao.MicroCaseActivityDAO;
import org.openelisglobal.microbiology.dao.MicroCaseDAO;
import org.openelisglobal.microbiology.form.MicroCaseContextRequestForm;
import org.openelisglobal.microbiology.form.MicroCaseShellForm;
import org.openelisglobal.microbiology.valueholder.MicroCase;
import org.openelisglobal.microbiology.valueholder.MicroCaseActivity;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.test.service.TestSectionService;
import org.openelisglobal.vector.service.VectorSamplingSiteService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class MicroCaseContextService {
    @org.springframework.beans.factory.annotation.Autowired
    private org.openelisglobal.microbiology.dao.MicroCaseOrderDetailDAO clinicalDetails;
    @org.springframework.beans.factory.annotation.Autowired
    private MicroCaseFinalRequirementsService requirements;
    @org.springframework.beans.factory.annotation.Autowired
    private org.openelisglobal.dictionary.service.DictionaryService dictionary;
    private final MicroCaseDAO cases;
    private final MicroCaseAuthorizationService authorization;
    private final MicroCaseActivityDAO activities;
    private final SampleService samples;
    private final VectorSamplingSiteService sites;
    private final TableIdService tableIds;
    private final TestSectionService units;
    private final org.openelisglobal.program.service.ProgramService programs;
    private final MicroCulturePurposeService purposes;

    public MicroCaseContextService(MicroCaseDAO cases, MicroCaseAuthorizationService authorization,
            MicroCaseActivityDAO activities, SampleService samples, VectorSamplingSiteService sites,
            TableIdService tableIds, TestSectionService units,
            org.openelisglobal.program.service.ProgramService programs, MicroCulturePurposeService purposes) {
        this.cases = cases;
        this.authorization = authorization;
        this.activities = activities;
        this.samples = samples;
        this.sites = sites;
        this.tableIds = tableIds;
        this.units = units;
        this.programs = programs;
        this.purposes = purposes;
    }

    public void compile(MicroCase c, MicroCaseShellForm form) {
        var order = samples.get(c.getSampleId());
        boolean environmental = Domain.fromRaw(order.getDomain()) == Domain.ENVIRONMENTAL;
        form.domain = environmental ? "ENVIRONMENTAL" : "CLINICAL";
        form.orderId = c.getSampleId();
        form.programId = c.getProgramId();
        var all = programs.getAll();
        var choices = MicroCaseFinalRequirementsService.programChoices(all, form.domain);
        form.programs = all.stream().filter(p -> p.getId().equals(c.getProgramId()) || choices.contains(p))
                .map(p -> new org.openelisglobal.common.util.IdValuePair(p.getId(), p.getProgramName())).toList();
        if (c.getProgramId() != null) {
            var program = programs.get(c.getProgramId());
            if (program != null && program.getReportingTrackId() != null) {
                var track = dictionary.get(program.getReportingTrackId());
                form.reportingTrack = track == null ? null : track.getDictEntry();
            }
        }
        form.culturePurpose = c.getCulturePurpose();
        form.purposes = purposes.choices(environmental, c.getCulturePurpose());
        form.orderCaseCount = cases.getByOrder(c.getSampleId()).size();
        var referringSite = samples.getOrganizationRequester(order, tableIds.REFERRING_ORG_TYPE_ID);
        form.referringSite = referringSite == null ? null : referringSite.getOrganizationName();
        if (!environmental) {
            var detail = clinicalDetails.getByCaseId(c.getId());
            var fields = new org.openelisglobal.microbiology.form.MicroCaseOrderDetailForm();
            fields.caseId = c.getId();
            fields.culturePurpose = c.getCulturePurpose();
            if (detail != null) {
                fields.patientOrigin = detail.getPatientOrigin();
                fields.admissionDate = detail.getAdmissionDate() == null ? null : detail.getAdmissionDate().toString();
                fields.numberOfSets = detail.getNumberOfSets();
                fields.clinicalHistory = detail.getClinicalHistory();
                fields.antibioticExposure = detail.getAntibioticExposure();
            }
            form.orderDetail = fields;
            form.requiredClinicalFields = requirements.missingFields(c);
            return;
        }
        requireEnvironmental(c);
        var site = sites.get(Integer.valueOf(c.getSiteId()));
        if (site == null)
            throw new IllegalStateException("MICROBIOLOGY_SITE_REQUIRED");
        form.patientId = null;
        form.patientName = null;
        form.birthDate = null;
        form.gender = null;
        form.siteId = c.getSiteId();
        form.siteName = site.getName();
        form.siteCode = site.getCode();
        form.siteLocation = site.getDescription();
        form.latitude = site.getGpsLatitude();
        form.longitude = site.getGpsLongitude();
        form.replicateCount = order.getMicrobiologyReplicateCount();
        var requester = requester(order.getId());
        form.requesterName = requester.name();
        form.requesterOrganization = requester.organization();
        form.requesterPhone = requester.phone();
    }

    public record Requester(String name, String organization, String phone) {
    }

    public String referringSiteId(String sampleId) {
        var site = samples.getOrganizationRequester(samples.get(sampleId), tableIds.REFERRING_ORG_TYPE_ID);
        return site == null ? null : site.getId();
    }

    public List<String> requestingLocationIds(String sampleId) {
        var order = samples.get(sampleId);
        return java.util.stream.Stream.of(tableIds.REFERRING_ORG_DEPARTMENT_TYPE_ID, tableIds.REFERRING_ORG_TYPE_ID)
                .map(type -> samples.getOrganizationRequester(order, type)).filter(Objects::nonNull)
                .map(org.openelisglobal.organization.valueholder.Organization::getId).toList();
    }

    public Requester requester(String sampleId) {
        var order = samples.get(sampleId);
        var person = samples.getPersonRequester(order, tableIds.REQUESTOR_CONTACT_REQUESTER_TYPE_ID);
        if (person == null)
            person = samples.getPersonRequester(order);
        String siteType = tableIds.REFERRING_ORG_TYPE_ID;
        var organization = samples.getOrganizationRequester(order, siteType);
        if (organization == null) {
            siteType = tableIds.REFERRING_ORG_DEPARTMENT_TYPE_ID;
            organization = samples.getOrganizationRequester(order, siteType);
        }
        String name = person == null ? ""
                : java.util.stream.Stream.of(person.getFirstName(), person.getLastName())
                        .filter(part -> !GenericValidator.isBlankOrNull(part)).map(String::trim)
                        .collect(java.util.stream.Collectors.joining(" "));
        String phone = person == null || GenericValidator.isBlankOrNull(person.getWorkPhone())
                ? (organization == null ? null : sitePhoneForOrder(order, siteType, organization.getPhone()))
                : person.getWorkPhone();
        return new Requester(name.isEmpty() ? null : name,
                organization == null ? null : organization.getOrganizationName(), phone);
    }

    /**
     * The phone typed for the site on this order alone at order entry (OGC-1506
     * FR-B8), otherwise the site's own.
     */
    private String sitePhoneForOrder(org.openelisglobal.sample.valueholder.Sample order, String siteType,
            String sitesOwn) {
        var siteLink = samples.getOrganizationSampleRequester(order, siteType);
        return siteLink == null || GenericValidator.isBlankOrNull(siteLink.getContactPhone()) ? sitesOwn
                : siteLink.getContactPhone();
    }

    @Transactional
    public void update(String caseId, MicroCaseContextRequestForm request, String actor) {
        var beforeLock = cases.get(caseId).orElseThrow(() -> new IllegalArgumentException("Case not found"));
        // Order lock precedes case locks, matching routing and order-wide changes.
        cases.lockOrder(beforeLock.getSampleId());
        var c = authorization.requireWrite(caseId, actor, Constants.ROLE_RESULTS);
        var order = samples.get(c.getSampleId());
        boolean environmental = Domain.fromRaw(order.getDomain()) == Domain.ENVIRONMENTAL;
        String purpose = Objects.equals(request.culturePurpose, c.getCulturePurpose()) ? c.getCulturePurpose()
                : purposes.validate(request.culturePurpose, environmental);
        String programId = request.programId == null ? c.getProgramId()
                : request.programId.isBlank() ? null : request.programId;
        if (programId != null && !Objects.equals(programId, c.getProgramId())) {
            var program = programs.get(programId);
            if (program == null || !program.isShowOnMicroCase() || !"Y".equals(program.getIsActive())
                    || !Domain.normalize(program.getDomain()).equals(Domain.normalize(order.getDomain())))
                throw new IllegalArgumentException("MICROBIOLOGY_PROGRAM_INVALID");
        }
        if (environmental)
            requireEnvironmental(c);
        if (request.replicateCount != null
                && (!environmental || request.replicateCount < 1 || request.replicateCount > 999))
            throw new IllegalArgumentException("MICROBIOLOGY_REPLICATES_INVALID");
        boolean replicatesChanged = request.replicateCount != null
                && !Objects.equals(request.replicateCount, order.getMicrobiologyReplicateCount());
        List<MicroCase> siblings = replicatesChanged ? cases.getByOrder(c.getSampleId()) : List.of();
        // Validate every affected case before writing any shared order data.
        for (var sibling : siblings) {
            authorization.requireWrite(sibling.getId(), actor, Constants.ROLE_RESULTS);
            requireEnvironmental(sibling);
        }
        if (!Objects.equals(programId, c.getProgramId())) {
            record(c.getId(), "PROGRAM_CHANGED_REEXPORT_REQUIRED", programName(c.getProgramId()),
                    programName(programId), actor);
            c.setProgramId(programId);
            c.setSysUserId(actor);
            cases.update(c);
        }
        if (!Objects.equals(c.getCulturePurpose(), purpose)) {
            record(c.getId(), "CULTURE_PURPOSE_CHANGED", c.getCulturePurpose(), purpose, actor);
            c.setCulturePurpose(purpose);
            c.setSysUserId(actor);
            cases.update(c);
        }
        if (replicatesChanged) {
            for (var sibling : siblings)
                record(sibling.getId(), "REPLICATES_CHANGED", order.getMicrobiologyReplicateCount(),
                        request.replicateCount, actor);
            order.setMicrobiologyReplicateCount(request.replicateCount);
            order.setSysUserId(actor);
            samples.update(order);
        }
    }

    private String programName(String programId) {
        var program = programId == null ? null : programs.get(programId);
        return program == null ? "" : program.getProgramName();
    }

    private void requireEnvironmental(MicroCase c) {
        var unit = units.get(c.getLabUnitId());
        if (c.getSiteId() == null || unit == null || Domain.fromRaw(unit.getDomain()) != Domain.ENVIRONMENTAL)
            throw new IllegalArgumentException("MICROBIOLOGY_ENVIRONMENTAL_UNIT_REQUIRED");
    }

    private void record(String id, String type, Object before, Object after, String actor) {
        var activity = new MicroCaseActivity();
        activity.setCaseId(id);
        activity.setActivityType(type);
        activity.setPerformedBy(actor);
        activity.setOccurredAt(MicroCaseServiceImpl.now());
        try {
            activity.setStructuredData(new com.fasterxml.jackson.databind.ObjectMapper()
                    .writeValueAsString(Map.of("before", before == null ? "" : before, "after", after)));
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
        activities.insert(activity);
    }
}
