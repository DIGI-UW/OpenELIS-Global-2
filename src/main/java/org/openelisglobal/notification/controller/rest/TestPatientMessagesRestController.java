package org.openelisglobal.notification.controller.rest;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.openelisglobal.common.rest.BaseRestController;
import org.openelisglobal.common.util.ControllerUtills;
import org.openelisglobal.notification.service.TestNotificationConfigService;
import org.openelisglobal.notification.valueholder.TestNotificationConfig.PatientMessages;
import org.openelisglobal.test.service.TestService;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * OGC-1506 FR-F4: a test's Patient messages setting, read and set from the Test
 * Catalog. It says whether messages to patients about the test may include the
 * result: NOTICE_ONLY, ON_REQUEST (the default) or BY_DEFAULT. Setting it is
 * test configuration, so it belongs to the same users as the test's alert
 * rules.
 */
@RestController
@RequestMapping("/rest/test-catalog/{testId}/patient-messages")
@PreAuthorize("hasRole('ADMIN')")
public class TestPatientMessagesRestController extends BaseRestController {

    private final TestNotificationConfigService testNotificationConfigService;

    private final TestService testService;

    public TestPatientMessagesRestController(TestNotificationConfigService testNotificationConfigService,
            TestService testService) {
        this.testNotificationConfigService = testNotificationConfigService;
        this.testService = testService;
    }

    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public Map<String, String> get(@PathVariable String testId) {
        requireTest(testId);
        return body(testId, testNotificationConfigService.getPatientMessages(testId));
    }

    /**
     * Stores the setting sent as {@code {"patientMessages": "BY_DEFAULT"}}; a value
     * that is missing or not one of the three is a 400.
     */
    @PutMapping(consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public Map<String, String> save(@PathVariable String testId, @RequestBody PatientMessagesRequest body,
            HttpServletRequest request) {
        requireTest(testId);
        if (body == null || body.patientMessages() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "patientMessages is required: NOTICE_ONLY, ON_REQUEST or BY_DEFAULT");
        }
        return body(testId, testNotificationConfigService.savePatientMessages(testId, body.patientMessages(),
                ControllerUtills.getSysUserId(request)));
    }

    /** The body of a save: the new setting. */
    public record PatientMessagesRequest(PatientMessages patientMessages) {
    }

    private static Map<String, String> body(String testId, PatientMessages patientMessages) {
        return Map.of("testId", testId, "patientMessages", patientMessages.name());
    }

    private void requireTest(String testId) {
        if (testService.getTestById(testId) == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Test not found: " + testId);
        }
    }
}
