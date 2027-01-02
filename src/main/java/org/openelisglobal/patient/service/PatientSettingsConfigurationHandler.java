package org.openelisglobal.patient.service;

import java.io.InputStream;
import org.openelisglobal.configuration.service.DomainConfigurationHandler;
import org.openelisglobal.siteinformation.service.SiteInformationConfigurationHandler;
import org.springframework.stereotype.Component;

@Component
public class PatientSettingsConfigurationHandler implements DomainConfigurationHandler {
    private final SiteInformationConfigurationHandler settings;

    public PatientSettingsConfigurationHandler(SiteInformationConfigurationHandler settings) {
        this.settings = settings;
    }

    @Override
    public String getDomainName() {
        return "patient-settings";
    }

    @Override
    public String getFileExtension() {
        return "csv";
    }

    @Override
    public int getLoadOrder() {
        return 15;
    }

    @Override
    public void processConfiguration(InputStream input, String fileName) throws Exception {
        settings.processConfiguration(input, fileName);
    }
}
