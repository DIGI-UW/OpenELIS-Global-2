package org.openelisglobal.common.rest.provider;

import java.util.List;
import org.apache.commons.validator.GenericValidator;
import org.openelisglobal.address.service.AddressPartService;
import org.openelisglobal.address.service.PersonAddressService;
import org.openelisglobal.address.valueholder.AddressPart;
import org.openelisglobal.address.valueholder.PersonAddress;
import org.openelisglobal.common.rest.provider.bean.PatientInfoBean;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.common.util.DateUtil;
import org.openelisglobal.patient.service.PatientContactService;
import org.openelisglobal.patient.service.PatientService;
import org.openelisglobal.patient.util.PatientUtil;
import org.openelisglobal.patient.valueholder.Patient;
import org.openelisglobal.patient.valueholder.PatientContact;
import org.openelisglobal.patientidentity.valueholder.PatientIdentity;
import org.openelisglobal.patientidentitytype.service.PatientIdentityTypeService;
import org.openelisglobal.patientidentitytype.util.PatientIdentityTypeMap;
import org.openelisglobal.patienttype.service.PatientPatientTypeService;
import org.openelisglobal.patienttype.valueholder.PatientType;
import org.openelisglobal.person.valueholder.Person;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;

@Controller
@RequestMapping(value = "/rest/")
@PreAuthorize("hasAnyRole('RECEPTION', 'RESULTS', 'VALIDATION', 'REPORTS', 'PATHOLOGIST', 'CYTOPATHOLOGIST', 'ADMIN')")
public class PatientSearchPopulateRestController {

    @Autowired
    PatientService patientService;

    @Autowired
    PatientContactService patientContactService;

    @Autowired
    AddressPartService addressPartService;

    @Autowired
    PersonAddressService personAddressService;

    @Autowired
    PatientPatientTypeService patientPatientTypeService;

    @Autowired
    PatientIdentityTypeService patientIdentityTypeService;

