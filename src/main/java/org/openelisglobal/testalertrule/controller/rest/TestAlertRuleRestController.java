package org.openelisglobal.testalertrule.controller.rest;

import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.openelisglobal.common.rest.BaseRestController;
import org.openelisglobal.common.services.StaleSaveGuard;
import org.openelisglobal.common.util.ControllerUtills;
import org.openelisglobal.common.util.IdValuePair;
import org.openelisglobal.distributionlist.service.DistributionListService;
import org.openelisglobal.distributionlist.valueholder.DistributionList;
import org.openelisglobal.role.service.RoleService;
import org.openelisglobal.test.service.TestService;
import org.openelisglobal.test.valueholder.Test;
import org.openelisglobal.testalertrule.service.TestAlertRuleService;
import org.openelisglobal.testalertrule.valueholder.TestAlertRule;
import org.openelisglobal.testresultcomponent.service.TestResultComponentService;
import org.openelisglobal.typeofsample.service.TypeOfSampleService;
import org.openelisglobal.typeofsample.valueholder.TypeOfSample;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * OGC-949 / OGC-763 — create, list and update endpoints for per-test alert
 * rules, consumed by the v2 Alerts section (OGC-994..997). A rule is turned off
 * with an update that sets {@code enabled} to false and is never deleted
 * (OGC-1506 FR-E9), so this resource offers no DELETE.
 *
 * <p>
 * Authoring only: the rule's trigger, channels, recipients and
 * {@code acknowledgmentRequired} flag live here; delivery + message templates
 * are the shipped Notification system's responsibility. Base path stays in the
 * unified editor namespace; gated by {@code ROLE_ADMIN} (non-admins get 403),
 * matching the other Test Catalog editor controllers.
 */
@RestController
@RequestMapping("/rest/test-catalog/{testId}/alerts")
@PreAuthorize("hasRole('ADMIN')")
public class TestAlertRuleRestController extends BaseRestController {

    private static final Set<String> TRIGGER_TYPES = Set.of("ALL", "ABNORMAL", "CRITICAL", "SPECIFIC_VALUE",
            "COMPLIANCE_BREACH");

    private final TestAlertRuleService alertRuleService;

    private final TestService testService;

    private final RoleService roleService;

    private final TestResultComponentService testResultComponentService;

    private final TypeOfSampleService typeOfSampleService;

    private final DistributionListService distributionListService;

    public TestAlertRuleRestController(TestAlertRuleService alertRuleService, TestService testService,
            RoleService roleService, TestResultComponentService testResultComponentService,
            TypeOfSampleService typeOfSampleService, DistributionListService distributionListService) {
        this.alertRuleService = alertRuleService;
        this.testService = testService;
        this.roleService = roleService;
        this.testResultComponentService = testResultComponentService;
        this.typeOfSampleService = typeOfSampleService;
        this.distributionListService = distributionListService;
    }

    /**
     * The components a rule on this test may name, so the editor can offer them. A
     * single-component test returns its one component and the UI can stay simple; a
     * multi-component test has to be explicit about which measurement the rule is
     * about.
     */
    @GetMapping(value = "/components", produces = MediaType.APPLICATION_JSON_VALUE)
    public List<IdValuePair> components(@PathVariable String testId) {
        requireTest(testId);
        return testResultComponentService.getActiveComponentsByTestId(testId).stream()
                .map(c -> new IdValuePair(c.getId(), c.getLabel() == null ? c.getCode() : c.getLabel()))
                .collect(Collectors.toList());
    }

    /** The specimens this test runs on, for the rule's specimen scope. */
    @GetMapping(value = "/sample-types", produces = MediaType.APPLICATION_JSON_VALUE)
    public List<IdValuePair> sampleTypes(@PathVariable String testId) {
        requireTest(testId);
        return specimensOf(testId).stream().map(t -> new IdValuePair(t.getId(), t.getLocalizedName()))
                .collect(Collectors.toList());
    }

    /**
     * The test's specimens; the shared lookup answers null for a test with none.
     */
    private List<TypeOfSample> specimensOf(String testId) {
        List<TypeOfSample> specimens = typeOfSampleService.getTypeOfSampleForTest(testId);
        return specimens == null ? List.of() : specimens;
    }

