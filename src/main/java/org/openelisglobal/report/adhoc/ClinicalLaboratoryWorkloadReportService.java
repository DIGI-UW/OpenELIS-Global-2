package org.openelisglobal.report.adhoc;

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

        ReportingQueryPlan plan = planner.plan(request, authorizedLaboratories);
        return executor.execute(plan, request);
    }
}
