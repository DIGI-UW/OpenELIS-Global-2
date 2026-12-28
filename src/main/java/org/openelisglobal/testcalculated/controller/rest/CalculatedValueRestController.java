package org.openelisglobal.testcalculated.controller.rest;

import jakarta.persistence.OptimisticLockException;
import jakarta.servlet.http.HttpServletRequest;
import java.sql.Timestamp;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.hibernate.ObjectNotFoundException;
import org.hibernate.StaleStateException;
import org.openelisglobal.common.services.RuleResultScope;
import org.openelisglobal.common.util.IdValuePair;
import org.openelisglobal.dictionary.service.DictionaryService;
import org.openelisglobal.patient.service.PatientService;
import org.openelisglobal.result.service.ResultService;
import org.openelisglobal.test.service.TestService;
import org.openelisglobal.testcalculated.service.CalculationRuleViolation;
import org.openelisglobal.testcalculated.service.ResultCalculationService;
import org.openelisglobal.testcalculated.service.TestCalculationService;
import org.openelisglobal.testcalculated.valueholder.Calculation;
import org.openelisglobal.testcalculated.valueholder.Operation;
import org.openelisglobal.testresultcomponent.service.TestResultComponentService;
import org.openelisglobal.testresultcomponent.valueholder.TestResultComponent;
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
public class CalculatedValueRestController {

    private static final Logger logger = LoggerFactory.getLogger(CalculatedValueRestController.class);

    static final String NOT_FOUND = "calculation.error.notFound";
    static final String DESTINATION_NOT_COMPONENT = "calculation.error.destinationNotComponent";
    static final String DESTINATION_NOT_NUMERIC = "calculation.error.destinationNotNumeric";
    static final String CHANGED_SINCE_READ = "calculation.error.changedSinceRead";

    @Autowired
    TypeOfSampleService typeOfSampleService;

    @Autowired
    TestCalculationService testCalculationService;

    @Autowired
    DictionaryService dictionaryService;

    @Autowired
    PatientService patientService;

    @Autowired
    ResultService resultService;

    @Autowired
    ResultCalculationService resultCalculationService;

    @Autowired
    private TestResultComponentService testResultComponentService;

    @Autowired
    private RuleResultScope ruleResultScope;

    @Autowired
    private TestService testService;

