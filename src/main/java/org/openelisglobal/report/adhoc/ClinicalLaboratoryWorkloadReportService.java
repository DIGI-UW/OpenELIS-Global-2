package org.openelisglobal.report.adhoc;

import java.sql.Timestamp;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.openelisglobal.common.constants.Constants;
import org.openelisglobal.common.util.IdValuePair;
import org.openelisglobal.common.util.UserContextHolder;
import org.openelisglobal.reports.dataexport.service.ReportingAccess;
import org.openelisglobal.userrole.service.UserRoleService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class ClinicalLaboratoryWorkloadReportService {

    private final ReportingQueryPlanner planner;
    private final ReportingQueryExecutor executor;
    private final ReportingAccess reportingAccess;
    private final UserRoleService userRoles;
    private final UserContextHolder userContextHolder;

    public ClinicalLaboratoryWorkloadReportService(ReportingQueryPlanner planner, ReportingQueryExecutor executor,
            ReportingAccess reportingAccess, UserRoleService userRoles, UserContextHolder userContextHolder) {
        this.planner = planner;
        this.executor = executor;
        this.reportingAccess = reportingAccess;
        this.userRoles = userRoles;
        this.userContextHolder = userContextHolder;
    }

    public ReportingResult execute(ReportingQueryRequest request) {
        String owner = userContextHolder.getCurrentSysUserId();
        if (owner == null || owner.isBlank()) {
            throw new SecurityException("Current user context is required");
        }
        reportingAccess.requireReports(owner);

        Set<String> authorizedLaboratories;
        if (userRoles.userInRole(owner, Constants.ROLE_GLOBAL_ADMIN)) {
            authorizedLaboratories = null;
        } else {
            List<IdValuePair> sections = reportingAccess.requestSections(owner);
            authorizedLaboratories = sections.stream().map(IdValuePair::getId).collect(Collectors.toSet());
        }

        if (request != null && request.laboratoryId() != null && !request.laboratoryId().isBlank()) {
            List<String> requested = List.of(request.laboratoryId());
            reportingAccess.requireScope(owner, requested);
            authorizedLaboratories = Set.of(request.laboratoryId());
        }

        ReportingQueryDefinition definition = workloadDefinition(request, authorizedLaboratories);
        ReportingQueryPlan plan = planner.plan(definition);
        return executor.execute(plan, request);
    }

    private ReportingQueryDefinition workloadDefinition(ReportingQueryRequest request,
            Set<String> authorizedLaboratories) {
        if (request == null || request.startDate() == null || request.endDate() == null) {
            throw new IllegalArgumentException("Start and end dates are required");
        }
        if (request.startDate().isAfter(request.endDate())) {
            throw new IllegalArgumentException("Start date must not be after end date");
        }
        List<String> fields = request.fields().isEmpty() ? List.of("laboratory", "test", "numberOfTests")
                : request.fields();
        List<ReportingSelectionDefinition> selections = new java.util.ArrayList<>();
        List<String> grouping = new java.util.ArrayList<>();
        List<ReportingOrderDefinition> ordering = new java.util.ArrayList<>();
        for (String field : fields) {
            switch (field) {
            case "laboratory" -> {
                selections.add(new ReportingSelectionDefinition("testSection.testSectionName", "laboratory",
                        ReportingAggregation.NONE));
                grouping.add("testSection.testSectionName");
                ordering.add(new ReportingOrderDefinition("testSection.testSectionName", ReportingSortDirection.ASC));
            }
            case "test" -> {
                selections.add(new ReportingSelectionDefinition("test.name", "test", ReportingAggregation.NONE));
                grouping.add("test.name");
                ordering.add(new ReportingOrderDefinition("test.name", ReportingSortDirection.ASC));
            }
            case "numberOfTests" -> selections
                    .add(new ReportingSelectionDefinition("id", "numberOfTests", ReportingAggregation.COUNT_DISTINCT));
            default -> throw new IllegalArgumentException("Unsupported or duplicate report field");
            }
        }
        if (fields.stream().distinct().count() != fields.size()) {
            throw new IllegalArgumentException("Unsupported or duplicate report field");
        }
        List<ReportingFilterDefinition> filters = new java.util.ArrayList<>();
        filters.add(new ReportingFilterDefinition("enteredDate", ReportingFilterOperator.GREATER_THAN_OR_EQUAL,
                Timestamp.valueOf(request.startDate().atStartOfDay())));
        filters.add(new ReportingFilterDefinition("enteredDate", ReportingFilterOperator.LESS_THAN,
                Timestamp.valueOf(request.endDate().plusDays(1).atStartOfDay())));
        if (authorizedLaboratories != null) {
            filters.add(new ReportingFilterDefinition("testSection.id", ReportingFilterOperator.IN,
                    authorizedLaboratories));
        }
        return new ReportingQueryDefinition("Analysis", selections, filters, grouping, ordering, request.offset(),
                request.limit());
    }
}
