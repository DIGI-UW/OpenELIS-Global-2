package org.openelisglobal.testreflex.controller.rest;

import static org.openelisglobal.testreflex.service.TestReflexServiceImpl.CHANGED_SINCE_READ;

import jakarta.persistence.OptimisticLockException;
import jakarta.servlet.http.HttpServletRequest;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.hibernate.StaleStateException;
import org.openelisglobal.common.util.LabelValuePair;
import org.openelisglobal.dictionary.service.DictionaryService;
import org.openelisglobal.testreflex.action.bean.ReflexRule;
import org.openelisglobal.testreflex.action.bean.ReflexRuleOptions;
import org.openelisglobal.testreflex.action.bean.ReflexRuleOptionsDisplayItem;
import org.openelisglobal.testreflex.service.ReflexRuleViolation;
import org.openelisglobal.testreflex.service.TestReflexService;
import org.openelisglobal.typeofsample.service.TypeOfSampleService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;

@Controller
@RequestMapping(value = "/rest/")
@PreAuthorize("hasRole('ADMIN')")
public class TestReflexRuleRestController {

    private static final Logger logger = LoggerFactory.getLogger(TestReflexRuleRestController.class);

    @Autowired
    TestReflexService reflexService;
    @Autowired
    DictionaryService dictionaryService;
    @Autowired
    TypeOfSampleService typeOfSampleService;

    /**
     * Saves a rule and answers with its id, so the page can switch and save a rule
     * it made as that rule (OGC-1821). A copy of the rule read before another save
     * or switch of it, or one with an id but no version or naming no stored rule,
     * is refused with 409 and {@code reflex.error.changedSinceRead} instead of a
     * bare server error or a second copy of the rule.
     */
    @PostMapping(value = "reflexrule", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public ResponseEntity<Map<String, Object>> saveReflexRule(HttpServletRequest request,
            @RequestBody ReflexRule reflexRule) {
        try {
            reflexService.validateRule(reflexRule);
        } catch (ReflexRuleViolation violation) {
            return refusal(HttpStatus.BAD_REQUEST, violation);
        }
        try {
            reflexService.saveOrUpdateReflexRule(reflexRule);
        } catch (ReflexRuleViolation violation) {
            return refusal(HttpStatus.CONFLICT, violation);
        } catch (RuntimeException e) {
            if (!changedSinceRead(e)) {
                throw e;
            }
            return refusal(HttpStatus.CONFLICT, new ReflexRuleViolation(CHANGED_SINCE_READ,
                    Map.of("name", reflexRule.getRuleName() == null ? "" : reflexRule.getRuleName().trim())));
        }
        Map<String, Object> saved = new LinkedHashMap<>();
        saved.put("id", reflexRule.getId());
        return ResponseEntity.ok(saved);
    }

    /** Whether the save failed because the stored rule is newer than the copy. */
    private static boolean changedSinceRead(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof OptimisticLockException || cause instanceof StaleStateException
                    || cause instanceof OptimisticLockingFailureException) {
                return true;
            }
        }
        return false;
    }

    private static ResponseEntity<Map<String, Object>> refusal(HttpStatus status, ReflexRuleViolation violation) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("messageKey", violation.getMessageKey());
        body.put("messageArgs", violation.getMessageArgs());
        return ResponseEntity.status(status).body(body);
    }

    /**
     * Switches a rule off. The page sends the version it read the rule at, as
     * {@code {"lastupdated": ...}}; a rule saved or switched since then is refused
     * with 409 and {@code reflex.error.changedSinceRead} (OGC-1821). A switch sent
     * with no version is not checked.
     */
    @PostMapping(value = "deactivate-reflexrule/{id}", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public ResponseEntity<Map<String, Object>> deactivateReflexRule(@PathVariable String id,
            @RequestBody(required = false) ReflexRule read) {
        return setReflexRuleActive(id, false, read);
    }

    /** Switches a rule on, checked as a switch off is. */
    @PostMapping(value = "activate-reflexrule/{id}", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public ResponseEntity<Map<String, Object>> activateReflexRule(@PathVariable String id,
            @RequestBody(required = false) ReflexRule read) {
        return setReflexRuleActive(id, true, read);
    }

    private ResponseEntity<Map<String, Object>> setReflexRuleActive(String id, boolean active, ReflexRule read) {
        Timestamp readVersion = read == null ? null : read.getLastupdated();
        try {
            boolean updated = active ? reflexService.activateReflexRule(id, readVersion)
                    : reflexService.deactivateReflexRule(id, readVersion);
            return updated ? ResponseEntity.ok().build() : ResponseEntity.status(HttpStatus.NOT_FOUND).build();
        } catch (ReflexRuleViolation violation) {
            return refusal(HttpStatus.CONFLICT, violation);
        } catch (RuntimeException e) {
            logger.error("Failed to set Active={} on reflex rule {}", active, id, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }

    /**
     * All reflex rules, or just one when {@code id} is supplied — the Test Editor's
     * Reflex &amp; Calc section links straight to a single rule, and opening it
     * should show that rule rather than the whole collection.
     */
    @GetMapping(value = "reflexrules", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public List<ReflexRule> getReflexRules(HttpServletRequest request, @RequestParam(required = false) String id) {
        return reflexService.getAllReflexRules().stream()
                .filter(rule -> id == null || id.isBlank() || id.equals(String.valueOf(rule.getId())))
                .collect(Collectors.toList());
    }

    @GetMapping(value = "reflexrule-options", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public ReflexRuleOptionsDisplayItem getReflexRuleOptions() {
        ReflexRuleOptionsDisplayItem options = new ReflexRuleOptionsDisplayItem();
        List<LabelValuePair> overallOptions = new ArrayList<>();
        ReflexRuleOptions.OverallOptions.stream()
                .forEach(option -> overallOptions.add(new LabelValuePair(option.getDisplayName(), option.name())));
        List<LabelValuePair> generalRelationOptions = new ArrayList<>();
        ReflexRuleOptions.GeneralRelationOptions.stream().forEach(
                option -> generalRelationOptions.add(new LabelValuePair(option.getDisplayName(), option.name())));
        List<LabelValuePair> numericRelationOptions = new ArrayList<>();
        ReflexRuleOptions.NumericRelationOptions.stream().forEach(
                option -> numericRelationOptions.add(new LabelValuePair(option.getDisplayName(), option.name())));
        options.setOverallOptions(overallOptions);
        options.setGeneralRelationOptions(generalRelationOptions);
        options.setNumericRelationOptions(numericRelationOptions);
        return options;
    }
}