    /**
     * Saves a rule and answers with its id, so the page can switch and save a rule
     * it made as that rule (OGC-1821). A copy of the rule read before another save
     * or switch of it, or one with an id but no version, is refused with 409 and
     * {@code calculation.error.changedSinceRead} instead of a bare server error.
     */
    @PostMapping(value = "test-calculation", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public ResponseEntity<Map<String, Object>> saveReflexRule(HttpServletRequest request,
            @RequestBody Calculation calculation) {
        try {
            validateDestination(calculation);
            if (calculation.getId() != null && stored(calculation.getId()) == null) {
                return refusal(HttpStatus.NOT_FOUND, new CalculationRuleViolation(NOT_FOUND, Map.of()));
            }
            testCalculationService.validateRule(calculation, !Boolean.FALSE.equals(calculation.getActive()));
        } catch (CalculationRuleViolation violation) {
            return refusal(HttpStatus.BAD_REQUEST, violation);
        }
        normalizeBlankComponents(calculation);
        try {
            if (calculation.getId() != null) {
                testCalculationService.update(calculation);
            } else {
                testCalculationService.save(calculation);
            }
        } catch (RuntimeException e) {
            if (!changedSinceRead(e)) {
                throw e;
            }
            return refusal(HttpStatus.CONFLICT, changedSinceRead(calculation.getName()));
        }
        Map<String, Object> saved = new LinkedHashMap<>();
        saved.put("id", calculation.getId());
        return ResponseEntity.ok(saved);
    }

    /** Whether the write failed because the stored rule is newer than the copy. */
    private static boolean changedSinceRead(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof OptimisticLockException || cause instanceof StaleStateException
                    || cause instanceof OptimisticLockingFailureException) {
                return true;
            }
        }
        return false;
    }

    private static CalculationRuleViolation changedSinceRead(String name) {
        return new CalculationRuleViolation(CHANGED_SINCE_READ, Map.of("name", name == null ? "" : name.trim()));
    }

    /**
     * Whether a copy read at {@code read} is the stored version, to the millisecond
     * the page receives it in.
     */
    private static boolean sameVersion(Timestamp read, Timestamp stored) {
        return read != null && stored != null && read.getTime() == stored.getTime();
    }

    /** The saved rule with this id, or null when there is none. */
    private Calculation stored(Integer id) {
        try {
            return testCalculationService.get(id);
        } catch (ObjectNotFoundException e) {
            return null;
        }
    }

    private static ResponseEntity<Map<String, Object>> refusal(HttpStatus status, CalculationRuleViolation violation) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("messageKey", violation.getMessageKey());
        body.put("messageArgs", violation.getMessageArgs());
        return ResponseEntity.status(status).body(body);
    }

    /**
     * An unset component picker posts "", which Postgres reads as a key that does
     * not exist rather than as no key at all, and the foreign key rejects it. Both
     * the destination and every operand normalise to NULL.
     */
    private void normalizeBlankComponents(Calculation calculation) {
        if (calculation.getComponentId() != null && calculation.getComponentId().isBlank()) {
            calculation.setComponentId(null);
        }
        if (calculation.getOperations() != null) {
            calculation.getOperations().forEach(operation -> {
                if (operation.getComponentId() != null && operation.getComponentId().isBlank()) {
                    operation.setComponentId(null);
                }
            });
        }
    }

    /**
     * The destination must be a component of the resulting test; a coded one needs
     * the answer the rule writes.
     */
    private void validateDestination(Calculation calculation) {
        String componentId = calculation.getComponentId();
        if (componentId == null || componentId.isBlank() || calculation.getTestId() == null) {
            return;
        }
        String testId = calculation.getTestId().toString();
        TestResultComponent destination = testResultComponentService.getActiveComponentsByTestId(testId).stream()
                .filter(c -> componentId.equals(c.getId())).findFirst().orElse(null);
        if (destination == null) {
            throw new CalculationRuleViolation(DESTINATION_NOT_COMPONENT, Map.of());
        }
        String destinationType = ruleResultScope.resultTypeForComponent(testId, componentId,
                testService.getResultType(testService.get(testId)));
        if (!"N".equals(destinationType) && (calculation.getResult() == null || calculation.getResult().isBlank())) {
            throw new CalculationRuleViolation(DESTINATION_NOT_NUMERIC,
                    Map.of("component", String.valueOf(destination.getLocalizedLabel())));
        }
    }

    /**
     * Switches a rule off. The page sends the version it read the rule at, as
     * {@code {"lastupdated": ...}}; a rule saved or switched since then is refused
     * with 409 and {@code calculation.error.changedSinceRead} (OGC-1821). A switch
     * sent with no version is not checked.
     */
    @PostMapping(value = "deactivate-test-calculation/{id}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, Object>> deactivateReflexRule(@PathVariable Integer id,
            @RequestBody(required = false) Calculation read) {
        return setReflexRuleActive(id, false, read);
    }

    /**
     * OGC-655: counterpart to deactivate. Flips the Active flag back to true so the
     * UI Toggle Rule control has a round-trip persistence path. Switching a rule on
     * is refused when it would give a test a second active rule or close a loop,
     * and its version is checked as a switch off is.
     */
    @PostMapping(value = "activate-test-calculation/{id}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, Object>> activateReflexRule(@PathVariable Integer id,
            @RequestBody(required = false) Calculation read) {
        return setReflexRuleActive(id, true, read);
    }

    private ResponseEntity<Map<String, Object>> setReflexRuleActive(Integer id, boolean active, Calculation read) {
        Timestamp readVersion = read == null ? null : read.getLastupdated();
        String name = null;
        try {
            Calculation calculation = stored(id);
            if (calculation == null) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
            }
            name = calculation.getName();
            if (readVersion != null && !sameVersion(readVersion, calculation.getLastupdated())) {
                return refusal(HttpStatus.CONFLICT, changedSinceRead(name));
            }
            if (active) {
                testCalculationService.validateRule(calculation, true);
            }
            calculation.setActive(active);
            testCalculationService.update(calculation);
            return ResponseEntity.ok().build();
        } catch (CalculationRuleViolation violation) {
            return refusal(HttpStatus.BAD_REQUEST, violation);
        } catch (RuntimeException e) {
            if (changedSinceRead(e)) {
                return refusal(HttpStatus.CONFLICT, changedSinceRead(name));
            }
            // Replaces a silent empty catch that swallowed every error (OGC-655) —
            // the FE used to fire-and-forget without status feedback.
            logger.error("Failed to set Active={} on calculation {}", active, id, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }

    /**
     * All calculations, or just one when {@code id} is supplied — the Test Editor's
     * Reflex &amp; Calc section links straight to a single calculation, and opening
     * it should show that calculation rather than the whole collection.
     */
    @GetMapping(value = "test-calculations", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public List<Calculation> getReflexRules(HttpServletRequest request, @RequestParam(required = false) String id) {
        // OGC-655: previously forced toggled=false on every load, which made
        // an active rule's body collapse on reload even though active=true. The
        // Toggle Rule control is a UI-collapse affordance; seed it from the
        // persisted active state so reload reflects what was saved.
        List<Calculation> calculations = testCalculationService.getAll().stream()
                .filter(c -> id == null || id.isBlank() || id.equals(String.valueOf(c.getId())))
                .collect(Collectors.toList());
        calculations.forEach(c -> c.setToggled(Boolean.TRUE.equals(c.getActive())));
        return !calculations.isEmpty() ? calculations : Collections.<Calculation>emptyList();
    }

    @GetMapping(value = "math-functions", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public List<IdValuePair> getMathFunctions() {
        return Operation.mathFunctions();
    }
}
