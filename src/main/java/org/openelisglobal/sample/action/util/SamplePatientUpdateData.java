/*
 * The contents of this file are subject to the Mozilla Public License
 * Version 1.1 (the "License"); you may not use this file except in
 * compliance with the License. You may obtain a copy of the License at
 * http://www.mozilla.org/MPL/
 *
 * Software distributed under the License is distributed on an "AS IS"
 * basis, WITHOUT WARRANTY OF ANY KIND, either express or implied. See the
 * License for the specific language governing rights and limitations under
 * the License.
 *
 * The Original Code is OpenELIS code.
 *
 * Copyright (C) ITECH, University of Washington, Seattle WA.  All Rights Reserved.
 */

package org.openelisglobal.sample.action.util;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.validator.GenericValidator;
import org.hl7.fhir.r4.model.QuestionnaireResponse;
import org.openelisglobal.address.valueholder.OrganizationAddress;
import org.openelisglobal.clinicalfinding.bean.ClinicalFindingSelection;
import org.openelisglobal.common.formfields.FormFields;
import org.openelisglobal.common.formfields.FormFields.Field;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.provider.validation.IAccessionNumberValidator;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.SampleAddService;
import org.openelisglobal.common.services.SampleAddService.SampleTestCollection;
import org.openelisglobal.common.services.StatusService.ExternalOrderStatus;
import org.openelisglobal.common.services.StatusService.OrderStatus;
import org.openelisglobal.common.services.TableIdService;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.common.util.DateUtil;
import org.openelisglobal.common.util.IsoDateNormalizer;
import org.openelisglobal.common.util.StringUtil;
import org.openelisglobal.dataexchange.order.valueholder.ElectronicOrder;
import org.openelisglobal.dataexchange.service.order.ElectronicOrderService;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.observationhistory.service.ObservationHistoryService;
import org.openelisglobal.observationhistory.service.ObservationHistoryServiceImpl.ObservationType;
import org.openelisglobal.observationhistory.valueholder.ObservationHistory;
import org.openelisglobal.observationhistory.valueholder.ObservationHistory.ValueType;
import org.openelisglobal.organization.service.OrganizationService;
import org.openelisglobal.organization.valueholder.Organization;
import org.openelisglobal.patient.util.PatientUtil;
import org.openelisglobal.person.service.PersonService;
import org.openelisglobal.person.valueholder.Person;
import org.openelisglobal.program.service.ProgramSampleService;
import org.openelisglobal.program.service.ProgramService;
import org.openelisglobal.program.valueholder.Program;
import org.openelisglobal.program.valueholder.ProgramSample;
import org.openelisglobal.program.valueholder.cytology.CytologySample;
import org.openelisglobal.program.valueholder.immunohistochemistry.ImmunohistochemistrySample;
import org.openelisglobal.program.valueholder.pathology.PathologySample;
import org.openelisglobal.provider.service.ProviderService;
import org.openelisglobal.provider.service.ProviderTitleService;
import org.openelisglobal.provider.valueholder.Provider;
import org.openelisglobal.requester.valueholder.SampleRequester;
import org.openelisglobal.sample.bean.SampleOrderItem;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.sample.util.AccessionNumberUtil;
import org.openelisglobal.sample.valueholder.OrderPriority;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.sample.valueholder.SampleAdditionalField;
import org.openelisglobal.samplehuman.valueholder.SampleHuman;
import org.openelisglobal.spring.util.SpringContext;
import org.openelisglobal.vector.service.VectorSamplingSiteService;
import org.openelisglobal.vector.valueholder.VectorSamplingSite;
import org.springframework.validation.Errors;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;

/** */
public class SamplePatientUpdateData {
    private boolean savePatient = false;
    private Person providerPerson;
    private Provider provider;
    private String patientId;
    private String accessionNumber;
    private String referringId;
    private OrderPriority priority;

    private Sample sample;
    private List<SampleAdditionalField> sampleFields = new ArrayList<>();
    private SampleHuman sampleHuman = new SampleHuman();
    private SampleRequester requesterSite;
    private SampleRequester requesterSiteDepartment;
    private List<SampleTestCollection> sampleItemsTests;
    // Collection-site id resolved (or created) from the order's collection-site
    // fields at intake. Inline-created sites have no id at submit, so the sample
    // XML carries a blank collectionLocationId; this holds the resolved id so it
    // can be stamped onto each SampleItem's collectionLocationId — the per-item
    // key the surveillance density query and deconvolution group by.
    private String resolvedCollectionSiteId;
    private SampleAddService sampleAddService;
    private Errors patientErrors;
    private Organization newOrganization;
    private Organization currentOrganization;
    private ElectronicOrder electronicOrder = null;

    // Env/Vector Requestor contact — independent of provider/org above
    private Person requestorPerson;
    private SampleRequester requesterContact;

    private boolean useReceiveDateForCollectionDate = !FormFields.getInstance().useField(Field.CollectionDate);
    private String collectionDateFromReceiveDate = null;

    private OrganizationService orgService = SpringContext.getBean(OrganizationService.class);
    private ElectronicOrderService electronicOrderService = SpringContext.getBean(ElectronicOrderService.class);
    private ProgramService programService = SpringContext.getBean(ProgramService.class);
    private ProgramSampleService programSampleService = SpringContext.getBean(ProgramSampleService.class);
    private List<ObservationHistory> observations = new ArrayList<>();
    private List<String> clearedObservationTypeIds = new ArrayList<>();
    private List<ClinicalFindingSelection> clinicalFindings;
    private List<OrganizationAddress> orgAddressExtra = new ArrayList<>();
    private final String currentUserId;

    private ProgramSample programSample;
    private QuestionnaireResponse programQuestionnaireResponse;

    private List<String> pendingComplianceStandardIds = Collections.emptyList();
    private boolean complianceStandardsSent;

    private boolean eqaSample;
    private String eqaProgramId;
    private String eqaProviderOrganizationId;
    private String eqaProviderSampleId;
    private String eqaParticipantId;
    private String eqaDeadline;
    private String eqaPriority;
    private String eqaCycleId;
    private String eqaReceivedTempC;
    private Boolean eqaIntegrityOk;
    private String eqaIntegrityNotes;
    private String eqaShippingBoxId;

    private boolean customNotificationLogic;
    private List<String> patientEmailNotificationTestIds;
    private List<String> patientSMSNotificationTestIds;
    private List<String> providerEmailNotificationTestIds;
    private List<String> providerSMSNotificationTestIds;

    // Set when the env/vector Refer Out flow has already written the referral
    // rows inside SamplePatientEntryServiceImpl.persistData (sync). Read by
    // FhirTransformServiceImpl.transformPersistOrderEntryFhirObjects so the
    // async leg does not run the legacy save-and-FHIR-push a second time.
    private boolean referralsPersistedSynchronously;

    public SamplePatientUpdateData(String currentUserId) {
        this.currentUserId = currentUserId;
    }

    public boolean isSavePatient() {
        return savePatient;
    }

    public void setSavePatient(boolean savePatient) {
        this.savePatient = savePatient;
    }

    public Person getProviderPerson() {
        return providerPerson;
    }

    public void setProviderPerson(Person providerPerson) {
        this.providerPerson = providerPerson;
    }

    public Provider getProvider() {
        return provider;
    }

    public void setProvider(Provider provider) {
        this.provider = provider;
    }

    public Person getRequestorPerson() {
        return requestorPerson;
    }

    public void setRequestorPerson(Person requestorPerson) {
        this.requestorPerson = requestorPerson;
    }

    public SampleRequester getRequesterContact() {
        return requesterContact;
    }

    public void setRequesterContact(SampleRequester requesterContact) {
        this.requesterContact = requesterContact;
    }

    public String getPatientId() {
        return patientId;
    }

    public void setPatientId(String patientId) {
        this.patientId = patientId;
    }

    public String getAccessionNumber() {
        return accessionNumber;
    }

    public void setAccessionNumber(String accessionNumber) {
        this.accessionNumber = accessionNumber;
    }

    public String getReferringId() {
        return referringId;
    }

    public void setReferringId(String referringId) {
        this.referringId = referringId;
    }

    public Sample getSample() {
        return sample;
    }

    public void setSample(Sample sample) {
        this.sample = sample;
    }

    public SampleHuman getSampleHuman() {
        return sampleHuman;
    }

    public void setSampleHuman(SampleHuman sampleHuman) {
        this.sampleHuman = sampleHuman;
    }

    public SampleRequester getRequesterSite() {
        return requesterSite;
    }

    public void setRequesterSite(SampleRequester requesterSite) {
        this.requesterSite = requesterSite;
    }

    public SampleRequester getRequesterSiteDepartment() {
        return requesterSiteDepartment;
    }

    private void setRequesterSiteDepartment(SampleRequester requesterSiteDepartment) {
        this.requesterSiteDepartment = requesterSiteDepartment;
    }

    public List<SampleTestCollection> getSampleItemsTests() {
        return sampleItemsTests;
    }

    public void setSampleItemsTests(List<SampleTestCollection> sampleItemsTests) {
        this.sampleItemsTests = sampleItemsTests;
    }