    @GetMapping(value = "patient-details", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public PatientInfoBean getPatientResults(@RequestParam String patientID) {

        if (!GenericValidator.isBlankOrNull(patientID)) {
            Patient patient = getPatientForID(patientID);
            if (patient != null) {
                return getPatientDetails(patient);
            }
        }
        return new PatientInfoBean();
    }

    private Patient getPatientForID(String patientID) {

        Patient patient = new Patient();
        patient.setId(patientID);

        patientService.getData(patient);
        if (patient.getId() == null) {
            return null;
        } else {
            return patient;
        }
    }

    private PatientInfoBean getPatientDetails(Patient patient) {
        String addressPartVillageId = null;
        String addressPartCommuneId = null;
        String addressPartDeptId = null;
        List<AddressPart> partList = addressPartService.getAll();
        for (AddressPart addressPart : partList) {
            if ("department".equals(addressPart.getPartName())) {
                addressPartDeptId = addressPart.getId();
            } else if ("commune".equals(addressPart.getPartName())) {
                addressPartCommuneId = addressPart.getId();
            } else if ("village".equals(addressPart.getPartName())) {
                addressPartVillageId = addressPart.getId();
            }
        }

        Person person = patient.getPerson();

        PatientIdentityTypeMap identityMap = PatientIdentityTypeMap.getInstance();

        List<PatientIdentity> identityList = PatientUtil.getIdentityListForPatient(patient.getId());
        List<PatientContact> patientContacts = patientContactService.getForPatient(patient.getId());

        String city = getAddress(person, addressPartVillageId);
        if (GenericValidator.isBlankOrNull(city)) {
            city = person.getCity();
        }
        String commune = getAddress(person, addressPartCommuneId);
        String dept = getAddress(person, addressPartDeptId);

        PatientInfoBean patientInfo = new PatientInfoBean();
        patientInfo.setPatientPK(patient.getId());
        patientInfo.setNationalId(patient.getNationalId());
        if (Boolean.TRUE.equals(patient.getIsMerged())) {
            patientInfo.setIsMerged(true);
            String primaryId = patient.getMergedIntoPatientId();
            patientInfo.setMergedIntoPatientId(primaryId);
            if (!GenericValidator.isBlankOrNull(primaryId)) {
                Patient primary = patientService.get(primaryId);
                if (primary != null) {
                    patientInfo.setMergedIntoNationalId(primary.getNationalId());
                }
            }
            if (patient.getMergeDate() != null) {
                patientInfo.setMergeDate(patient.getMergeDate().toString());
            }
        }
        patientInfo.setSTnumber(identityMap.getIdentityValue(identityList, "ST"));
        patientInfo.setSubjectNumber(identityMap.getIdentityValue(identityList, "SUBJECT"));
        patientInfo.setLastName(getLastNameForResponse(person));
        patientInfo.setFirstName(person.getFirstName());
        patientInfo.setMothersName(identityMap.getIdentityValue(identityList, "MOTHER"));
        patientInfo.setAka(identityMap.getIdentityValue(identityList, "AKA"));
        patientInfo.setStreetAddress(person.getStreetAddress());
        patientInfo.setCity(city);
        patientInfo.setPrimaryPhone(person.getPrimaryPhone());
        patientInfo.setEmail(person.getEmail());
        // GPS coordinates round-trip Person.gpsLatitude/Longitude (BigDecimal)
        // as plain strings so the edit form's initialValues can pre-fill them
        // (LO-01-01: previously the response omitted them entirely so the GPS
        // inputs re-opened blank for a patient whose GPS was already saved).
        if (person.getGpsLatitude() != null) {
            patientInfo.setGpsLatitude(person.getGpsLatitude().toPlainString());
        }
        if (person.getGpsLongitude() != null) {
            patientInfo.setGpsLongitude(person.getGpsLongitude().toPlainString());
        }
        patientInfo.setGender(patient.getGender());
        patientInfo.setPatientType(getPatientType(patient));
        patientInfo.setInsuranceNumber(identityMap.getIdentityValue(identityList, "INSURANCE"));
        patientInfo.setOccupation(identityMap.getIdentityValue(identityList, "OCCUPATION"));
        patientInfo.setCustomNotes(identityMap.getIdentityValue(identityList, "CUSTOM_NOTES"));
        patientInfo.setTargetDiseaseProgramme(identityMap.getIdentityValue(identityList, "DISEASE_PROGRAMME"));
        String format1 = "dd/MM/yyyy";
        String format2 = "MM/dd/yyyy";
        patientInfo.setBirthDateForDisplay(
                ConfigurationProperties.getInstance().getPropertyValue(Property.DEFAULT_DATE_LOCALE).equals("fr-FR")
                        ? DateUtil.formatStringDate(patient.getBirthDateForDisplay(), format1)
                        : DateUtil.formatStringDate(patient.getBirthDateForDisplay(), format2));
        patientInfo.setCommune(commune);
        patientInfo.setAddressDepartment(dept);
        patientInfo.setMothersInitial(identityMap.getIdentityValue(identityList, "MOTHERS_INITIAL"));
        patientInfo.setEducation(identityMap.getIdentityValue(identityList, "EDUCATION"));
        patientInfo.setMaritialStatus(identityMap.getIdentityValue(identityList, "MARITIAL"));
        patientInfo.setNationality(identityMap.getIdentityValue(identityList, "NATIONALITY"));
        patientInfo.setOtherNationality(identityMap.getIdentityValue(identityList, "OTHER NATIONALITY"));
        patientInfo.setHealthDistrict(identityMap.getIdentityValue(identityList, "HEALTH DISTRICT"));
        patientInfo.setHealthRegion(identityMap.getIdentityValue(identityList, "HEALTH REGION"));
        patientInfo.setGuid(identityMap.getIdentityValue(identityList, "GUID"));

        // Retrieve dynamic address hierarchy values (ADDRESS_HIERARCHY_0,
        // ADDRESS_HIERARCHY_1, etc.)
        for (int i = 0; i < 10; i++) {
            String identityTypeName = "ADDRESS_HIERARCHY_" + i;
            String value = getIdentityValueSafe(identityList, identityTypeName);
            if (value != null && !value.isEmpty()) {
                patientInfo.getAddressHierarchy().put("addressHierarchy_" + i, value);
            }
        }

        if (patientContacts.size() >= 1) {
            PatientContact contact = patientContacts.get(0);
            patientInfo.setPatientContact(contact);
        }

        if (patient.getLastupdated() != null) {
            patientInfo.setPatientLastUpdated(patient.getLastupdated().toString());
        }
        if (person.getLastupdated() != null) {
            patientInfo.setPersonLastUpdated(person.getLastupdated().toString());
        }
        return patientInfo;
    }

    private String getAddress(Person person, String addressPartId) {
        if (GenericValidator.isBlankOrNull(addressPartId)) {
            return "";
        }
        PersonAddress address = personAddressService.getByPersonIdAndPartId(person.getId(), addressPartId);

        return address != null ? address.getValue() : "";
    }

    /**
     * Fake the unknown patient by never return whatever happens to be in last name
     * field.
     *
     * @param person
     * @return
     */
    private String getLastNameForResponse(Person person) {
        if (PatientUtil.getUnknownPerson().getId().equals(person.getId())) {
            return null;
        } else {
            return person.getLastName();
        }
    }

    private String getPatientType(Patient patient) {
        PatientType patientType = patientPatientTypeService.getPatientTypeForPatient(patient.getId());
        return patientType != null ? patientType.getType() : null;
    }

    /**
     * Get identity value without auto-creating the identity type if it doesn't
     * exist. Returns empty string if not found.
     */
    private String getIdentityValueSafe(List<PatientIdentity> identityList, String typeName) {
        if (typeName == null || identityList == null) {
            return "";
        }
        try {
            var identityType = patientIdentityTypeService.getNamedIdentityType(typeName.toUpperCase());
            if (identityType == null) {
                return "";
            }
            String typeId = identityType.getId();
            for (PatientIdentity identity : identityList) {
                if (typeId.equals(identity.getIdentityTypeId())) {
                    String data = identity.getIdentityData();
                    return data != null ? data : "";
                }
            }
        } catch (Exception e) {
        }
        return "";
    }
}