    /**
     * Create/update payload for an alert rule.
     *
     * <p>
     * {@code id}, {@code testId} and {@code lastupdated} are server-managed but
     * deliberately declared so a client may round-trip the representation GET
     * returns (the REST norm for PUT). Their values are ignored on write — identity
     * comes from the path and the version from the database. Truly unknown fields
     * still fail deserialization: the contract stays explicit. {@code version} is
     * the token GET returned; an update sent with an older one is refused as stale
     * (OGC-1463).
     */
    public static class AlertRuleRequest {
        public String id;
        public String testId;
        public java.sql.Timestamp lastupdated;
        public String version;
        public String name;
        public Boolean enabled;
        public String triggerType;
        public String triggerValue;
        /** Result component the rule watches; null watches every component. */
        public String componentId;
        /** Specimen the rule watches; null watches every specimen. */
        public String sampleTypeId;
        public Boolean notifySms;
        public Boolean notifyEmail;
        public Boolean notifyOrderingPhysician;
        public Boolean notifyPatient;
        public Boolean notifyReferringFacility;
        public String notifyCustomPhone;
        public String notifyCustomEmail;
        public String notifyRoleId;
        public Boolean acknowledgmentRequired;
        /**
         * The distribution lists the rule alerts (OGC-1506 FR-E2). Null on an update
         * keeps the rule's lists as they are; an empty list removes them all.
         */
        public List<String> distributionListIds;
        /**
         * What the patient is told when the rule fires (OGC-1506 FR-E2). Null on an
         * update keeps the rule's instruction; an empty one removes it.
         */
        public String patientInstruction;
    }

    /**
     * Response shape for an alert rule — a plain DTO like every other catalog
     * section, never the Hibernate entity (which leaks {@code lastupdated} /
     * {@code sysUserId} and made the GET representation un-PUT-able).
     */
    public static class AlertRuleDto {
        public String id;
        public String testId;
        /** The rule's version token, sent back on update (OGC-1463). */
        public String version;
        public String name;
        public Boolean enabled;
        public String triggerType;
        public String triggerValue;
        public String componentId;
        public String sampleTypeId;
        public Boolean notifySms;
        public Boolean notifyEmail;
        public Boolean notifyOrderingPhysician;
        public Boolean notifyPatient;
        public Boolean notifyReferringFacility;
        public String notifyCustomPhone;
        public String notifyCustomEmail;
        public String notifyRoleId;
        public Boolean acknowledgmentRequired;
        public List<String> distributionListIds;
        public String patientInstruction;

        static AlertRuleDto of(TestAlertRule rule) {
            AlertRuleDto dto = new AlertRuleDto();
            dto.id = rule.getId();
            dto.testId = rule.getTestId();
            dto.version = StaleSaveGuard.token(rule.getLastupdated());
            dto.name = rule.getName();
            dto.enabled = rule.getEnabled();
            dto.triggerType = rule.getTriggerType();
            dto.triggerValue = rule.getTriggerValue();
            dto.componentId = rule.getComponentId();
            dto.sampleTypeId = rule.getSampleTypeId();
            dto.notifySms = rule.getNotifySms();
            dto.notifyEmail = rule.getNotifyEmail();
            dto.notifyOrderingPhysician = rule.getNotifyOrderingPhysician();
            dto.notifyPatient = rule.getNotifyPatient();
            dto.notifyReferringFacility = rule.getNotifyReferringFacility();
            dto.notifyCustomPhone = rule.getNotifyCustomPhone();
            dto.notifyCustomEmail = rule.getNotifyCustomEmail();
            dto.notifyRoleId = rule.getNotifyRoleId();
            dto.acknowledgmentRequired = rule.getAcknowledgmentRequired();
            dto.distributionListIds = rule.getDistributionListIds() == null ? new ArrayList<>()
                    : rule.getDistributionListIds().stream().sorted().collect(Collectors.toList());
            dto.patientInstruction = rule.getPatientInstruction();
            return dto;
        }
    }

    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public List<AlertRuleDto> list(@PathVariable String testId) {
        requireTest(testId);
        return alertRuleService.getByTestId(testId).stream().map(AlertRuleDto::of).collect(Collectors.toList());
    }

    /**
     * Selectable roles for the "notify role" recipient (id + human description).
     * Grouping roles are excluded since they are containers, not assignable roles.
     */
    @GetMapping(value = "/roles", produces = MediaType.APPLICATION_JSON_VALUE)
    public List<IdValuePair> roles(@PathVariable String testId) {
        return roleService.getAllActiveRoles().stream().filter(r -> !r.getGroupingRole())
                .map(r -> new IdValuePair(r.getId(), r.getName())).collect(Collectors.toList());
    }

