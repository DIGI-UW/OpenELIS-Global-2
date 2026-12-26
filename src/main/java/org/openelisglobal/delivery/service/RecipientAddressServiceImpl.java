package org.openelisglobal.delivery.service;

import org.apache.commons.validator.GenericValidator;
import org.openelisglobal.notification.valueholder.NotificationChannel;
import org.openelisglobal.notification.valueholder.NotificationRecipientType;
import org.openelisglobal.patient.valueholder.Patient;
import org.openelisglobal.provider.valueholder.Provider;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.samplehuman.service.SampleHumanService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RecipientAddressServiceImpl implements RecipientAddressService {

    @Autowired
    private SampleService sampleService;
    @Autowired
    private SampleHumanService sampleHumanService;

    @Override
    @Transactional(readOnly = true)
    public String currentAddress(String referenceAccession, NotificationRecipientType recipientType,
            NotificationChannel channel) {
        if (GenericValidator.isBlankOrNull(referenceAccession) || recipientType == null) {
            return null;
        }
        Sample sample = sampleService.getSampleByAccessionNumber(referenceAccession);
        if (sample == null) {
            return null;
        }
        switch (recipientType) {
        case PATIENT:
            Patient patient = sampleHumanService.getPatientForSample(sample);
            return patient == null ? null : RecipientAddresses.patientAddress(patient.getPerson(), channel);
        case ORDERING_PROVIDER:
            Provider provider = sampleHumanService.getProviderForSample(sample);
            return provider == null ? null : RecipientAddresses.providerAddress(provider.getPerson(), channel);
        default:
            return null;
        }
    }

    @Override
    @Transactional(readOnly = true)
    public boolean recipientTurnedOff(String referenceAccession, NotificationRecipientType recipientType) {
        if (GenericValidator.isBlankOrNull(referenceAccession)
                || recipientType != NotificationRecipientType.ORDERING_PROVIDER) {
            return false;
        }
        Sample sample = sampleService.getSampleByAccessionNumber(referenceAccession);
        Provider provider = sample == null ? null : sampleHumanService.getProviderForSample(sample);
        return provider != null && provider.wasDeactivated();
    }
}
