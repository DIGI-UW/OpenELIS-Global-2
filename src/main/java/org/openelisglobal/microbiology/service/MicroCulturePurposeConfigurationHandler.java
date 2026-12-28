package org.openelisglobal.microbiology.service;

import java.io.InputStream;
import org.openelisglobal.configuration.service.DomainConfigurationHandler;
import org.springframework.stereotype.Component;

@Component
public class MicroCulturePurposeConfigurationHandler implements DomainConfigurationHandler {

    public String getDomainName() {
        return "microbiology-culture-purposes";
    }

    public String getFileExtension() {
        return "csv";
    }

    public int getLoadOrder() {
        return 300;
    }

    public void processConfiguration(InputStream input, String fileName) throws Exception {
    }
}