    /**
     * The distribution lists a rule may alert, active or not, so the editor can
     * offer the active ones and still name an inactive list a rule already has.
     * Rule authors read them here, under the Test Catalog's access, rather than on
     * the Distribution Lists page, whose upkeep needs its own privilege.
     */
    @GetMapping(value = "/distribution-lists", produces = MediaType.APPLICATION_JSON_VALUE)
    public List<Map<String, Object>> distributionLists(@PathVariable String testId) {
        requireTest(testId);
        return distributionListService.getSummaries().stream().map(summary -> {
            DistributionList list = summary.list();
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", list.getId());
            item.put("name", list.getName());
            item.put("active", list.getActive());
            item.put("mayReceiveIdentifiers", list.getMayReceiveIdentifiers());
            return item;
        }).collect(Collectors.toList());
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<AlertRuleDto> create(@PathVariable String testId, @RequestBody AlertRuleRequest body,
            HttpServletRequest request) {
        requireTest(testId);
        validate(body, null);
        validateScope(testId, body, null);
        validateLists(body, null);

        TestAlertRule rule = new TestAlertRule();
        rule.setTestId(testId);
        apply(rule, body);
        rule.setSysUserId(ControllerUtills.getSysUserId(request));
        alertRuleService.insert(rule);
        return ResponseEntity.status(HttpStatus.CREATED).body(AlertRuleDto.of(rule));
    }

    @PutMapping(value = "/{ruleId}", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Object> update(@PathVariable String testId, @PathVariable String ruleId,
            @RequestBody AlertRuleRequest body, HttpServletRequest request) {
        TestAlertRule rule = requireRule(testId, ruleId);
        if (StaleSaveGuard.isStale(body.version, rule.getLastupdated())) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(staleBody(rule));
        }
        validate(body, rule);
        validateScope(testId, body, rule);
        validateLists(body, rule);
        apply(rule, body);
        rule.setSysUserId(ControllerUtills.getSysUserId(request));
        alertRuleService.update(rule);
        return ResponseEntity.ok(AlertRuleDto.of(requireRule(testId, ruleId)));
    }

    private static Map<String, Object> staleBody(TestAlertRule rule) {
        Map<String, Object> stale = new LinkedHashMap<>();
        stale.put("status", HttpStatus.CONFLICT.value());
        stale.put("conflict", "stale");
        stale.put("messageKey", "error.staleSave.section");
        stale.put("version", StaleSaveGuard.token(rule.getLastupdated()));
        return stale;
    }

    private void requireTest(String testId) {
        Test test = testService.getTestById(testId);
        if (test == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Test not found: " + testId);
        }
    }

    private TestAlertRule requireRule(String testId, String ruleId) {
        requireTest(testId);
        // Scope the lookup to the test so a rule from another test 404s here too.
        return alertRuleService.getByTestId(testId).stream().filter(r -> r.getId().equals(ruleId)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Alert rule not found on this test: " + ruleId));
    }

    /**
     * Checks the request; {@code stored} is the rule being updated, or null on
     * create.
     */
    private void validate(AlertRuleRequest body, TestAlertRule stored) {
        if (body.name == null || body.name.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "name is required");
        }
        if (body.triggerType == null || !TRIGGER_TYPES.contains(body.triggerType)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "triggerType must be one of ALL, ABNORMAL, CRITICAL, SPECIFIC_VALUE, COMPLIANCE_BREACH");
        }
        if ("SPECIFIC_VALUE".equals(body.triggerType) && (body.triggerValue == null || body.triggerValue.isBlank())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "triggerValue is required when triggerType is SPECIFIC_VALUE");
        }
        refuseLongerThan("name", body.name, 100);
        refuseLongerThan("triggerValue", body.triggerValue, 100);
        refuseLongerThan("notifyCustomPhone", body.notifyCustomPhone, 20);
        refuseLongerThan("notifyCustomEmail", body.notifyCustomEmail, 100);
        refuseLongerThan("patientInstruction", blankToNull(body.patientInstruction), 500);
        if (messagesThePatient(body)
                && blankToNull(body.patientInstruction != null || stored == null ? body.patientInstruction
                        : stored.getPatientInstruction()) == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "patientInstruction is required when the rule messages the patient");
        }
        String roleId = blankToNull(body.notifyRoleId);
        if (roleId != null
                && !keepsStoredValueWhileOff(body, stored, roleId, stored == null ? null : stored.getNotifyRoleId())
                && roleService.getAllActiveRoles().stream()
                        .noneMatch(r -> !r.getGroupingRole() && roleId.equals(r.getId()))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "notifyRoleId is not a role that can be notified: " + roleId);
        }
    }

    /**
     * Whether the rule, once saved, sends the patient a message: it is on, names
     * the patient and ticks a channel (OGC-1506 FR-E2).
     */
    private static boolean messagesThePatient(AlertRuleRequest body) {
        return !Boolean.FALSE.equals(body.enabled) && Boolean.TRUE.equals(body.notifyPatient)
                && (Boolean.TRUE.equals(body.notifySms) || Boolean.TRUE.equals(body.notifyEmail));
    }

    private static boolean longerThan(String value, int max) {
        return value != null && value.length() > max;
    }

    private static void refuseLongerThan(String field, String value, int max) {
        if (longerThan(value, max)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, field + " holds at most " + max + " characters");
        }
    }

    /**
     * A rule may only name a component of its own test and a specimen that test
     * actually runs on. Without this the API accepts a rule that can never match
     * anything — it looks configured and silently never fires.
     */
    private void validateScope(String testId, AlertRuleRequest body, TestAlertRule stored) {
        String componentId = blankToNull(body.componentId);
        if (componentId != null
                && !keepsStoredValueWhileOff(body, stored, componentId, stored == null ? null : stored.getComponentId())
                && testResultComponentService.getActiveComponentsByTestId(testId).stream()
                        .noneMatch(c -> componentId.equals(c.getId()))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "componentId is not an active component of this test: " + componentId);
        }
        String sampleTypeId = blankToNull(body.sampleTypeId);
        if (sampleTypeId != null
                && !keepsStoredValueWhileOff(body, stored, sampleTypeId,
                        stored == null ? null : stored.getSampleTypeId())
                && specimensOf(testId).stream().noneMatch(t -> sampleTypeId.equals(t.getId()))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "sampleTypeId is not a specimen this test runs on: " + sampleTypeId);
        }
    }

    /**
     * Every list a rule names must exist and be active. A list the rule already
     * alerts may stay after it was deactivated, so a rule stays editable; it
     * receives nothing while it is inactive.
     */
    private void validateLists(AlertRuleRequest body, TestAlertRule stored) {
        if (body.distributionListIds == null) {
            return;
        }
        Set<String> kept = stored == null || stored.getDistributionListIds() == null ? Set.of()
                : stored.getDistributionListIds();
        for (String listId : body.distributionListIds) {
            String id = blankToNull(listId);
            if (id == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "distributionListIds holds a blank id");
            }
            if (kept.contains(id)) {
                continue;
            }
            DistributionList list = distributionListService.getMatch("id", id).orElse(null);
            if (list == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "distributionListIds names no known list: " + id);
            }
            if (!Boolean.TRUE.equals(list.getActive())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "distributionListIds names a list that is not active: " + id);
            }
        }
    }

    /**
     * Whether a save leaves the rule off and keeps a reference it already stores.
     * Rules are turned off, never deleted (OGC-1506 FR-E9), so turning off must
     * work even after the rule's specimen, component or role stopped fitting the
     * test; a rule that stays on, or a reference that changes, is checked in full.
     */
    private static boolean keepsStoredValueWhileOff(AlertRuleRequest body, TestAlertRule stored, String requested,
            String storedValue) {
        return stored != null && Boolean.FALSE.equals(body.enabled) && requested.equals(storedValue);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private void apply(TestAlertRule rule, AlertRuleRequest body) {
        rule.setName(body.name);
        rule.setComponentId(blankToNull(body.componentId));
        rule.setSampleTypeId(blankToNull(body.sampleTypeId));
        rule.setEnabled(body.enabled == null ? Boolean.TRUE : body.enabled);
        rule.setTriggerType(body.triggerType);
        rule.setTriggerValue("SPECIFIC_VALUE".equals(body.triggerType) ? body.triggerValue : null);
        rule.setNotifySms(Boolean.TRUE.equals(body.notifySms));
        rule.setNotifyEmail(Boolean.TRUE.equals(body.notifyEmail));
        rule.setNotifyOrderingPhysician(Boolean.TRUE.equals(body.notifyOrderingPhysician));
        rule.setNotifyPatient(Boolean.TRUE.equals(body.notifyPatient));
        rule.setNotifyReferringFacility(Boolean.TRUE.equals(body.notifyReferringFacility));
        rule.setNotifyCustomPhone(body.notifyCustomPhone);
        rule.setNotifyCustomEmail(body.notifyCustomEmail);
        rule.setNotifyRoleId(blankToNull(body.notifyRoleId));
        rule.setAcknowledgmentRequired(Boolean.TRUE.equals(body.acknowledgmentRequired));
        if (body.patientInstruction != null) {
            rule.setPatientInstruction(blankToNull(body.patientInstruction));
        }
        if (body.distributionListIds != null) {
            Set<String> lists = new LinkedHashSet<>();
            body.distributionListIds.forEach(id -> lists.add(id.trim()));
            if (rule.getDistributionListIds() == null) {
                rule.setDistributionListIds(lists);
            } else {
                rule.getDistributionListIds().retainAll(lists);
                rule.getDistributionListIds().addAll(lists);
            }
        }
    }
}
