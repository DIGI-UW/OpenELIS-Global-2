package org.openelisglobal.dashboard.management.equipment;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.openelisglobal.analyzer.service.InstrumentServiceStatusService;
import org.openelisglobal.analyzer.service.InstrumentStatusSummary;
import org.openelisglobal.dashboard.management.ScopeRange;
import org.openelisglobal.test.service.TestSectionService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class EquipmentServiceImpl implements EquipmentService {

    @Autowired
    private EquipmentDAO equipmentDAO;
    @Autowired
    private TestSectionService testSectionService;
    @Autowired
    private InstrumentServiceStatusService serviceStatusService;

    @Override
    @Transactional(readOnly = true)
    public List<AnalyzerActivity> getEquipment(ScopeRange scope) {
        Map<String, InstrumentStatusSummary> summaries = serviceStatusService.summaries(LocalDate.now());
        return equipmentDAO.getActivity(scope.from(), scope.to()).stream().map(row -> {
            String sectionId = (String) row[4];
            InstrumentStatusSummary summary = summaries.get((String) row[0]);
            return new AnalyzerActivity((String) row[0], (String) row[1], ((Number) row[2]).longValue(),
                    sectionId == null ? null : testSectionService.getTestSectionById(sectionId).getLocalizedName(),
                    row[3] == null ? null : ((Timestamp) row[3]).toInstant().toString(),
                    summary == null ? null : summary.status(), summary == null ? null : summary.nextDueDate(),
                    summary == null ? null : summary.nextDueState(),
                    summary == null ? null : summary.nextDueEventType(),
                    summary == null ? null : summary.lastMaintenanceDate(),
                    summary == null ? null : summary.lastMaintenanceEventType());
        }).toList();
    }
}
