package org.openelisglobal.sample.service;

import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.apache.commons.lang3.ObjectUtils;
import org.apache.commons.lang3.StringUtils;
import org.openelisglobal.address.service.AddressPartService;
import org.openelisglobal.address.service.PersonAddressService;
import org.openelisglobal.address.valueholder.PersonAddress;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.common.services.StatusService.OrderStatus;
import org.openelisglobal.common.services.StatusService.SampleStatus;
import org.openelisglobal.common.services.TableIdService;
import org.openelisglobal.common.util.DateUtil;
import org.openelisglobal.common.util.IsoDateNormalizer;
import org.openelisglobal.common.util.validator.GenericValidator;
import org.openelisglobal.observationhistory.service.ObservationHistoryService;
import org.openelisglobal.observationhistory.service.ObservationHistoryServiceImpl.ObservationType;
import org.openelisglobal.observationhistory.valueholder.ObservationHistory;
import org.openelisglobal.observationhistory.valueholder.ObservationHistory.ValueType;
import org.openelisglobal.observationhistorytype.service.ObservationHistoryTypeService;
import org.openelisglobal.observationhistorytype.valueholder.ObservationHistoryType;
import org.openelisglobal.organization.service.OrganizationService;
import org.openelisglobal.patient.service.PatientService;
import org.openelisglobal.patient.valueholder.Patient;
import org.openelisglobal.patientidentity.service.PatientIdentityService;
import org.openelisglobal.patientidentity.valueholder.PatientIdentity;
import org.openelisglobal.patientidentitytype.util.PatientIdentityTypeMap;
import org.openelisglobal.person.service.PersonService;
import org.openelisglobal.person.valueholder.Person;
import org.openelisglobal.provider.service.ProviderService;
import org.openelisglobal.provider.valueholder.Provider;
import org.openelisglobal.requester.service.SampleRequesterService;
import org.openelisglobal.requester.valueholder.SampleRequester;
import org.openelisglobal.sample.form.SampleTbEntryForm;
import org.openelisglobal.sample.valueholder.OrderPriority;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.samplehuman.service.SampleHumanService;
import org.openelisglobal.samplehuman.valueholder.SampleHuman;
import org.openelisglobal.sampleitem.service.SampleItemService;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.openelisglobal.sampleorganization.service.SampleOrganizationService;
import org.openelisglobal.sampleorganization.valueholder.SampleOrganization;
import org.openelisglobal.test.service.TestSectionService;
import org.openelisglobal.test.service.TestService;
import org.openelisglobal.test.valueholder.Test;
import org.openelisglobal.typeofsample.service.TypeOfSampleService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TbSampleServiceImpl implements TbSampleService {

    private static final String DEFAULT_ANALYSIS_TYPE = "MANUAL";

    @Autowired
    private TestSectionService testSectionService;
    @Autowired
    private ObservationHistoryService observationHistoryService;
    @Autowired
    private ObservationHistoryTypeService observationHistoryTypeService;
    @Autowired
    private PersonService personService;
    @Autowired
    private PersonAddressService personAddressService;
    @Autowired
    private AddressPartService addressPartService;
    @Autowired
    private PatientIdentityService patientIdentityService;
    @Autowired
    private PatientService patientService;
    @Autowired
    private ProviderService providerService;
    @Autowired
    private SampleService sampleService;
    @Autowired
    private SampleHumanService sampleHumanService;
    @Autowired
    private SampleItemService sampleItemService;
    @Autowired
    private TypeOfSampleService typeOfSampleService;
    @Autowired
    private AnalysisService analysisService;
    @Autowired
    private TestService testService;
    @Autowired
    private OrganizationService organizationService;
    @Autowired
    private SampleOrganizationService sampleOrganizationService;
    @Autowired
    private IStatusService statusService;
    @Autowired
    private SampleRequesterService sampleRequesterService;

    @Transactional
    @Override
    public boolean persistTbData(SampleTbEntryForm form, HttpServletRequest request) {
        boolean isOK = false;
        try {
            String patientId = persistPatientData(form).getId();
            createPatientIdentity(form, patientId);
            String sampleId = persistSampleData(form);
            persistSampleHumanData(form, sampleId, patientId);
            String sampleItemId = persistSampleItemData(form, sampleId);
            persistAnalysisData(form, sampleItemId);
            persistSampleOrganizationData(form, sampleId);
            persistRequesterData(form, sampleId);
            persistObservations(form, sampleId, patientId);
            isOK = true;
        } catch (Exception e) {
            isOK = false;
            throw e;
        }
        return isOK;
    }

    /**
     * The TB answers, and the request date as order entry keeps it (an ISO date in
     * the {@code requestDate} observation, none when the form has no date), which
     * Modify Order and the reports' ordered date read. A resave updates each one in
     * place, with its history.
     */
    List<String> persistObservations(SampleTbEntryForm formData, String sampleId, String patientId) {
        List<ObservationHistory> existingList = observationHistoryService.getObservationHistoriesBySampleId(sampleId);
        Map<String, ObservationHistory> existingByType = new HashMap<>();
        if (existingList != null) {
            for (ObservationHistory obs : existingList) {
                if (obs.getObservationHistoryTypeId() != null) {
                    existingByType.put(obs.getObservationHistoryTypeId(), obs);
                }
            }
        }

        List<String> resultIds = new ArrayList<>();
        persistObservation("TbOrderReason", ValueType.DICTIONARY, formData.getTbOrderReason(), formData.getSysUserId(),
                sampleId, patientId, existingByType, resultIds);
        persistObservation("TbDiagnosticReason", ValueType.DICTIONARY, formData.getTbDiagnosticReason(),
                formData.getSysUserId(), sampleId, patientId, existingByType, resultIds);
        persistObservation("TbFollowupReason", ValueType.DICTIONARY, formData.getTbFollowupReason(),
                formData.getSysUserId(), sampleId, patientId, existingByType, resultIds);
        persistObservation("TbSampleAspects", ValueType.DICTIONARY, formData.getTbAspect(), formData.getSysUserId(),
                sampleId, patientId, existingByType, resultIds);
        persistObservation("TbFollowupReasonPeriodLine1", ValueType.LITERAL, formData.getTbFollowupPeriodLine1(),
                formData.getSysUserId(), sampleId, patientId, existingByType, resultIds);
        persistObservation("TbFollowupReasonPeriodLine2", ValueType.LITERAL, formData.getTbFollowupPeriodLine2(),
                formData.getSysUserId(), sampleId, patientId, existingByType, resultIds);
        persistObservation("TbAnalysisMethod", ValueType.DICTIONARY, formData.getSelectedTbMethod(),
                formData.getSysUserId(), sampleId, patientId, existingByType, resultIds);
        if (!GenericValidator.isBlankOrNull(formData.getRequestDate())) {
            persistObservation(ObservationType.REQUEST_DATE.getDatabaseName(), ValueType.LITERAL,
                    IsoDateNormalizer.toIso(formData.getRequestDate()), formData.getSysUserId(), sampleId, patientId,
                    existingByType, resultIds);
        }
        return resultIds;
    }

    private void persistObservation(String typeName, ValueType valueType, String value, String sysUserId,
            String sampleId, String patientId, Map<String, ObservationHistory> existingByType, List<String> resultIds) {
        String typeId = getObservationHistoryTypeId(typeName);
        if (typeId == null) {
            return;
        }
        ObservationHistory existing = existingByType.get(typeId);
        if (existing != null) {
            ObservationHistory storedObservation = observationHistoryService.getStoredCopy(existing.getId());
            existing.setPatientId(patientId);
            existing.setSysUserId(sysUserId);
            existing.setValueType(valueType);
            existing.setValue(value);
            resultIds.add(observationHistoryService.updateAgainst(existing, storedObservation).getId());
        } else {
            ObservationHistory obs = new ObservationHistory();
            obs.setSampleId(sampleId);
            obs.setPatientId(patientId);
            obs.setLastupdated(DateUtil.getNowAsTimestamp());
            obs.setSysUserId(sysUserId);
            obs.setValueType(valueType);
            obs.setValue(value);
            obs.setObservationHistoryTypeId(typeId);
            resultIds.add(observationHistoryService.insert(obs));
        }
    }

    private Patient persistPatientData(SampleTbEntryForm formData) {
        Patient oldPatient = null;
        if (!GenericValidator.isBlankOrNull(formData.getTbSubjectNumber())) {
            oldPatient = patientService.getByExternalId(formData.getTbSubjectNumber());
        }
        if (ObjectUtils.isEmpty(oldPatient)) {
            Patient patient = new Patient();
            patient.setPerson(createPersonAndAddress(formData));
            patient.setExternalId(formData.getTbSubjectNumber());
            patient.setNationalId(formData.getTbSubjectNumber());
            patient.setBirthDateForDisplay(formData.getPatientBirthDate());
            patient.setBirthDate(DateUtil.convertStringDateToTruncatedTimestamp(formData.getPatientBirthDate()));
            patient.setGender(formData.getPatientGender());
            patient.setSysUserId(formData.getSysUserId());
            patient.setId(patientService.insert(patient));
            return patient;
        } else {
            Patient storedPatient = new Patient();
            storedPatient.setId(oldPatient.getId());
            patientService.getData(storedPatient);
            oldPatient.setPerson(updatePatientPerson(oldPatient.getPerson(), formData));
            oldPatient.setBirthDateForDisplay(formData.getPatientBirthDate());
            oldPatient.setBirthDate(DateUtil.convertStringDateToTimestamp(formData.getPatientBirthDate() + " 00:00"));
            oldPatient.setGender(formData.getPatientGender());
            oldPatient.setSysUserId(formData.getSysUserId());
            return patientService.updateAgainst(oldPatient, storedPatient);
        }
    }

    // create a new Person
    private Person createPersonAndAddress(SampleTbEntryForm formData) {
        Person person = new Person();
        person.setFirstName(formData.getPatientFirstName());
        person.setLastName(formData.getPatientLastName());
        person.setLastupdatedFields();
        person.setSysUserId(formData.getSysUserId());
        String personId = personService.insert(person);
        person.setId(personId);
        createPersonAddresses(formData, personId);
        return person;
    }

    /**
     * Updates the patient's own person with the form's names, recording the old
     * names in its history, and saves the form's phone and street on that person
     * (person addresses keep no history). A patient without a person gets a new
     * one.
     */
    private Person updatePatientPerson(Person person, SampleTbEntryForm formData) {
        if (person == null || person.getId() == null) {
            return createPersonAndAddress(formData);
        }
        Person storedPerson = new Person();
        storedPerson.setId(person.getId());
        personService.getData(storedPerson);
        person.setFirstName(formData.getPatientFirstName());
        person.setLastName(formData.getPatientLastName());
        person.setSysUserId(formData.getSysUserId());
        Person updatedPerson = personService.updateAgainst(person, storedPerson);
        createPersonAddresses(formData, updatedPerson.getId());
        return updatedPerson;
    }

    /**
     * The sample's current provider when the form names the same person, otherwise
     * a new provider for the names on the form.
     */
    private String providerIdFor(String currentProviderId, SampleTbEntryForm formData) {
        if (currentProviderId != null) {
            Person currentPerson = providerService.get(currentProviderId).getPerson();
            if (currentPerson != null
                    && StringUtils.equals(StringUtils.trimToNull(currentPerson.getFirstName()),
                            StringUtils.trimToNull(formData.getProviderFirstName()))
                    && StringUtils.equals(StringUtils.trimToNull(currentPerson.getLastName()),
                            StringUtils.trimToNull(formData.getProviderLastName()))) {
                return currentProviderId;
            }
        }
        return createPersonAndProvider(formData);
    }

    // create a new Person
    private String createPatientIdentity(SampleTbEntryForm formData, String patientId) {
        String typeID = PatientIdentityTypeMap.getInstance().getIDForType("SUBJECT");
        PatientIdentity patientIdentity = patientIdentityService.getPatitentIdentityForPatientAndType(patientId,
                typeID);
        if (ObjectUtils.isEmpty(patientIdentity)) {
            patientIdentity = new PatientIdentity();
            patientIdentity.setPatientId(patientId);
            patientIdentity.setIdentityData(formData.getTbSubjectNumber());
            patientIdentity.setLastupdated(DateUtil.getNowAsTimestamp());
            patientIdentity.setIdentityTypeId(typeID);
            return patientIdentityService.insert(patientIdentity);
        } else {
            return patientIdentity.getId();
        }
    }

    private String createPersonAndProvider(SampleTbEntryForm formData) {
        Person person = new Person();
        person.setFirstName(formData.getProviderFirstName());
        person.setLastName(formData.getProviderLastName());
        person.setLastupdatedFields();
        person.setSysUserId(formData.getSysUserId());
        String personId = personService.insert(person);
        person.setId(personId);
        Provider provider = new Provider();
        provider.setPerson(person);
        provider.setLastupdated(DateUtil.getNowAsTimestamp());
        return providerService.insert(provider);
    }

    // create a new Person
    private void createPersonAddresses(SampleTbEntryForm formData, String personId) {
        // define addresses
        List<PersonAddress> existingAddresses = personAddressService.getAddressPartsByPersonId(personId);
        if (ObjectUtils.isEmpty(existingAddresses)) {
            PersonAddress patientPhone = new PersonAddress();
            patientPhone.setPersonId(personId);
            patientPhone.setAddressPartId(addressPartService.getAddresPartByName("phone").getId());
            patientPhone.setType("T");
            patientPhone.setValue(formData.getPatientPhone());
            patientPhone.setSysUserId(formData.getSysUserId());
            patientPhone.setLastupdatedFields();
            personAddressService.insert(patientPhone);
            PersonAddress patientStreetAddress = new PersonAddress();
            patientStreetAddress.setPersonId(personId);
            patientStreetAddress.setAddressPartId(addressPartService.getAddresPartByName("street").getId());
            patientStreetAddress.setType("T");
            patientStreetAddress.setValue(formData.getPatientAddress());
            patientStreetAddress.setSysUserId(formData.getSysUserId());
            patientStreetAddress.setLastupdatedFields();
            personAddressService.insert(patientStreetAddress);
        } else {
            // update adresses
            existingAddresses.forEach(address -> {
                if (address.getAddressPartId().equals(addressPartService.getAddresPartByName("phone").getId())) {
                    address.setValue(formData.getPatientPhone());
                }
                if (address.getAddressPartId().equals(addressPartService.getAddresPartByName("street").getId())) {
                    address.setValue(formData.getPatientAddress());
                }
                personAddressService.update(address);
            });
        }
    }

    String persistSampleData(SampleTbEntryForm formData) {
        if (ObjectUtils.isEmpty(formData.getSampleId())) {
            // create a new Sample
            Sample sample = new Sample();
            sample.setAccessionNumber(formData.getLabNo());
            sample.setCollectionDateForDisplay(formData.getRequestDate());
            sample.setCollectionDate(DateUtil.convertStringDateToTruncatedTimestamp(formData.getRequestDate()));
            sample.setReceivedDateForDisplay(formData.getReceivedDate());
            sample.setReceivedDate(DateUtil.convertStringDateToSqlDate(formData.getReceivedDate()));
            sample.setEnteredDate(DateUtil.getNowAsSqlDate());
            sample.setDomain("H");
            sample.setSysUserId(formData.getSysUserId());
            sample.setLastupdated(DateUtil.getNowAsTimestamp());
            sample.setStatusId(statusService.getStatusID(OrderStatus.Entered));
            sample.setPriority(OrderPriority.ROUTINE);
            return sampleService.insert(sample);
        } else {
            // update
            Sample sample = sampleService.get(formData.getSampleId());
            if (sample == null) {
                throw new LIMSRuntimeException("Sample not found for id: " + formData.getSampleId());
            }
            Sample storedSample = sampleService.getStoredCopy(sample.getId());
            sample.setCollectionDateForDisplay(formData.getRequestDate());
            sample.setCollectionDate(DateUtil.convertStringDateToTruncatedTimestamp(formData.getRequestDate()));
            sample.setReceivedDateForDisplay(formData.getReceivedDate());
            sample.setReceivedDate(DateUtil.convertStringDateToSqlDate(formData.getReceivedDate()));
            sample.setEnteredDate(DateUtil.getNowAsSqlDate());
            sample.setSysUserId(formData.getSysUserId());
            sample.setPriority(OrderPriority.ROUTINE);
            return sampleService.updateAgainst(sample, storedSample).getId();
        }
    }

    String persistSampleHumanData(SampleTbEntryForm formData, String sampleId, String patientId) {
        if (ObjectUtils.isNotEmpty(formData.getSampleId())) {
            SampleHuman lookup = new SampleHuman();
            lookup.setSampleId(sampleId != null ? sampleId : formData.getSampleId());
            SampleHuman existing = sampleHumanService.getDataBySample(lookup);
            if (existing != null && existing.getId() != null) {
                String providerId = providerIdFor(existing.getProviderId(), formData);
                SampleHuman storedSampleHuman = new SampleHuman();
                storedSampleHuman.setId(existing.getId());
                sampleHumanService.getData(storedSampleHuman);
                existing.setPatientId(patientId);
                existing.setProviderId(providerId);
                existing.setSysUserId(formData.getSysUserId());
                return sampleHumanService.updateAgainst(existing, storedSampleHuman).getId();
            }
        }
        SampleHuman sampleHuman = new SampleHuman();
        sampleHuman.setSampleId(sampleId);
        sampleHuman.setPatientId(patientId);
        sampleHuman.setLastupdated(DateUtil.getNowAsTimestamp());
        sampleHuman.setSysUserId(formData.getSysUserId());
        sampleHuman.setProviderId(createPersonAndProvider(formData));
        return sampleHumanService.insert(sampleHuman);
    }

    String persistSampleItemData(SampleTbEntryForm formData, String sampleId) {
        SampleItem item = new SampleItem();
        if (!ObjectUtils.isEmpty(sampleId)) {
            List<SampleItem> oldSampleItems = sampleItemService.getSampleItemsBySampleId(sampleId);
            if (!ObjectUtils.isEmpty(oldSampleItems)) {
                SampleItem oldSampleItem = oldSampleItems.get(0);
                SampleItem storedItem = sampleItemService.getStoredCopy(oldSampleItem.getId());
                oldSampleItem.setSample(sampleService.get(sampleId));
                oldSampleItem.setSysUserId(formData.getSysUserId());
                oldSampleItem.setTypeOfSample(typeOfSampleService.get(formData.getTbSpecimenNature()));
                return sampleItemService.updateAgainst(oldSampleItem, storedItem).getId();
            }
        }
        item.setSample(sampleService.get(sampleId));
        item.setLastupdated(DateUtil.getNowAsTimestamp());
        item.setTypeOfSample(typeOfSampleService.get(formData.getTbSpecimenNature()));
        item.setStatusId(statusService.getStatusID(SampleStatus.Entered));
        item.setSortOrder(Integer.toString(1));
        item.setSysUserId(formData.getSysUserId());
        return sampleItemService.insert(item);
    }

    List<String> persistAnalysisData(SampleTbEntryForm formData, String sampleItemId) {
        List<Analysis> analysisItems = new ArrayList<Analysis>();
        if (formData.getNewSelectedTests() != null) {
            Set<String> orderedTestIds = activeTestIdsOn(sampleItemService.get(sampleItemId));
            for (String testId : formData.getNewSelectedTests()) {
                if (!orderedTestIds.add(testId)) {
                    continue;
                }
                Analysis analysis = new Analysis();
                Test test = testService.get(testId);
                SampleItem sampleItem = sampleItemService.get(sampleItemId);
                analysis.setSampleItem(sampleItem);
                analysis.setTest(test);
                analysis.setRevision("0");
                analysis.setTestSection(testSectionService.getTestSectionByName("TB"));
                analysis.setEnteredDate(DateUtil.getNowAsTimestamp());
                analysis.setIsReportable(test.getIsReportable());
                analysis.setAnalysisType(DEFAULT_ANALYSIS_TYPE);
                analysis.setStartedDate(DateUtil.getNowAsTimestamp());
                analysis.setStatusId(statusService.getStatusID(AnalysisStatus.NotStarted));
                analysis.setSysUserId(formData.getSysUserId());
                analysis.setFhirUuid(UUID.randomUUID());
                analysis.setSampleTypeName(typeOfSampleService.get(formData.getTbSpecimenNature()).getDescription());
                analysisItems.add(analysis);
            }
        }
        return analysisService.insertAll(analysisItems);
    }

    /**
     * The tests already ordered on the item and neither cancelled nor rejected, so
     * a resave of the same form does not order them again.
     */
    private Set<String> activeTestIdsOn(SampleItem sampleItem) {
        Set<String> testIds = new HashSet<>();
        if (sampleItem == null || sampleItem.getId() == null) {
            return testIds;
        }
        Set<String> inactiveStatusIds = new HashSet<>(Arrays.asList(statusService.getStatusID(AnalysisStatus.Canceled),
                statusService.getStatusID(AnalysisStatus.SampleRejected)));
        for (Analysis analysis : analysisService.getAnalysesBySampleItemsExcludingByStatusIds(sampleItem,
                inactiveStatusIds)) {
            if (analysis.getTest() != null) {
                testIds.add(analysis.getTest().getId());
            }
        }
        return testIds;
    }

    String persistSampleOrganizationData(SampleTbEntryForm formData, String sampleId) {
        if (ObjectUtils.isNotEmpty(formData.getSampleId())) {
            Sample sample = sampleService.get(formData.getSampleId());
            SampleOrganization existing = sample != null ? sampleOrganizationService.getDataBySample(sample) : null;
            if (existing != null && existing.getId() != null) {
                SampleOrganization storedOrganization = new SampleOrganization();
                storedOrganization.setId(existing.getId());
                sampleOrganizationService.getData(storedOrganization);
                existing.setSysUserId(formData.getSysUserId());
                existing.setSample(sampleService.get(sampleId));
                existing.setOrganization(organizationService.get(formData.getReferringSiteCode()));
                return sampleOrganizationService.updateAgainst(existing, storedOrganization).getId();
            }
        }
        SampleOrganization sampleOrganization = new SampleOrganization();
        sampleOrganization.setLastupdated(DateUtil.getNowAsTimestamp());
        sampleOrganization.setSysUserId(formData.getSysUserId());
        sampleOrganization.setSample(sampleService.get(sampleId));
        sampleOrganization.setOrganization(organizationService.get(formData.getReferringSiteCode()));
        return sampleOrganizationService.insert(sampleOrganization);
    }

    /**
     * Links the sample to its referring site and its provider the way order entry
     * does, so Modify Order and the order audit trail read them: an organization
     * requester row for the site and a provider requester row holding the
     * provider's person. A resave moves the site row Modify Order reads (the one
     * whose organization is a referring clinic) and the provider row, recording the
     * change in their history; a department row stays.
     */
    void persistRequesterData(SampleTbEntryForm formData, String sampleId) {
        List<SampleRequester> requesters = sampleRequesterService.getRequestersForSampleId(sampleId);
        Sample sample = sampleService.get(sampleId);
        String siteId = formData.getReferringSiteCode();
        if (!GenericValidator.isBlankOrNull(siteId)) {
            long organizationTypeId = TableIdService.getInstance().ORGANIZATION_REQUESTER_TYPE_ID;
            boolean linked = requesters.stream()
                    .anyMatch(requester -> requester.getRequesterTypeId() == organizationTypeId
                            && String.valueOf(requester.getRequesterId()).equals(siteId));
            if (!linked) {
                SampleRequester currentSite = sampleService.getOrganizationSampleRequester(sample,
                        TableIdService.getInstance().REFERRING_ORG_TYPE_ID);
                linkRequester(currentSite, organizationTypeId, siteId, sampleId, formData.getSysUserId());
            }
        }
        Provider provider = sampleHumanService.getProviderForSample(sample);
        if (provider != null && provider.getPerson() != null && provider.getPerson().getId() != null) {
            long providerTypeId = TableIdService.getInstance().PROVIDER_REQUESTER_TYPE_ID;
            SampleRequester current = requesters.stream()
                    .filter(requester -> requester.getRequesterTypeId() == providerTypeId).findFirst().orElse(null);
            if (current == null || !String.valueOf(current.getRequesterId()).equals(provider.getPerson().getId())) {
                linkRequester(current, providerTypeId, provider.getPerson().getId(), sampleId, formData.getSysUserId());
            }
        }
    }

    private void linkRequester(SampleRequester existing, long typeId, String requesterId, String sampleId,
            String sysUserId) {
        if (existing == null) {
            SampleRequester requester = new SampleRequester();
            requester.setSampleId(Long.parseLong(sampleId));
            requester.setRequesterTypeId(typeId);
            requester.setRequesterId(requesterId);
            requester.setSysUserId(sysUserId);
            sampleRequesterService.insert(requester);
            return;
        }
        SampleRequester storedState = new SampleRequester();
        storedState.setId(existing.getId());
        storedState.setSampleId(existing.getSampleId());
        storedState.setRequesterTypeId(existing.getRequesterTypeId());
        storedState.setRequesterId(existing.getRequesterId());
        storedState.setLastupdated(existing.getLastupdated());
        existing.setRequesterId(requesterId);
        existing.setSysUserId(sysUserId);
        sampleRequesterService.updateAgainst(existing, storedState);
    }

    private String getObservationHistoryTypeId(String name) {
        ObservationHistoryType oht;
        oht = observationHistoryTypeService.getByName(name);
        if (oht != null) {
            return oht.getId();
        }
        return null;
    }
}
