package org.openelisglobal.sample.controller.rest;

import org.openelisglobal.AppTestConfig;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

@Configuration
@Import(AppTestConfig.class)
public class SamplePatientEntryTestConfig {
    // No additional beans; just imports the shared test config for this integration
    // test.
}
