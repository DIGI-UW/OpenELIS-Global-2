package org.openelisglobal.orderentry.controller.rest;

import java.util.LinkedHashMap;
import java.util.Map;
import org.apache.commons.validator.GenericValidator;
import org.openelisglobal.common.rest.BaseRestController;
import org.openelisglobal.notification.service.TestNotificationConfigService;
import org.openelisglobal.notification.valueholder.TestNotificationConfig.PatientMessages;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * OGC-1506 FR-F3, FR-F4: the Patient messages setting of the tests on an order,
 * read by order entry so the block can show it, start "Include the result" from
 * it and disable that box for a test the lab sends to patients as a ready
 * notice only. Changing the setting stays in the Test Catalog, for those who
 * configure tests.
 */
@RestController
@RequestMapping("/rest/order/patient-message-settings")
@PreAuthorize("hasAnyRole('RECEPTION', 'ADMIN')")
public class PatientMessageSettingsRestController extends BaseRestController {

    static final int MAX_TESTS = 200;

    private final TestNotificationConfigService testNotificationConfigService;

    public PatientMessageSettingsRestController(TestNotificationConfigService testNotificationConfigService) {
        this.testNotificationConfigService = testNotificationConfigService;
    }

    /**
     * Each listed test's setting by test id, as {@code {"12": "BY_DEFAULT"}}. Ids
     * that are not numbers are left out, and so is anything past the first
     * {@value #MAX_TESTS} ids. A test with no setting of its own reads as
     * ON_REQUEST, the default.
     */
    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public Map<String, String> settings(@RequestParam(name = "testIds", required = false) String testIds) {
        Map<String, String> settings = new LinkedHashMap<>();
        if (GenericValidator.isBlankOrNull(testIds)) {
            return settings;
        }
        for (String part : testIds.split(",")) {
            String testId = part.trim();
            if (settings.size() >= MAX_TESTS) {
                break;
            }
            if (!GenericValidator.isInt(testId) || settings.containsKey(testId)) {
                continue;
            }
            PatientMessages setting = testNotificationConfigService.getPatientMessages(testId);
            settings.put(testId, (setting == null ? PatientMessages.ON_REQUEST : setting).name());
        }
        return settings;
    }
}