    public SampleAddService getSampleAddService() {
        return sampleAddService;
    }

    public void setSampleAddService(SampleAddService sampleAddService) {
        this.sampleAddService = sampleAddService;
    }

    public void setPatientErrors(Errors patientErrors) {
        this.patientErrors = patientErrors;
    }

    public Organization getNewOrganization() {
        return newOrganization;
    }

    public void setNewOrganization(Organization newOrganization) {
        this.newOrganization = newOrganization;
    }

    public void setCurrentOrganization(Organization currentOrganization) {
        this.currentOrganization = currentOrganization;

    }

    public Organization getCurrentOrganization() {
        return currentOrganization;
    }

    public ElectronicOrder getElectronicOrder() {
        return electronicOrder;
    }

    public void setCollectionDateFromRecieveDateIfNeeded(String collectionDateFromRecieveDate) {
        if (useReceiveDateForCollectionDate) {
            collectionDateFromReceiveDate = collectionDateFromRecieveDate;
        }
    }

    public List<ObservationHistory> getObservations() {
        return observations;
    }

    /**
     * OGC-1686: the clinical findings the save sends, or null when it sends none,
     * which leaves the order's findings as they are.
     */
    public List<ClinicalFindingSelection> getClinicalFindings() {
        return clinicalFindings;
    }

    /**
     * Observation types the user emptied on the order form; saving an existing
     * order removes what it held for them.
     */
    public List<String> getClearedObservationTypeIds() {
        return clearedObservationTypeIds;
    }

    public List<String> getPendingComplianceStandardIds() {
        return pendingComplianceStandardIds;
    }

    public void setPendingComplianceStandardIds(List<String> ids) {
        this.pendingComplianceStandardIds = ids != null ? ids : Collections.emptyList();
    }

    /**
     * OGC-768: whether this save sent the order's compliance standards at all. A
     * sent empty list removes the order's standards; a save that leaves them out
     * keeps them.
     */
    public boolean isComplianceStandardsSent() {
        return complianceStandardsSent;
    }

    public List<OrganizationAddress> getOrgAddressExtra() {
        return orgAddressExtra;
    }

    public String getCurrentUserId() {
        return currentUserId;
    }

    public void addOrgAddressExtra(String value, String type, String addressPart) {
        if (!GenericValidator.isBlankOrNull(value)) {
            OrganizationAddress orgAddress = new OrganizationAddress();
            orgAddress.setSysUserId(currentUserId);
            orgAddress.setType(type);
            orgAddress.setValue(value);
            orgAddress.setAddressPartId(addressPart);
            orgAddressExtra.add(orgAddress);
        }
    }

    public void createObservation(String observationData, String observationType,
            ObservationHistory.ValueType valueType) {
        if (!GenericValidator.isBlankOrNull(observationData) && !GenericValidator.isBlankOrNull(observationType)) {
            ObservationHistory observation = new ObservationHistory();
            observation.setObservationHistoryTypeId(observationType);
            observation.setSysUserId(currentUserId);
            observation.setValue(observationData);
            observation.setValueType(valueType);
            observations.add(observation);
        }
    }

    /**
     * Like {@link #createObservation}, for a field the order form both shows and
     * reloads: an empty value clears what the order held, while a value the caller
     * did not send at all (null) leaves it alone.
     */
    private void createClearableObservation(String observationData, String observationType,
            ObservationHistory.ValueType valueType) {
        if (observationData != null && observationData.isBlank() && !GenericValidator.isBlankOrNull(observationType)) {
            clearedObservationTypeIds.add(observationType);
            return;
        }
        createObservation(observationData, observationType, valueType);
    }

    public void validateSample(Errors errors) {
        validateSample(errors, true);
    }

    public void validateSample(Errors errors, boolean requireSampleItems) {
        validateSample(errors, requireSampleItems, null, null);
    }

    /**
     * Env/vector orders require at least one of Requesting Organization or
     * Requestor contact. sampleOrder/workflowType are optional (null skips this
     * check) so the other four callers of the 2-arg overload are unaffected.
     */
    public void validateSample(Errors errors, boolean requireSampleItems, SampleOrderItem sampleOrder,
            String workflowType) {
        // OGC-743: surface every validation failure as a field-tagged
        // rejectValue so the frontend's fieldErrors[] (built by
        // SamplePatientEntryRestController.buildErrorBody from
        // BindingResult.getFieldErrors) sees them. Global errors via
        // errors.reject(...) were dropped from the response body.

        // assure accession number - skip validation for updates (sample already exists)
        // When updating, the accession number is already in the database for this
        // sample, so checkAccessionNumberValidity would incorrectly return USED_FAIL
        if (sample == null || sample.getId() == null) {
            IAccessionNumberValidator.ValidationResults result = AccessionNumberUtil
                    .checkAccessionNumberValidity(accessionNumber, null, null, null);

            if (result != IAccessionNumberValidator.ValidationResults.SUCCESS) {
                String message = AccessionNumberUtil.getInvalidMessage(result);
                errors.rejectValue("sampleOrderItems.labNo", "accession.invalid", message);
            }
        }

        // assure that there is at least 1 sample (skip for order-entry-only mode)
        if (requireSampleItems && sampleItemsTests.isEmpty()) {
            errors.rejectValue("sampleOrderItems", "errors.no.sample", "errors.no.sample");
        }

        // assure that all samples have tests (skip for order-entry-only mode)
        if (requireSampleItems && !allSamplesHaveTests()) {
            errors.rejectValue("sampleOrderItems", "errors.samples.with.no.tests", "errors.samples.with.no.tests");
        }

        if (sampleItemsTests != null && sampleItemsTests.stream()
                .anyMatch(collection -> collection.item != null && StringUtils.isBlank(collection.existingSampleItemId)
                        && collection.item.isRejected() && StringUtils.isBlank(collection.item.getRejectReasonId()))) {
            errors.rejectValue("sampleOrderItems", "sample.reject.reasonRequired", "sample.reject.reasonRequired");
        }

        if (sampleOrder != null && ("environmental".equals(workflowType) || "vector".equals(workflowType))) {
            boolean hasOrg = hasRequestingOrganization(sampleOrder);
            boolean hasRequestor = hasRequestorContact(sampleOrder);
            LogEvent.logDebug(this.getClass().getName(), "validateSample",
                    "org-or-requestor check: workflowType=" + workflowType + " hasOrganization=" + hasOrg
                            + " (referringSiteId=" + sampleOrder.getReferringSiteId() + " referringSiteName="
                            + sampleOrder.getReferringSiteName() + " newRequesterName="
                            + sampleOrder.getNewRequesterName() + ") hasRequestor=" + hasRequestor
                            + " (requestorPersonId=" + sampleOrder.getRequestorPersonId() + " requestorFirstName="
                            + sampleOrder.getRequestorFirstName() + " requestorLastName="
                            + sampleOrder.getRequestorLastName() + ")");
            if (!hasOrg && !hasRequestor) {
                errors.rejectValue("sampleOrderItems", "errors.requester.org.or.requestor.required",
                        "errors.requester.org.or.requestor.required");
            }
        }

        // check patient errors
        if (patientErrors.hasErrors()) {
            addPatientErrors(errors);
        }
    }

    /**
     * The patient's errors are collected on their own holder, which carries a
     * different object name from the order form. Spring refuses to merge such
     * holders as a whole, and that refusal used to surface a refused patient (a
     * duplicate national id, a malformed birth date) as a 500 with no message. Each
     * error is copied on its own instead, a field error under the form's
     * patientProperties path.
     */
    private void addPatientErrors(Errors errors) {
        for (ObjectError error : patientErrors.getAllErrors()) {
            if (error instanceof FieldError fieldError) {
                errors.rejectValue("patientProperties." + fieldError.getField(), fieldError.getCode(),
                        fieldError.getArguments(), fieldError.getDefaultMessage());
            } else {
                errors.reject(error.getCode(), error.getArguments(), error.getDefaultMessage());
            }
        }
    }

    private boolean hasRequestingOrganization(SampleOrderItem sampleOrder) {
        return !GenericValidator.isBlankOrNull(sampleOrder.getReferringSiteId())
                || !GenericValidator.isBlankOrNull(sampleOrder.getReferringSiteName())
                || !GenericValidator.isBlankOrNull(sampleOrder.getNewRequesterName());
    }

    private boolean hasRequestorContact(SampleOrderItem sampleOrder) {
        return !GenericValidator.isBlankOrNull(sampleOrder.getRequestorPersonId())
                || !GenericValidator.isBlankOrNull(sampleOrder.getRequestorFirstName())
                || !GenericValidator.isBlankOrNull(sampleOrder.getRequestorLastName());
    }

    private boolean allSamplesHaveTests() {

        for (SampleTestCollection sampleTest : sampleItemsTests) {
            if (sampleTest.tests.size() == 0) {
                return false;
            }
        }

        return true;
    }

