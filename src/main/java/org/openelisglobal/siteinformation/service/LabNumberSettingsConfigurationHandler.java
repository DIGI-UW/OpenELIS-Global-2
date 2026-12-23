package org.openelisglobal.siteinformation.service;

import java.io.InputStream;
import org.openelisglobal.configuration.service.DomainConfigurationHandler;
import org.springframework.stereotype.Component;

/**
 * Loads the lab number settings file, which holds the template the CUSTOM lab
 * number format starts from. The values in the file are defaults: a row is
 * written only when it is missing, so the template an administrator saves on
 * Lab Number Management survives later loads.
 */
@Component
public class LabNumberSettingsConfigurationHandler implements DomainConfigurationHandler {
    private final SiteInformationConfigurationHandler settings;

    public LabNumberSettingsConfigurationHandler(SiteInformationConfigurationHandler settings) {
        this.settings = settings;
    }

    @Override
    public String getDomainName() {
        return "lab-number-settings";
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
