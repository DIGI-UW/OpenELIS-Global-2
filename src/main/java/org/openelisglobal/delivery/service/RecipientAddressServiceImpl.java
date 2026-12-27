package org.openelisglobal.delivery.service;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import org.apache.commons.validator.GenericValidator;
import org.hibernate.ObjectNotFoundException;
import org.openelisglobal.common.services.TableIdService;
import org.openelisglobal.distributionlist.service.DistributionListMemberService;
import org.openelisglobal.distributionlist.service.DistributionListService;
import org.openelisglobal.distributionlist.valueholder.DistributionList;
import org.openelisglobal.distributionlist.valueholder.DistributionListMember;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.notification.valueholder.NotificationChannel;
import org.openelisglobal.notification.valueholder.NotificationLog;
import org.openelisglobal.notification.valueholder.NotificationRecipientType;
import org.openelisglobal.organization.service.OrganizationService;
import org.openelisglobal.organization.valueholder.Organization;
import org.openelisglobal.patient.service.PatientService;
import org.openelisglobal.patient.valueholder.Patient;
import org.openelisglobal.provider.service.ProviderService;
import org.openelisglobal.provider.valueholder.Provider;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.samplehuman.service.SampleHumanService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RecipientAddressServiceImpl implements RecipientAddressService {

    @Autowired
    private SampleService sampleService;
    @Autowired
    private SampleHumanService sampleHumanService;
    @Lazy
    @Autowired
    private ProviderService providerService;
    @Lazy
    @Autowired
    private PatientService patientService;
    @Lazy
    @Autowired
    private DistributionListMemberService distributionListMemberService;
    @Lazy
    @Autowired
    private DistributionListService distributionListService;
    @Lazy
    @Autowired
    private OrganizationService organizationService;

    @Override
    @Transactional(readOnly = true)
    public String currentAddress(NotificationLog message, NotificationChannel channel) {
        if (message == null || message.getRecipientType() == null) {
            return null;
        }
        switch (message.getRecipientType()) {
        case PATIENT:
            Patient patient = patientOf(message);
            return patient == null ? null : RecipientAddresses.patientAddress(patient.getPerson(), channel);
        case ORDERING_PROVIDER:
            Provider provider = providerOf(message);
            return provider == null ? null : RecipientAddresses.providerAddress(provider.getPerson(), channel);
        case DISTRIBUTION_LIST:
            DistributionListMember member = memberOf(message);
            if (member == null) {
                return null;
            }
            return blankToNull(NotificationChannel.EMAIL.equals(channel) ? member.getEmail() : member.getPhone());
        case FACILITY:
            List<String> addresses = facilityAddresses(message, channel);
            return addresses.isEmpty() ? null : addresses.get(0);
        default:
            return null;
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<String> currentAddresses(NotificationLog message, NotificationChannel channel) {
        if (message != null && message.getRecipientType() == NotificationRecipientType.FACILITY) {
            return facilityAddresses(message, channel);
        }
        String address = currentAddress(message, channel);
        return address == null ? List.of() : List.of(address);
    }

    @Override
    @Transactional(readOnly = true)
    public String turnedOffReason(NotificationLog message) {
        if (message == null || message.getRecipientType() == null) {
            return null;
        }
        switch (message.getRecipientType()) {
        case ORDERING_PROVIDER:
            Provider provider = providerOf(message);
            return provider != null && provider.wasDeactivated() ? inactive(message) : null;
        case DISTRIBUTION_LIST:
            DistributionListMember member = memberOf(message);
            if (member == null) {
                return null;
            }
            if (Boolean.FALSE.equals(member.getActive())) {
                return inactive(message);
            }
            DistributionList list = find(() -> distributionListService.get(member.getListId()));
            return list != null && Boolean.FALSE.equals(list.getActive()) ? MessageUtil.getMessage(
                    "delivery.resend.listInactive", new Object[] { member.getName(), list.getName() }) : null;
        case FACILITY:
            Organization facility = facilityOf(message);
            return facility != null && "N".equals(facility.getIsActive()) ? inactive(message) : null;
        default:
            return null;
        }
    }

    private static String inactive(NotificationLog message) {
        return GenericValidator.isBlankOrNull(message.getRecipientDisplayName())
                ? MessageUtil.getMessage("delivery.resend.inactive.unnamed")
                : MessageUtil.getMessage("delivery.resend.inactive", message.getRecipientDisplayName());
    }

    /**
     * The provider the message was for; for a row written before that was kept, the
     * order's ordering provider.
     */
    private Provider providerOf(NotificationLog message) {
        if (!GenericValidator.isBlankOrNull(message.getRecipientRefId())) {
            return find(() -> providerService.get(message.getRecipientRefId()));
        }
        Sample sample = orderOf(message);
        return sample == null ? null : sampleHumanService.getProviderForSample(sample);
    }

    /**
     * The patient the message was for, or the patient that record was merged into;
     * for a row written before that was kept, the order's patient.
     */
    private Patient patientOf(NotificationLog message) {
        if (!GenericValidator.isBlankOrNull(message.getRecipientRefId())) {
            return survivorOf(find(() -> patientService.get(message.getRecipientRefId())));
        }
        Sample sample = orderOf(message);
        return sample == null ? null : sampleHumanService.getPatientForSample(sample);
    }

    /**
     * The patient a record now lives on. A merge keeps the merged-away record and
     * points it at the surviving one without re-pointing records merged into it
     * earlier, so each merge is followed in turn; a broken or circular chain stops
     * at the last record found.
     */
    private Patient survivorOf(Patient patient) {
        Set<String> seen = new HashSet<>();
        Patient current = patient;
        while (current != null && Boolean.TRUE.equals(current.getIsMerged())
                && !GenericValidator.isBlankOrNull(current.getMergedIntoPatientId()) && seen.add(current.getId())) {
            String survivorId = current.getMergedIntoPatientId();
            Patient survivor = find(() -> patientService.get(survivorId));
            if (survivor == null) {
                return current;
            }
            current = survivor;
        }
        return current;
    }

    /**
     * OGC-1506 FR-B1: the facility's report addresses today, with the report email
     * addresses of the order's ward when the ward is one of the facility's.
     */
    private List<String> facilityAddresses(NotificationLog message, NotificationChannel channel) {
        Organization facility = facilityOf(message);
        if (facility == null) {
            return List.of();
        }
        if (!NotificationChannel.EMAIL.equals(channel)) {
            String phone = RecipientAddresses.facilityPhone(facility);
            return phone == null ? List.of() : List.of(phone);
        }
        Sample sample = orderOf(message);
        Organization ward = sample == null ? null
                : sampleService.getOrganizationRequester(sample,
                        TableIdService.getInstance().REFERRING_ORG_DEPARTMENT_TYPE_ID);
        return RecipientAddresses.facilityEmails(facility, ward);
    }

    /**
     * The facility the message was for. A facility message written by anything but
     * an alert rule, such as an EQA follow-up to a typed address, names none.
     */
    private Organization facilityOf(NotificationLog message) {
        return GenericValidator.isBlankOrNull(message.getRecipientRefId()) ? null
                : find(() -> organizationService.get(message.getRecipientRefId()));
    }

    private DistributionListMember memberOf(NotificationLog message) {
        return GenericValidator.isBlankOrNull(message.getRecipientRefId()) ? null
                : find(() -> distributionListMemberService.get(message.getRecipientRefId()));
    }

    private Sample orderOf(NotificationLog message) {
        return GenericValidator.isBlankOrNull(message.getReferenceAccession()) ? null
                : sampleService.getSampleByAccessionNumber(message.getReferenceAccession());
    }

    private static <T> T find(Supplier<T> lookup) {
        try {
            return lookup.get();
        } catch (ObjectNotFoundException e) {
            return null;
        }
    }

    private static String blankToNull(String value) {
        return GenericValidator.isBlankOrNull(value) ? null : value.trim();
    }
}
