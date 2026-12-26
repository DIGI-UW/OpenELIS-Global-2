package org.openelisglobal.eqa.controller.rest;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.openelisglobal.common.util.ControllerUtills;
import org.openelisglobal.eqa.service.EQALabProgramEnrollmentService;
import org.openelisglobal.eqa.service.SampleEQAService;
import org.openelisglobal.eqa.valueholder.EQALabProgramEnrollment;
import org.openelisglobal.eqa.valueholder.SampleEQA;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.sample.valueholder.Sample;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/rest/eqa/orders")
@PreAuthorize(EQAGuards.READ)
public class EQAOrdersRestController extends ControllerUtills {

    @Autowired
    private SampleEQAService sampleEQAService;

    @Autowired
    private SampleService sampleService;

    @Autowired
    private EQALabProgramEnrollmentService enrollmentService;

    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<List<Map<String, Object>>> listOrders(@RequestParam(required = false) String status,
            @RequestParam(required = false) Long programId, @RequestParam(required = false) String priority,
            @RequestParam(required = false) String from, @RequestParam(required = false) String to,
            @RequestParam(required = false) String search) {

        LocalDate fromDate = null;
        LocalDate toDate = null;
        try {
            if (from != null && !from.isBlank()) {
                fromDate = LocalDate.parse(from.trim());
            }
            if (to != null && !to.isBlank()) {
                toDate = LocalDate.parse(to.trim());
            }
        } catch (DateTimeParseException e) {
            return ResponseEntity.badRequest().build();
        }

        List<SampleEQA> samples = sampleEQAService.findEqaSamples();

        if (programId != null) {
            samples = samples.stream().filter(s -> programId.equals(s.getEqaEnrollmentId()))
                    .collect(Collectors.toList());
        }

        if (priority != null && !priority.isBlank()) {
            samples = samples.stream()
                    .filter(s -> s.getEqaPriority() != null && priority.equalsIgnoreCase(s.getEqaPriority().name()))
                    .collect(Collectors.toList());
        }

        if (fromDate != null) {
            Timestamp fromTs = Timestamp.valueOf(fromDate.atStartOfDay());
            samples = samples.stream().filter(s -> s.getEqaDeadline() != null && !s.getEqaDeadline().before(fromTs))
                    .collect(Collectors.toList());
        }

        if (toDate != null) {
            Timestamp toTs = Timestamp.valueOf(toDate.atTime(LocalTime.MAX));
            samples = samples.stream().filter(s -> s.getEqaDeadline() != null && !s.getEqaDeadline().after(toTs))
                    .collect(Collectors.toList());
        }

        if (search != null && !search.isBlank()) {
            String searchLower = search.toLowerCase();
            samples = samples.stream()
                    .filter(s -> (s.getEqaProviderSampleId() != null
                            && s.getEqaProviderSampleId().toLowerCase().contains(searchLower)))
                    .collect(Collectors.toList());
        }

        // Status is derived per sample inside toOrderDto; filter on the DTO so each
        // sample's analyses are only queried once.
        List<Map<String, Object>> dtos = samples.stream().map(this::toOrderDto).filter(
                dto -> status == null || status.isBlank() || status.equalsIgnoreCase((String) dto.get("status")))
                .collect(Collectors.toList());

        return ResponseEntity.ok(dtos);
    }

    @GetMapping(value = "/summary", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, Object>> getSummary() {
        List<SampleEQA> samples = sampleEQAService.findEqaSamples();

        LocalDateTime startOfMonth = LocalDate.now().withDayOfMonth(1).atStartOfDay();
        Timestamp monthStart = Timestamp.valueOf(startOfMonth);

        long pending = 0;
        long inProgress = 0;
        long overdue = 0;
        long completedThisMonth = 0;
        for (SampleEQA sample : samples) {
            String derived = sampleEQAService.deriveOrderStatus(sample);
            if ("PENDING".equals(derived)) {
                pending++;
            } else if ("IN_PROGRESS".equals(derived)) {
                inProgress++;
            } else if ("OVERDUE".equals(derived)) {
                overdue++;
            } else if ("COMPLETED".equals(derived) && sample.getLastupdated() != null
                    && !sample.getLastupdated().before(monthStart)) {
                completedThisMonth++;
            }
        }

        Map<String, Object> summary = new HashMap<>();
        summary.put("pending", pending);
        summary.put("inProgress", inProgress);
        summary.put("overdue", overdue);
        summary.put("completedThisMonth", completedThisMonth);

        return ResponseEntity.ok(summary);
    }

    private Map<String, Object> toOrderDto(SampleEQA sample) {
        Map<String, Object> dto = new HashMap<>();
        dto.put("id", sample.getId());
        dto.put("sampleId", sample.getSampleId());
        if (sample.getSampleId() != null) {
            Sample order = sampleService.get(String.valueOf(sample.getSampleId()));
            dto.put("labNumber", order != null ? order.getAccessionNumber() : null);
        }

        if (sample.getEqaEnrollmentId() != null) {
            EQALabProgramEnrollment enrollment = enrollmentService.get(sample.getEqaEnrollmentId());
            if (enrollment != null) {
                dto.put("programName", enrollment.getProgramName());
                dto.put("providerName", enrollment.getProvider());
            }
        }
        dto.put("status", sampleEQAService.deriveOrderStatus(sample));
        // Uncycled bucket: null until receipt links the order to a cycle.
        dto.put("cycleId", sample.getCycleId());
        dto.put("deadline", sample.getEqaDeadline());
        dto.put("priority", sample.getEqaPriority() != null ? sample.getEqaPriority().name() : null);
        dto.put("dateEntered", sample.getLastupdated());
        return dto;
    }
}