    public static UUID orderKeyAsUuid(String orderKey) {
        if (GenericValidator.isBlankOrNull(orderKey)) {
            return null;
        }
        try {
            return UUID.fromString(orderKey.trim());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public void createPopulatedSample(String receivedDate, SampleOrderItem sampleOrder) {
        // Check if editing an existing sample
        if (!GenericValidator.isBlankOrNull(sampleOrder.getSampleId())) {
            // Load existing sample for update
            sample = SpringContext.getBean(SampleService.class).get(sampleOrder.getSampleId());
            if (sample != null) {
                sample.setSysUserId(currentUserId);
                // Update fields that can change during edit
                sample.setReceivedTimestamp(DateUtil.convertStringDateToTimestamp(receivedDate));
                if (!GenericValidator.isBlankOrNull(sampleOrder.getRequesterSampleID())) {
                    sample.setReferringId(sampleOrder.getRequesterSampleID());
                }
                if (!GenericValidator.isBlankOrNull(sampleOrder.getRequiredBy())) {
                    sample.setRequiredBy(DateUtil.convertStringDateToTimestampWithPatternNoLocale(
                            sampleOrder.getRequiredBy(), "yyyy-MM-dd"));
                } else {
                    sample.setRequiredBy(null);
                }
                if (useReceiveDateForCollectionDate) {
                    sample.setCollectionDateForDisplay(collectionDateFromReceiveDate);
                }
                // Update informed consent fields with audit logic
                updateConsentFieldsWithAudit(sample, sampleOrder);
                setElectronicOrderIfNeeded(sampleOrder);
                return;
            }
        }

        // Create new sample
        sample = new Sample();
        sample.setSysUserId(currentUserId);
        sample.setFhirUuid(orderKeyAsUuid(sampleOrder.getOrderKey()));
        sample.setAccessionNumber(accessionNumber);
        sample.setReferringId(referringId);

        sample.setEnteredDate(DateUtil.getNowAsSqlDate());

        sample.setReceivedTimestamp(DateUtil.convertStringDateToTimestamp(receivedDate));
        sample.setReferringId(sampleOrder.getRequesterSampleID());
        if (!GenericValidator.isBlankOrNull(sampleOrder.getRequiredBy())) {
            sample.setRequiredBy(DateUtil.convertStringDateToTimestampWithPatternNoLocale(sampleOrder.getRequiredBy(),
                    "yyyy-MM-dd"));
        }

        if (useReceiveDateForCollectionDate) {
            sample.setCollectionDateForDisplay(collectionDateFromReceiveDate);
        }

        // Set domain based on workflow type (OGC-356)
        String workflowType = sampleOrder.getEnvironmentalFieldAsString("workflowType");
        if ("environmental".equals(workflowType)) {
            sample.setDomain(ConfigurationProperties.getInstance().getPropertyValue("domain.environmental"));
        } else if ("vector".equals(workflowType)) {
            sample.setDomain("V");
        } else {
            sample.setDomain(ConfigurationProperties.getInstance().getPropertyValue("domain.human"));
        }
        sample.setStatusId(SpringContext.getBean(IStatusService.class).getStatusID(OrderStatus.Entered));

        // Set informed consent fields with audit logic
        updateConsentFieldsWithAudit(sample, sampleOrder);

        setElectronicOrderIfNeeded(sampleOrder);
    }

    private void setElectronicOrderIfNeeded(SampleOrderItem sampleOrder) {
        electronicOrder = null;
        String externalOrderNumber = sampleOrder.getExternalOrderNumber();
        if (!GenericValidator.isBlankOrNull(externalOrderNumber)) {
            List<ElectronicOrder> orders = electronicOrderService.getElectronicOrdersByExternalId(externalOrderNumber);
            if (!orders.isEmpty()) {
                electronicOrder = orders.get(orders.size() - 1);
                electronicOrder.setStatusId(
                        SpringContext.getBean(IStatusService.class).getStatusID(ExternalOrderStatus.Realized));
                electronicOrder.setSysUserId(currentUserId);

                sample.setReferringId(externalOrderNumber);
                sample.setClinicalOrderId(electronicOrder.getId());
            }
        }
    }

    /**
     * Builds the ordering Provider for this order.
     *
     * <p>
     * When an existing master Provider is reused (providerPersonId supplied),
     * edited values from the order form are merged onto its shared {@link Person}
     * row so that correcting a loaded Provider's name/phone/fax/email actually
     * persists. The merge is PATCH-style: a blank or absent incoming value means
     * "not supplied" and leaves the stored value alone. Blanket assignment would
     * let any caller that doesn't populate these fields — including the frontend's
     * own save window, where {@code providerPersonId} is set synchronously but the
     * practitioner name/contact details only arrive in a later async callback —
     * wipe the master Provider's details for every other order that references it.
     * Clearing a stored provider detail is therefore done through Provider
     * management, not through order entry.
     */
    public void initProvider(SampleOrderItem sampleOrder) {

        providerPerson = null;
        if (noRequesterInformation(sampleOrder)) {
            provider = PatientUtil.getUnownProvider();
        } else if (!GenericValidator.isBlankOrNull(sampleOrder.getProviderPersonId())) {
            provider = SpringContext.getBean(ProviderService.class).getProviderByPerson(
                    SpringContext.getBean(PersonService.class).get(sampleOrder.getProviderPersonId()));
            providerPerson = provider.getPerson();
            setIfSupplied(sampleOrder.getProviderFirstName(), providerPerson::setFirstName);
            setIfSupplied(sampleOrder.getProviderLastName(), providerPerson::setLastName);
            setIfSupplied(sampleOrder.getProviderWorkPhone(), providerPerson::setWorkPhone);
            setIfSupplied(sampleOrder.getProviderFax(), providerPerson::setFax);
            setIfSupplied(sampleOrder.getProviderEmail(), providerPerson::setEmail);
            providerPerson.setSysUserId(currentUserId);
        } else {
            providerPerson = new Person();
            provider = new Provider();
            provider.setFhirUuid(UUID.randomUUID());
            provider.setActive(true);
            providerPerson.setFirstName(sampleOrder.getProviderFirstName());
            providerPerson.setLastName(sampleOrder.getProviderLastName());
            providerPerson.setWorkPhone(sampleOrder.getProviderWorkPhone());
            providerPerson.setFax(sampleOrder.getProviderFax());
            providerPerson.setEmail(sampleOrder.getProviderEmail());
            providerPerson.setTitleCode(knownProviderTitle(sampleOrder.getProviderTitleCode()));
            providerPerson.setSysUserId(currentUserId);
            provider.setExternalId(sampleOrder.getRequesterSampleID());
        }

        provider.setSysUserId(currentUserId);
    }

    /** A title code the site has configured, or null for anything else. */
    private String knownProviderTitle(String titleCode) {
        if (GenericValidator.isBlankOrNull(titleCode)) {
            return null;
        }
        return SpringContext.getBean(ProviderTitleService.class).getByCode(titleCode.trim()) == null ? null
                : titleCode.trim();
    }

    /**
     * Applies {@code value} through {@code setter} only when it was actually
     * supplied (non-blank). Used for PATCH-style merges onto rows shared across
     * orders (master Provider/Requestor {@link Person}s, referring
     * {@link Organization}s), where an absent field in the request must never be
     * read as "clear the stored value".
     */
    private void setIfSupplied(String value, Consumer<String> setter) {
        if (!GenericValidator.isBlankOrNull(value)) {
            setter.accept(value);
        }
    }

    private boolean noRequesterInformation(SampleOrderItem sampleOrder) {
        return (GenericValidator.isBlankOrNull(sampleOrder.getProviderPersonId())
                && GenericValidator.isBlankOrNull(sampleOrder.getProviderFirstName())
                && GenericValidator.isBlankOrNull(sampleOrder.getProviderWorkPhone())
                && GenericValidator.isBlankOrNull(sampleOrder.getProviderLastName())
                && GenericValidator.isBlankOrNull(sampleOrder.getRequesterSampleID())
                && GenericValidator.isBlankOrNull(sampleOrder.getProviderFax())
                && GenericValidator.isBlankOrNull(sampleOrder.getProviderEmail()));
    }

    public void buildSampleHuman() {
        sampleHuman.setSysUserId(currentUserId);
        sampleHuman.setSampleId(sample.getId());
        sampleHuman.setPatientId(patientId);
        // Only link provider if it's a real provider, not the "unknown provider"
        // placeholder
        if (provider != null && Boolean.TRUE.equals(provider.getActive())) {
            sampleHuman.setProviderId(provider.getId());
        }
    }

    public void initializeNewOrganization(SampleOrderItem orderItem) {
        newOrganization.setFhirUuid(UUID.randomUUID());
        newOrganization.setCode(orderItem.getReferringSiteCode());

        newOrganization.setIsActive("Y");
        newOrganization.setOrganizationName(orderItem.getNewRequesterName());
        newOrganization.setPhone(orderItem.getReferringSitePhone());
        newOrganization.setFax(orderItem.getReferringSiteFax());
        newOrganization.setEmail(orderItem.getReferringSiteEmail());

        // this was left as a warning for copy and paste -- it causes a null
        // pointer exception in session.flush()
        // newOrganization.setOrganizationTypes(ORG_TYPE_SET);
        newOrganization.setSysUserId(currentUserId);
        newOrganization.setMlsSentinelLabFlag("N");
    }

    public void updateCurrentOrgIfNeeded(String code, String orgId) {
        currentOrganization = orgService.getOrganizationById(orgId);
        if (StringUtil.compareWithNulls(code, currentOrganization.getCode()) != 0) {
            currentOrganization.setCode(code);
            currentOrganization.setSysUserId(currentUserId);
        } else {
            currentOrganization = null;
        }
    }

    /**
     * Keeps the referring site's phone, fax and email typed at order entry on the
     * order's own link to the site, and never on the site's Organization record
     * (OGC-1506 FR-B8, RD-X4): the Organization row is shared by every order that
     * names the site, so an address typed for one order must not reach the others.
     * Its contacts change through Organization management only.
     *
     * <p>
     * A value is kept only when it is supplied and differs from the site's own; a
     * blank value, or one equal to the site's, is kept as null, so the order reads
     * the site's current value. A site created at order entry still takes its first
     * contacts from the form through {@link #initializeNewOrganization}.
     */
    void keepOrderOnlySiteContact(SampleRequester siteLink, SampleOrderItem orderItem, String orgId) {
        Organization site = orgService.getOrganizationById(orgId);
        siteLink.setContactPhone(orderOnly(orderItem.getReferringSitePhone(), site == null ? null : site.getPhone()));
        siteLink.setContactFax(orderOnly(orderItem.getReferringSiteFax(), site == null ? null : site.getFax()));
        siteLink.setContactEmail(orderOnly(orderItem.getReferringSiteEmail(), site == null ? null : site.getEmail()));
    }

    private String orderOnly(String typed, String sitesOwn) {
        if (GenericValidator.isBlankOrNull(typed)) {
            return null;
        }
        String value = typed.trim();
        return StringUtil.compareWithNulls(value, sitesOwn == null ? null : sitesOwn.trim()) == 0 ? null : value;
    }

    public void initializeRequester(SampleOrderItem sampleOrder) {
        if (FormFields.getInstance().useField(Field.RequesterSiteList)) {
            setRequesterSite(initSampleRequester(sampleOrder));
        }
        if (FormFields.getInstance().useField(Field.SITE_DEPARTMENT)) {
            setRequesterSiteDepartment(initSampleRequesterDepartment(sampleOrder));
        }
    }

    private boolean noRequestorContactInformation(SampleOrderItem sampleOrder) {
        return GenericValidator.isBlankOrNull(sampleOrder.getRequestorPersonId())
                && GenericValidator.isBlankOrNull(sampleOrder.getRequestorFirstName())
                && GenericValidator.isBlankOrNull(sampleOrder.getRequestorLastName())
                && GenericValidator.isBlankOrNull(sampleOrder.getRequestorPhone())
                && GenericValidator.isBlankOrNull(sampleOrder.getRequestorFax())
                && GenericValidator.isBlankOrNull(sampleOrder.getRequestorEmail());
    }

    /**
     * Builds the standalone Requestor contact Person for Environmental/Vector
     * orders. Mirrors {@link #initProvider} but does NOT wrap the person in a
     * Provider — Requestor is a distinct domain concept (customer/company contact),
     * not a clinical ordering provider.
     *
     * <p>
     * Dedup mirrors {@link #confirmNewRequesterName} for Organization: a
     * typed-in-new Requestor (no requestorPersonId) is checked by exact first+last
     * name against Persons already used as a requestor_contact before creating a
     * fresh Person, so re-typing an existing Requestor's name reuses that Person
     * instead of creating a duplicate.
     *
     * <p>
     * Where an existing Person is reused, edited values are merged PATCH-style for
     * the same reason as {@link #initProvider}: the Person row is shared by every
     * order that references that Requestor, so a blank or absent incoming field
     * means "not supplied", never "clear the stored value".
     */
    public void initRequestorContact(SampleOrderItem sampleOrder) {
        requestorPerson = null;
        requesterContact = null;

        if (noRequestorContactInformation(sampleOrder)) {
            return;
        }

        if (!GenericValidator.isBlankOrNull(sampleOrder.getRequestorPersonId())) {
            requestorPerson = SpringContext.getBean(PersonService.class).get(sampleOrder.getRequestorPersonId());
            setIfSupplied(sampleOrder.getRequestorFirstName(), requestorPerson::setFirstName);
            setIfSupplied(sampleOrder.getRequestorLastName(), requestorPerson::setLastName);
            setIfSupplied(sampleOrder.getRequestorPhone(), requestorPerson::setWorkPhone);
            setIfSupplied(sampleOrder.getRequestorFax(), requestorPerson::setFax);
            setIfSupplied(sampleOrder.getRequestorEmail(), requestorPerson::setEmail);
            setIfSupplied(sampleOrder.getRequestorDepartment(), requestorPerson::setDepartment);
            requestorPerson.setSysUserId(currentUserId);
        } else {
            Person existingRequestor = findExistingRequestorContactByName(sampleOrder);
            if (existingRequestor != null) {
                requestorPerson = existingRequestor;
                setIfSupplied(sampleOrder.getRequestorPhone(), requestorPerson::setWorkPhone);
                setIfSupplied(sampleOrder.getRequestorFax(), requestorPerson::setFax);
                setIfSupplied(sampleOrder.getRequestorEmail(), requestorPerson::setEmail);
                setIfSupplied(sampleOrder.getRequestorDepartment(), requestorPerson::setDepartment);
                requestorPerson.setSysUserId(currentUserId);
            } else {
                requestorPerson = new Person();
                requestorPerson.setFirstName(sampleOrder.getRequestorFirstName());
                requestorPerson.setLastName(sampleOrder.getRequestorLastName());
                requestorPerson.setWorkPhone(sampleOrder.getRequestorPhone());
                requestorPerson.setFax(sampleOrder.getRequestorFax());
                requestorPerson.setEmail(sampleOrder.getRequestorEmail());
                requestorPerson.setDepartment(sampleOrder.getRequestorDepartment());
                requestorPerson.setSysUserId(currentUserId);
            }
        }

        requesterContact = new SampleRequester();
        requesterContact.setRequesterTypeId(TableIdService.getInstance().REQUESTOR_CONTACT_REQUESTER_TYPE_ID);
        requesterContact.setSysUserId(currentUserId);
    }

    /**
     * @return the existing requestor_contact Person with this exact first+last
     *         name, or null if either name is blank or no exact match is found
     *         (i.e. this is genuinely a new Requestor).
     */
    private Person findExistingRequestorContactByName(SampleOrderItem sampleOrder) {
        if (GenericValidator.isBlankOrNull(sampleOrder.getRequestorFirstName())
                || GenericValidator.isBlankOrNull(sampleOrder.getRequestorLastName())) {
            return null;
        }
        return SpringContext.getBean(PersonService.class).getRequestorContactByName(sampleOrder.getRequestorFirstName(),
                sampleOrder.getRequestorLastName(), TableIdService.getInstance().REQUESTOR_CONTACT_REQUESTER_TYPE_ID);
    }

    private SampleRequester initSampleRequesterDepartment(SampleOrderItem orderItem) {
        SampleRequester requester = null;

        String orgId = orderItem.getReferringSiteDepartmentId();

        if (!GenericValidator.isBlankOrNull(orgId)) {
            requester = createSiteRequester(orgId, TableIdService.getInstance().ORGANIZATION_REQUESTER_TYPE_ID);
        }

        return requester;
    }

    private SampleRequester initSampleRequester(SampleOrderItem orderItem) {
        SampleRequester requester = null;
        if (!GenericValidator.isBlankOrNull(orderItem.getReferringSiteName())) {
            orderItem.setNewRequesterName(orderItem.getReferringSiteName());
        }
        String orgId = orderItem.getReferringSiteId();

        if (!GenericValidator.isBlankOrNull(orgId)) {
            requester = createSiteRequester(orgId, TableIdService.getInstance().ORGANIZATION_REQUESTER_TYPE_ID);
            if (FormFields.getInstance().useField(Field.SampleEntryReferralSiteCode)) {
                updateCurrentOrgIfNeeded(orderItem.getReferringSiteCode(), orgId);
            }
            keepOrderOnlySiteContact(requester, orderItem, orgId);

        } else if (!GenericValidator.isBlankOrNull(orderItem.getNewRequesterName())) {

            if (confirmNewRequesterName(orderItem.getNewRequesterName())) {
                // will be corrected after newOrg is persisted
                requester = createSiteRequester("0", TableIdService.getInstance().ORGANIZATION_REQUESTER_TYPE_ID);

                setNewOrganization(new Organization());

                if (FormFields.getInstance().useField(Field.SampleEntryHealthFacilityAddress)) {
                    addOrgAddressExtra(orderItem.getFacilityPhone(), "T",
                            TableIdService.getInstance().ADDRESS_PHONE_ID);
                    addOrgAddressExtra(orderItem.getFacilityFax(), "T", TableIdService.getInstance().ADDRESS_FAX_ID);
                    addOrgAddressExtra(orderItem.getFacilityAddressCommune(), "T",
                            TableIdService.getInstance().ADDRESS_COMMUNE_ID);
                    addOrgAddressExtra(orderItem.getFacilityAddressStreet(), "T",
                            TableIdService.getInstance().ADDRESS_STREET_ID);
                }

                initializeNewOrganization(orderItem);
            } else {
                Organization organization = new Organization();
                organization.setOrganizationName(orderItem.getNewRequesterName());
                organization = orgService.getActiveOrganizationByName(organization, true);
                orgId = organization.getId();

                if (!GenericValidator.isBlankOrNull(orgId)) {
                    requester = createSiteRequester(orgId, TableIdService.getInstance().ORGANIZATION_REQUESTER_TYPE_ID);
                    keepOrderOnlySiteContact(requester, orderItem, orgId);
                }
            }
        }

        return requester;
    }

    /**
     * Check if new requester name is actually a new name
     *
     * @param requesterName The name to check
     * @return if the name is not stored in the database
     */
    private boolean confirmNewRequesterName(String requesterName) {
        boolean newName = true;
        Organization organization = new Organization();
        organization.setOrganizationName(requesterName);
        organization = orgService.getActiveOrganizationByName(organization, true);

        if (organization == null) {
            newName = true;
        } else {
            newName = false;
        }
        return newName;
    }

    private SampleRequester createSiteRequester(String orgId, long requesterTypeId) {
        SampleRequester requester;
        requester = new SampleRequester();
        requester.setRequesterId(orgId);
        requester.setRequesterTypeId(requesterTypeId);
        requester.setSysUserId(currentUserId);
        return requester;
    }

    public void initSampleData(String sampleXML, String receivedDate, boolean trackPayments,
            SampleOrderItem sampleOrder) {
        createPopulatedSample(receivedDate, sampleOrder);
        addObservations(sampleOrder, trackPayments);
        clinicalFindings = sampleOrder == null ? null : sampleOrder.getClinicalFindings();

        SampleAddService sampleAddService = new SampleAddService(sampleXML, currentUserId, getSample(), receivedDate);
        List<SampleTestCollection> sampleItems = sampleAddService.createSampleTestCollection();
        setSampleItemsTests(sampleItems);
        stampResolvedCollectionSiteOnItems(sampleItems);
        setSampleAddService(sampleAddService);
    }

    /**
     * Stamp the resolved collection-site id onto sample items whose
     * collectionLocationId is blank. An inline-created site has no id at submit, so
     * the sample XML carries a blank collectionLocationId even though the site is
     * created server-side during {@code addObservations}; without this, the
     * collection would be absent from the site-grouped surveillance dashboard. An
     * explicitly supplied id (existing site) is left untouched, so deconvolution
     * can still override it per aliquot afterward.
     */
    private void stampResolvedCollectionSiteOnItems(List<SampleTestCollection> sampleItems) {
        if (GenericValidator.isBlankOrNull(resolvedCollectionSiteId) || sampleItems == null) {
            return;
        }
        for (SampleTestCollection sampleItem : sampleItems) {
            if (sampleItem.item != null && GenericValidator.isBlankOrNull(sampleItem.item.getCollectionLocationId())) {
                sampleItem.item.setCollectionLocationId(resolvedCollectionSiteId);
            }
        }
    }

    public void initProgramQuestions(String programId, QuestionnaireResponse additionalQuestions) {
        Program program = programService.get(programId);
        setProgramQuestionnaireResponse(additionalQuestions);

        // For updates (sample already exists), try to load existing ProgramSample
        ProgramSample existingProgramSample = null;
        if (sample != null && sample.getId() != null) {
            existingProgramSample = programSampleService.getProgrammeSampleBySample(Integer.valueOf(sample.getId()),
                    program.getProgramName());
        }

        if (existingProgramSample != null) {
            // Update existing ProgramSample
            setProgramSample(existingProgramSample);
            getProgramSample().setSysUserId(currentUserId);
        } else {
            // Create new ProgramSample
            if (program.getProgramName().toLowerCase().contains("pathology")) {
                setProgramSample(new PathologySample());
            } else if (program.getProgramName().toLowerCase().contains("immunohistochemistry")) {
                setProgramSample(new ImmunohistochemistrySample());
            } else if (program.getProgramName().toLowerCase().contains("cytology")) {
                setProgramSample(new CytologySample());
            } else {
                setProgramSample(new ProgramSample());
            }
            getProgramSample().setProgram(program);
            getProgramSample().setSysUserId(currentUserId);
        }
    }

    private void addObservations(SampleOrderItem sampleOrder, boolean trackPayments) {
        ObservationHistoryService observationHistoryService = SpringContext.getBean(ObservationHistoryService.class);
        if (trackPayments) {
            createObservation(sampleOrder.getPaymentOptionSelection(),
                    observationHistoryService.getObservationTypeIdForType(ObservationType.PAYMENT_STATUS),
                    ValueType.DICTIONARY);
        }

        createObservation(IsoDateNormalizer.toIso(sampleOrder.getRequestDate()),
                observationHistoryService.getObservationTypeIdForType(ObservationType.REQUEST_DATE), ValueType.LITERAL);
        createClearableObservation(IsoDateNormalizer.toIso(sampleOrder.getNextVisitDate()),
                observationHistoryService.getObservationTypeIdForType(ObservationType.NEXT_VISIT_DATE),
                ValueType.LITERAL);
        createObservation(sampleOrder.getTestLocationCode(),
                observationHistoryService.getObservationTypeIdForType(ObservationType.TEST_LOCATION_CODE),
                ValueType.DICTIONARY);
        createObservation(sampleOrder.getOtherLocationCode(),
                observationHistoryService.getObservationTypeIdForType(ObservationType.TEST_LOCATION_CODE_OTHER),
                ValueType.LITERAL);
        createObservation(sampleOrder.getReferringPatientNumber(),
                observationHistoryService.getObservationTypeIdForType(ObservationType.REFERRERS_PATIENT_ID),
                ValueType.LITERAL);
        createClearableObservation(sampleOrder.getProvisionalClinicalDiagnosis(),
                observationHistoryService.getObservationTypeIdForType(ObservationType.PROVISIONAL_CLINICAL_DIAGNOSIS),
                ValueType.LITERAL);
        if (ConfigurationProperties.getInstance().isPropertyValueEqual(Property.USE_BILLING_REFERENCE_NUMBER, "true")) {
            createObservation(sampleOrder.getBillingReferenceNumber(),
                    observationHistoryService.getObservationTypeIdForType(ObservationType.BILLING_REFERENCE_NUMBER),
                    ValueType.LITERAL);
        }

        if (ConfigurationProperties.getInstance().isPropertyValueEqual(Property.ORDER_PROGRAM, "true")) {
            createObservation(sampleOrder.getProgram(),
                    observationHistoryService.getObservationTypeIdForType(ObservationType.PROGRAM),
                    ValueType.DICTIONARY);
        }
        if (ConfigurationProperties.getInstance().isPropertyValueEqual(Property.ORDER_PROGRAM, "true")) {
            if (!GenericValidator.isBlankOrNull(sampleOrder.getProgramId())) {
                createObservation(programService.get(sampleOrder.getProgramId()).getProgramName(),
                        observationHistoryService.getObservationTypeIdForType(ObservationType.PROGRAM),
                        ValueType.LITERAL);
            }
        }

        // Add environmental workflow observations (OGC-356)
        addEnvironmentalObservations(sampleOrder, observationHistoryService);

        // Add vector surveillance observations
        addVectorObservations(sampleOrder, observationHistoryService);
    }

    /**
     * Add environmental workflow observations from the environmentalFields map.
     * Maps frontend field keys to ObservationHistoryType names.
     */
    private void addEnvironmentalObservations(SampleOrderItem sampleOrder,
            ObservationHistoryService observationHistoryService) {
        if (sampleOrder.getEnvironmentalFields() == null || sampleOrder.getEnvironmentalFields().isEmpty()) {
            return;
        }

        java.util.Map<String, Object> envFields = sampleOrder.getEnvironmentalFields();

        // Collection site description
        createObservation(getStringValue(envFields, "collectionSiteDescription"),
                observationHistoryService.getObservationTypeIdForType(ObservationType.ENV_COLLECTION_SITE_DESCRIPTION),
                ValueType.LITERAL);

        // Requester reference (e.g., EPA Method number)
        createObservation(getStringValue(envFields, "requesterReference"),
                observationHistoryService.getObservationTypeIdForType(ObservationType.ENV_REQUESTER_REFERENCE),
                ValueType.LITERAL);

        // Environmental conditions at collection
        createObservation(getStringValue(envFields, "environmentalConditions"),
                observationHistoryService.getObservationTypeIdForType(ObservationType.ENV_ENVIRONMENTAL_CONDITIONS),
                ValueType.LITERAL);

        // Location hierarchy IDs - supports both nested object and flat keys
        String locationRegionId = getNestedLocationValue(envFields, 1);
        String locationDistrictId = getNestedLocationValue(envFields, 2);
        String locationVillageId = getNestedLocationValue(envFields, 3);

        createObservation(locationRegionId,
                observationHistoryService.getObservationTypeIdForType(ObservationType.ENV_LOCATION_REGION_ID),
                ValueType.LITERAL);
        createObservation(locationDistrictId,
                observationHistoryService.getObservationTypeIdForType(ObservationType.ENV_LOCATION_DISTRICT_ID),
                ValueType.LITERAL);
        createObservation(locationVillageId,
                observationHistoryService.getObservationTypeIdForType(ObservationType.ENV_LOCATION_VILLAGE_ID),
                ValueType.LITERAL);

        // Workflow type (clinical vs environmental)
        createObservation(getStringValue(envFields, "workflowType"),
                observationHistoryService.getObservationTypeIdForType(ObservationType.ENV_WORKFLOW_TYPE),
                ValueType.LITERAL);

        String samplingSiteId = resolveOrCreateSamplingSiteId(getStringValue(envFields, "samplingSiteId"),
                getStringValue(envFields, "samplingSiteName"), getStringValue(envFields, "samplingSiteCode"),
                getStringValue(envFields, "siteType"));
        if (!GenericValidator.isBlankOrNull(samplingSiteId)) {
            resolvedCollectionSiteId = samplingSiteId;
        }
        createObservation(samplingSiteId,
                observationHistoryService.getObservationTypeIdForType(ObservationType.ENV_SAMPLING_SITE_ID),
                ValueType.LITERAL);
        createObservation(getStringValue(envFields, "samplingSiteName"),
                observationHistoryService.getObservationTypeIdForType(ObservationType.ENV_SAMPLING_SITE_NAME),
                ValueType.LITERAL);
        // siteType, siteSubtype, environmentalZone are not snapshotted — they are
        // resolved at read time from vector_sampling_site via ENV_SAMPLING_SITE_ID.
        createClearableObservation(getStringValue(envFields, "regulatoryReference"),
                observationHistoryService.getObservationTypeIdForType(ObservationType.ENV_REGULATORY_REFERENCE),
                ValueType.LITERAL);
        createClearableObservation(getStringValue(envFields, "orderBranch"),
                observationHistoryService.getObservationTypeIdForType(ObservationType.ENV_ORDER_BRANCH),
                ValueType.LITERAL);
        createClearableObservation(getStringValue(envFields, "collectionMethod"),
                observationHistoryService.getObservationTypeIdForType(ObservationType.ENV_COLLECTION_METHOD),
                ValueType.LITERAL);
        createClearableObservation(getStringValue(envFields, "waterTemp"),
                observationHistoryService.getObservationTypeIdForType(ObservationType.ENV_WATER_TEMP),
                ValueType.LITERAL);
        createClearableObservation(getStringValue(envFields, "ambientTemp"),
                observationHistoryService.getObservationTypeIdForType(ObservationType.ENV_AMBIENT_TEMP),
                ValueType.LITERAL);
        createClearableObservation(getStringValue(envFields, "weather"),
                observationHistoryService.getObservationTypeIdForType(ObservationType.ENV_WEATHER), ValueType.LITERAL);
        createClearableObservation(getStringValue(envFields, "preservationMethod"),
                observationHistoryService.getObservationTypeIdForType(ObservationType.ENV_PRESERVATION_METHOD),
                ValueType.LITERAL);
        createClearableObservation(getStringValue(envFields, "fieldNotes"),
                observationHistoryService.getObservationTypeIdForType(ObservationType.ENV_FIELD_NOTES),
                ValueType.LITERAL);
        String complianceStandardsRaw = getStringValue(envFields, "complianceStandards");
        complianceStandardsSent = envFields.containsKey("complianceStandards");
        createObservation(complianceStandardsRaw,
                observationHistoryService.getObservationTypeIdForType(ObservationType.ENV_COMPLIANCE_STANDARDS),
                ValueType.LITERAL);
        setPendingComplianceStandardIds(parseJsonStringArray(complianceStandardsRaw));
        createObservation(getStringValue(envFields, "contactPerson"),
                observationHistoryService.getObservationTypeIdForType(ObservationType.ENV_CONTACT_PERSON),
                ValueType.LITERAL);
        createObservation(getStringValue(envFields, "contactPhone"),
                observationHistoryService.getObservationTypeIdForType(ObservationType.ENV_CONTACT_PHONE),
                ValueType.LITERAL);
    }

    private void addVectorObservations(SampleOrderItem sampleOrder,
            ObservationHistoryService observationHistoryService) {
        if (sampleOrder.getEnvironmentalFields() == null || sampleOrder.getEnvironmentalFields().isEmpty()) {
            return;
        }
        String wfType = sampleOrder.getEnvironmentalFieldAsString("workflowType");
        if (!"vector".equals(wfType) && !"environmental".equals(wfType)) {
            return;
        }

        java.util.Map<String, Object> envFields = sampleOrder.getEnvironmentalFields();

        createObservation(getStringValue(envFields, "workflowType"),
                observationHistoryService.getObservationTypeIdForType(ObservationType.VS_WORKFLOW_TYPE),
                ValueType.LITERAL);
        createObservation(getStringValue(envFields, "vecSampleTypeId"),
                observationHistoryService.getObservationTypeIdForType(ObservationType.VS_SAMPLE_TYPE_ID),
                ValueType.LITERAL);
        createObservation(getStringValue(envFields, "vecSpeciesId"),
                observationHistoryService.getObservationTypeIdForType(ObservationType.VS_SPECIES_ID),
                ValueType.LITERAL);
        createObservation(getStringValue(envFields, "vecLifecycleStage"),
                observationHistoryService.getObservationTypeIdForType(ObservationType.VS_LIFECYCLE_STAGE),
                ValueType.LITERAL);
        createClearableObservation(getStringValue(envFields, "vecTrapTypeId"),
                observationHistoryService.getObservationTypeIdForType(ObservationType.VS_TRAP_TYPE_ID),
                ValueType.LITERAL);
        createClearableObservation(getStringValue(envFields, "vecTrapCount"),
                observationHistoryService.getObservationTypeIdForType(ObservationType.VS_TRAP_COUNT),
                ValueType.LITERAL);
        createClearableObservation(getStringValue(envFields, "vecTrapNights"),
                observationHistoryService.getObservationTypeIdForType(ObservationType.VS_TRAP_NIGHTS),
                ValueType.LITERAL);
        createObservation(getStringValue(envFields, "vecPoolingMethod"),
                observationHistoryService.getObservationTypeIdForType(ObservationType.VS_POOLING_METHOD),
                ValueType.LITERAL);
        createObservation(getStringValue(envFields, "vecPoolCount"),
                observationHistoryService.getObservationTypeIdForType(ObservationType.VS_POOL_COUNT),
                ValueType.LITERAL);
        createObservation(getStringValue(envFields, "vecSamplesPerPool"),
                observationHistoryService.getObservationTypeIdForType(ObservationType.VS_SAMPLES_PER_POOL),
                ValueType.LITERAL);
        createObservation(getStringValue(envFields, "vecPathogensOfInterest"),
                observationHistoryService.getObservationTypeIdForType(ObservationType.VS_PATHOGENS_OF_INTEREST),
                ValueType.LITERAL);
        String vecCollectionSiteId = resolveOrCreateSamplingSiteId(getStringValue(envFields, "vecCollectionSiteId"),
                getStringValue(envFields, "vecCollectionSiteName"), getStringValue(envFields, "vecCollectionSiteCode"),
                getStringValue(envFields, "vecCollectionSiteType"));
        if (!GenericValidator.isBlankOrNull(vecCollectionSiteId)) {
            resolvedCollectionSiteId = vecCollectionSiteId;
        }
        createObservation(vecCollectionSiteId,
                observationHistoryService.getObservationTypeIdForType(ObservationType.VS_COLLECTION_SITE_ID),
                ValueType.LITERAL);
        createObservation(getStringValue(envFields, "vecCollectionSiteName"),
                observationHistoryService.getObservationTypeIdForType(ObservationType.VS_COLLECTION_SITE_NAME),
                ValueType.LITERAL);
        createClearableObservation(getStringValue(envFields, "vecGpsLatitude"),
                observationHistoryService.getObservationTypeIdForType(ObservationType.VS_GPS_LATITUDE),
                ValueType.LITERAL);
        createClearableObservation(getStringValue(envFields, "vecGpsLongitude"),
                observationHistoryService.getObservationTypeIdForType(ObservationType.VS_GPS_LONGITUDE),
                ValueType.LITERAL);
        createClearableObservation(getStringValue(envFields, "vecTimeOfDay"),
                observationHistoryService.getObservationTypeIdForType(ObservationType.VS_TIME_OF_DAY),
                ValueType.LITERAL);
        createClearableObservation(getStringValue(envFields, "vecRestingContext"),
                observationHistoryService.getObservationTypeIdForType(ObservationType.VS_RESTING_CONTEXT),
                ValueType.LITERAL);
        createClearableObservation(getStringValue(envFields, "vecHumanBitingCatch"),
                observationHistoryService.getObservationTypeIdForType(ObservationType.VS_HUMAN_BITING_CATCH),
                ValueType.LITERAL);
        createClearableObservation(getStringValue(envFields, "vecCollectionNotes"),
                observationHistoryService.getObservationTypeIdForType(ObservationType.VS_COLLECTION_NOTES),
                ValueType.LITERAL);
        createClearableObservation(trimmed(getStringValue(envFields, "vecLure")),
                observationHistoryService.getObservationTypeIdForType(ObservationType.VS_LURE), ValueType.LITERAL);
        createClearableObservation(trimmed(getStringValue(envFields, "vecDeploymentStart")),
                observationHistoryService.getObservationTypeIdForType(ObservationType.VS_DEPLOYMENT_START),
                ValueType.LITERAL);
        createClearableObservation(trimmed(getStringValue(envFields, "vecDeploymentEnd")),
                observationHistoryService.getObservationTypeIdForType(ObservationType.VS_DEPLOYMENT_END),
                ValueType.LITERAL);
        createClearableObservation(trimmed(getStringValue(envFields, "vecStorageTemperatureC")),
                observationHistoryService.getObservationTypeIdForType(ObservationType.VS_STORAGE_TEMPERATURE_C),
                ValueType.LITERAL);
    }

    private static final int LURE_LENGTH = 200;

    /**
     * Refuses, before the order writes anything, trap details the order cannot
     * keep: a lure longer than {@value #LURE_LENGTH} characters, a deployment start
     * or end that is not a date (yyyy-MM-dd) or a date and time (yyyy-MM-ddTHH:mm),
     * and a storage temperature that is not a number. A deployment that ends before
     * it starts is kept: the form warns about it, and only the person who set the
     * trap knows which time is wrong.
     */
    public static void rejectInvalidTrapDetails(SampleOrderItem sampleOrder, Errors errors) {
        if (sampleOrder == null || sampleOrder.getEnvironmentalFields() == null
                || !"vector".equals(sampleOrder.getEnvironmentalFieldAsString("workflowType"))) {
            return;
        }
        String lure = trimmed(sampleOrder.getEnvironmentalFieldAsString("vecLure"));
        if (lure != null && lure.length() > LURE_LENGTH) {
            errors.rejectValue("sampleOrderItems", "order.trap.lure.tooLong", new Object[] { LURE_LENGTH },
                    MessageUtil.getMessage("order.trap.lure.tooLong", new String[] { String.valueOf(LURE_LENGTH) }));
        }
        for (String field : new String[] { "vecDeploymentStart", "vecDeploymentEnd" }) {
            String value = trimmed(sampleOrder.getEnvironmentalFieldAsString(field));
            if (!GenericValidator.isBlankOrNull(value) && !isDateTime(value)) {
                errors.rejectValue("sampleOrderItems", "order.trap.deployment.invalid", new Object[] { value },
                        MessageUtil.getMessage("order.trap.deployment.invalid", new String[] { value }));
            }
        }
        String temperature = trimmed(sampleOrder.getEnvironmentalFieldAsString("vecStorageTemperatureC"));
        if (!GenericValidator.isBlankOrNull(temperature) && !isDecimal(temperature)) {
            errors.rejectValue("sampleOrderItems", "order.trap.temperature.invalid", new Object[] { temperature },
                    MessageUtil.getMessage("order.trap.temperature.invalid", new String[] { temperature }));
        }
    }

    private static boolean isDateTime(String value) {
        try {
            if (value.contains("T")) {
                java.time.LocalDateTime.parse(value);
            } else {
                java.time.LocalDate.parse(value);
            }
            return true;
        } catch (java.time.format.DateTimeParseException e) {
            return false;
        }
    }

    private static boolean isDecimal(String value) {
        try {
            new java.math.BigDecimal(value);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /**
     * Site id, code and name, as the environmental and the vector order send them.
     */
    private static final String[][] SITE_FIELDS = { { "samplingSiteId", "samplingSiteCode", "samplingSiteName" },
            { "vecCollectionSiteId", "vecCollectionSiteCode", "vecCollectionSiteName" } };

    private static final int SITE_CODE_LENGTH = 20;

    private static final int SITE_NAME_LENGTH = 200;

    /**
     * Refuses, before the order writes anything, a site the order cannot save: a
     * code or name longer than the site keeps, or an Edit details that gives a
     * picked site the code another site holds, naming that site. Each failed at
     * commit with a bare server error.
     */
    public static void rejectInvalidSamplingSiteFields(SampleOrderItem sampleOrder, Errors errors) {
        if (sampleOrder == null || sampleOrder.getEnvironmentalFields() == null) {
            return;
        }
        VectorSamplingSiteService samplingSiteService = SpringContext.getBean(VectorSamplingSiteService.class);
        for (String[] fields : SITE_FIELDS) {
            String siteId = sampleOrder.getEnvironmentalFieldAsString(fields[0]);
            String code = trimmed(sampleOrder.getEnvironmentalFieldAsString(fields[1]));
            String name = trimmed(sampleOrder.getEnvironmentalFieldAsString(fields[2]));
            rejectLongerThan(code, SITE_CODE_LENGTH, "order.site.code.tooLong", errors);
            rejectLongerThan(name, SITE_NAME_LENGTH, "order.site.name.tooLong", errors);
            if (GenericValidator.isBlankOrNull(code) || siteId == null || !GenericValidator.isInt(siteId.trim())) {
                continue;
            }
            samplingSiteService.otherSiteHolding(Integer.valueOf(siteId.trim()), code)
                    .ifPresent(holder -> errors.rejectValue("sampleOrderItems", "order.site.code.taken",
                            new Object[] { code, holder.getName() }, siteCodeTaken(code, holder)));
        }
    }

    /** A typed site value without the spaces around it, as the site keeps it. */
    private static String trimmed(String value) {
        return value == null ? null : value.trim();
    }

    private static void rejectLongerThan(String value, int length, String messageKey, Errors errors) {
        if (value != null && value.length() > length) {
            errors.rejectValue("sampleOrderItems", messageKey, new Object[] { length },
                    MessageUtil.getMessage(messageKey, new String[] { String.valueOf(length) }));
        }
    }

    private static String siteCodeTaken(String code, VectorSamplingSite holder) {
        return MessageUtil.getMessage("order.site.code.taken", new String[] { code, holder.getName() });
    }

    private void refuseCodeOfAnotherSite(VectorSamplingSiteService samplingSiteService, VectorSamplingSite site,
            String code) {
        samplingSiteService.otherSiteHolding(site.getId(), code).ifPresent(holder -> {
            throw new IllegalArgumentException(siteCodeTaken(code, holder));
        });
    }

    /**
     * Resolves an existing sampling site by id (applying any edited name/code/type
     * in place), or resolves-or-creates one by code when {@code siteId} is blank
     * (deferred "+ Add new site" creation).
     */
    private String resolveOrCreateSamplingSiteId(String siteId, String typedName, String typedCode, String siteType) {
        VectorSamplingSiteService samplingSiteService = SpringContext.getBean(VectorSamplingSiteService.class);
        String siteName = trimmed(typedName);
        String siteCode = trimmed(typedCode);

        if (!GenericValidator.isBlankOrNull(siteId)) {
            try {
                VectorSamplingSite existingSite = samplingSiteService.get(Integer.valueOf(siteId));
                boolean changed = false;
                if (!GenericValidator.isBlankOrNull(siteName) && !siteName.equals(existingSite.getName())) {
                    existingSite.setName(siteName);
                    changed = true;
                }
                if (!GenericValidator.isBlankOrNull(siteCode) && !siteCode.equals(existingSite.getCode())) {
                    refuseCodeOfAnotherSite(samplingSiteService, existingSite, siteCode);
                    existingSite.setCode(siteCode);
                    changed = true;
                }
                if (!GenericValidator.isBlankOrNull(siteType) && !siteType.equals(existingSite.getType())) {
                    existingSite.setType(siteType);
                    changed = true;
                }
                if (changed) {
                    existingSite.setSysUserId(currentUserId);
                    samplingSiteService.updateWithOrganization(existingSite);
                }
            } catch (NumberFormatException | org.hibernate.ObjectNotFoundException e) {
                LogEvent.logError(this.getClass().getName(), "resolveOrCreateSamplingSiteId",
                        "Could not update sampling site id=" + siteId + ": " + e.getMessage());
            }
            return siteId;
        }
        if (GenericValidator.isBlankOrNull(siteName) || GenericValidator.isBlankOrNull(siteCode)) {
            return siteId;
        }

        VectorSamplingSite existing = samplingSiteService.getByCode(siteCode);
        if (existing != null) {
            return String.valueOf(existing.getId());
        }

        VectorSamplingSite newSite = new VectorSamplingSite();
        newSite.setName(siteName);
        newSite.setCode(siteCode);
        newSite.setType(siteType);
        newSite.setActive(true);
        newSite.setSource("LOCAL");
        Integer newId = samplingSiteService.insert(newSite);
        return String.valueOf(newId);
    }

    /**
     * Safely get a String value from a Map that may contain Object values.
     */
    private static final ObjectMapper JSON_MAPPER = new ObjectMapper();

    private List<String> parseJsonStringArray(String json) {
        if (GenericValidator.isBlankOrNull(json)) {
            return Collections.emptyList();
        }
        try {
            return JSON_MAPPER.readValue(json, new TypeReference<List<String>>() {
            });
        } catch (Exception e) {
            LogEvent.logWarn(this.getClass().getName(), "parseJsonStringArray",
                    "Could not parse compliance standard IDs: " + json);
            return Collections.emptyList();
        }
    }

    private String getStringValue(java.util.Map<String, Object> map, String key) {
        Object value = map.get(key);
        if (value == null) {
            return null;
        }
        if (value instanceof String) {
            return (String) value;
        }
        return value.toString();
    }

    /**
     * Extract location ID from environmentalFields for a given hierarchy level.
     * Supports both: - New format: flat keys like "locationHierarchy.1",
     * "locationHierarchy.2" - Old format: nested object "locationHierarchy": {"1":
     * "id1", "2": "id2"}
     */
    @SuppressWarnings("unchecked")
    private String getNestedLocationValue(java.util.Map<String, Object> envFields, int level) {
        // Try new flat key format first: locationHierarchy.1, locationHierarchy.2, etc.
        String value = getStringValue(envFields, "locationHierarchy." + level);
        if (!GenericValidator.isBlankOrNull(value)) {
            return value;
        }

        // Try old nested object format: locationHierarchy: {1: "id", 2: "id"}
        Object locationHierarchy = envFields.get("locationHierarchy");
        if (locationHierarchy instanceof java.util.Map) {
            java.util.Map<String, Object> hierarchyMap = (java.util.Map<String, Object>) locationHierarchy;
            Object levelValue = hierarchyMap.get(String.valueOf(level));
            if (levelValue == null) {
                levelValue = hierarchyMap.get(level); // Try integer key
            }
            if (levelValue != null) {
                return levelValue.toString();
            }
        }

        // Try alternative formats: location_Region, location_District, location_Village
        switch (level) {
        case 1:
            value = getStringValue(envFields, "location_Region");
            break;
        case 2:
            value = getStringValue(envFields, "location_District");
            break;
        case 3:
            value = getStringValue(envFields, "location_Village");
            if (GenericValidator.isBlankOrNull(value)) {
                value = getStringValue(envFields, "location_Town");
            }
            break;
        }
        return value;
    }

    public boolean getCustomNotificationLogic() {
        return customNotificationLogic;
    }

    public void setCustomNotificationLogic(boolean customNotificationLogic) {
        this.customNotificationLogic = customNotificationLogic;
    }

    public boolean isReferralsPersistedSynchronously() {
        return referralsPersistedSynchronously;
    }

    public void setReferralsPersistedSynchronously(boolean referralsPersistedSynchronously) {
        this.referralsPersistedSynchronously = referralsPersistedSynchronously;
    }

    public List<String> getPatientEmailNotificationTestIds() {
        return patientEmailNotificationTestIds;
    }

    public void setPatientEmailNotificationTestIds(List<String> patientEmailNotificationTestIds) {
        this.patientEmailNotificationTestIds = patientEmailNotificationTestIds;
    }

    public List<String> getPatientSMSNotificationTestIds() {
        return patientSMSNotificationTestIds;
    }

    public void setPatientSMSNotificationTestIds(List<String> patientSMSNotificationTestIds) {
        this.patientSMSNotificationTestIds = patientSMSNotificationTestIds;
    }

    public List<String> getProviderEmailNotificationTestIds() {
        return providerEmailNotificationTestIds;
    }

    public void setProviderEmailNotificationTestIds(List<String> providerEmailNotificationTestIds) {
        this.providerEmailNotificationTestIds = providerEmailNotificationTestIds;
    }

    public List<String> getProviderSMSNotificationTestIds() {
        return providerSMSNotificationTestIds;
    }

    public void setProviderSMSNotificationTestIds(List<String> providerSMSNotificationTestIds) {
        this.providerSMSNotificationTestIds = providerSMSNotificationTestIds;
    }

    public List<SampleAdditionalField> getSampleFields() {
        return sampleFields;
    }

    public void setSampleFields(List<SampleAdditionalField> sampleFields) {
        this.sampleFields = sampleFields;
    }

    public void addSampleField(SampleAdditionalField sampleField) {
        if (sampleFields == null) {
            sampleFields = new ArrayList<>();
        }
        sampleFields.add(sampleField);
    }

    public void addAllSampleFields(List<SampleAdditionalField> sampleFields) {
        if (sampleFields == null) {
            sampleFields = new ArrayList<>();
        }
        this.sampleFields.addAll(sampleFields);
    }

    public OrderPriority getPriority() {
        return priority;
    }

    public void setPriority(OrderPriority priority) {
        this.priority = priority;
    }

    public ProgramSample getProgramSample() {
        return programSample;
    }

    public void setProgramSample(ProgramSample programSample) {
        this.programSample = programSample;
    }

    public QuestionnaireResponse getProgramQuestionnaireResponse() {
        return programQuestionnaireResponse;
    }

    public void setProgramQuestionnaireResponse(QuestionnaireResponse programQuestionnaireResponse) {
        this.programQuestionnaireResponse = programQuestionnaireResponse;
    }

    public boolean isEqaSample() {
        return eqaSample;
    }

    public void setEqaSample(boolean eqaSample) {
        this.eqaSample = eqaSample;
    }

    public String getEqaProgramId() {
        return eqaProgramId;
    }

    public void setEqaProgramId(String eqaProgramId) {
        this.eqaProgramId = eqaProgramId;
    }

    public String getEqaProviderOrganizationId() {
        return eqaProviderOrganizationId;
    }

    public void setEqaProviderOrganizationId(String eqaProviderOrganizationId) {
        this.eqaProviderOrganizationId = eqaProviderOrganizationId;
    }

    public String getEqaProviderSampleId() {
        return eqaProviderSampleId;
    }

    public void setEqaProviderSampleId(String eqaProviderSampleId) {
        this.eqaProviderSampleId = eqaProviderSampleId;
    }

    public String getEqaParticipantId() {
        return eqaParticipantId;
    }

    public void setEqaParticipantId(String eqaParticipantId) {
        this.eqaParticipantId = eqaParticipantId;
    }

    public String getEqaDeadline() {
        return eqaDeadline;
    }

    public void setEqaDeadline(String eqaDeadline) {
        this.eqaDeadline = eqaDeadline;
    }

    public String getEqaPriority() {
        return eqaPriority;
    }

    public void setEqaPriority(String eqaPriority) {
        this.eqaPriority = eqaPriority;
    }

    public String getEqaCycleId() {
        return eqaCycleId;
    }

    public void setEqaCycleId(String eqaCycleId) {
        this.eqaCycleId = eqaCycleId;
    }

    public String getEqaReceivedTempC() {
        return eqaReceivedTempC;
    }

    public void setEqaReceivedTempC(String eqaReceivedTempC) {
        this.eqaReceivedTempC = eqaReceivedTempC;
    }

    public Boolean getEqaIntegrityOk() {
        return eqaIntegrityOk;
    }

    public void setEqaIntegrityOk(Boolean eqaIntegrityOk) {
        this.eqaIntegrityOk = eqaIntegrityOk;
    }

    public String getEqaIntegrityNotes() {
        return eqaIntegrityNotes;
    }

    public void setEqaIntegrityNotes(String eqaIntegrityNotes) {
        this.eqaIntegrityNotes = eqaIntegrityNotes;
    }

    public String getEqaShippingBoxId() {
        return eqaShippingBoxId;
    }

    public void setEqaShippingBoxId(String eqaShippingBoxId) {
        this.eqaShippingBoxId = eqaShippingBoxId;
    }

    /**
     * Update consent fields from form data. When consent is provided (true), use
     * the user-supplied audit fields from the form. When consent is explicitly
     * withdrawn (false), clear all consent fields. When the form omits the consent
     * section entirely (consentGiven == null) on an update, preserve the persisted
     * values rather than wiping the existing consent record.
     */
    private void updateConsentFieldsWithAudit(Sample sample, SampleOrderItem sampleOrder) {
        Boolean consentGiven = sampleOrder.getConsentGiven();
        String consentFormReference = sampleOrder.getConsentFormReference();
        String consentRecordedAt = sampleOrder.getConsentRecordedAt();
        String consentRecordedBy = sampleOrder.getConsentRecordedBy();

        // On update, null consentGiven means the form did not include the consent
        // section; leave the persisted values alone. On a new sample, fall through
        // and default to "no consent recorded".
        if (consentGiven == null && sample.getId() != null) {
            return;
        }

        if (Boolean.TRUE.equals(consentGiven)) {
            // Consent provided - set fields from form data
            sample.setConsentGiven(true);
            sample.setConsentFormReference(consentFormReference);

            // Use form-supplied audit fields
            if (consentRecordedAt != null && !consentRecordedAt.trim().isEmpty()) {
                java.sql.Date parsedDate = DateUtil.convertStringDateToSqlDate(consentRecordedAt);
                sample.setConsentRecordedAt(new java.sql.Timestamp(parsedDate.getTime()));
            } else {
                sample.setConsentRecordedAt(null);
            }

            sample.setConsentRecordedBy(consentRecordedBy);
        } else {
            // Consent withdrawn or not provided - clear all fields
            sample.setConsentGiven(false);
            sample.setConsentFormReference(null);
            sample.setConsentRecordedAt(null);
            sample.setConsentRecordedBy(null);
        }
    }

    private String cancelReason;

    public String getCancelReason() {
        return cancelReason;
    }

    public void setCancelReason(String cancelReason) {
        this.cancelReason = cancelReason;
    }
}
