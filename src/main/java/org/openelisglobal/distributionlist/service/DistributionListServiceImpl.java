package org.openelisglobal.distributionlist.service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.openelisglobal.common.service.AuditableBaseObjectServiceImpl;
import org.openelisglobal.distributionlist.dao.DistributionListDAO;
import org.openelisglobal.distributionlist.dao.DistributionListMemberDAO;
import org.openelisglobal.distributionlist.service.DistributionListSummary.RuleUse;
import org.openelisglobal.distributionlist.valueholder.DistributionList;
import org.openelisglobal.distributionlist.valueholder.DistributionListMember;
import org.openelisglobal.test.service.TestService;
import org.openelisglobal.test.valueholder.Test;
import org.openelisglobal.testalertrule.service.TestAlertRuleService;
import org.openelisglobal.testalertrule.valueholder.TestAlertRule;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DistributionListServiceImpl extends AuditableBaseObjectServiceImpl<DistributionList, String>
        implements DistributionListService {

    private static final Comparator<RuleUse> BY_TEST_THEN_RULE = Comparator
            .comparing((RuleUse use) -> use.testName() == null ? "" : use.testName(), String.CASE_INSENSITIVE_ORDER)
            .thenComparing(use -> use.ruleName() == null ? "" : use.ruleName(), String.CASE_INSENSITIVE_ORDER);

    @Autowired
    protected DistributionListDAO baseObjectDAO;

    @Autowired
    private DistributionListMemberDAO memberDAO;

    @Autowired
    private TestAlertRuleService alertRuleService;

    @Lazy
    @Autowired
    private TestService testService;

    DistributionListServiceImpl() {
        super(DistributionList.class);
    }

    @Override
    protected DistributionListDAO getBaseObjectDAO() {
        return baseObjectDAO;
    }

    @Override
    @Transactional(readOnly = true)
    public List<DistributionListSummary> getSummaries() {
        return summaries(baseObjectDAO.getAllOrderedByName());
    }

    @Override
    @Transactional(readOnly = true)
    public DistributionListSummary getSummary(String listId) {
        DistributionList list = listId == null ? null : baseObjectDAO.get(listId).orElse(null);
        return list == null ? null : summaries(List.of(list)).get(0);
    }

    @Override
    @Transactional(readOnly = true)
    public DistributionList getByNameIgnoreCase(String name) {
        return name == null ? null : baseObjectDAO.getByNameIgnoreCase(name.trim());
    }

    @Override
    @Transactional(readOnly = true)
    public List<DistributionListMember> getActiveRecipients(Collection<String> listIds) {
        if (listIds == null || listIds.isEmpty()) {
            return List.of();
        }
        Set<String> activeLists = listIds.stream().map(id -> baseObjectDAO.get(id).orElse(null))
                .filter(list -> list != null && Boolean.TRUE.equals(list.getActive())).map(DistributionList::getId)
                .collect(Collectors.toSet());
        return memberDAO.getByListIds(activeLists).stream().filter(m -> Boolean.TRUE.equals(m.getActive()))
                .collect(Collectors.toList());
    }

    private List<DistributionListSummary> summaries(List<DistributionList> lists) {
        List<String> ids = lists.stream().map(DistributionList::getId).collect(Collectors.toList());
        Map<String, Long> activeMembers = memberDAO.getByListIds(ids).stream()
                .filter(m -> Boolean.TRUE.equals(m.getActive()))
                .collect(Collectors.groupingBy(DistributionListMember::getListId, Collectors.counting()));
        Map<String, List<RuleUse>> uses = usesByList();
        return lists.stream().map(list -> new DistributionListSummary(list,
                activeMembers.getOrDefault(list.getId(), 0L), uses.getOrDefault(list.getId(), List.of())))
                .collect(Collectors.toList());
    }

    private Map<String, List<RuleUse>> usesByList() {
        Map<String, String> testNames = new HashMap<>();
        Map<String, List<RuleUse>> uses = new HashMap<>();
        for (TestAlertRule rule : alertRuleService.getEnabledLinkingDistributionLists()) {
            String testName = testNames.computeIfAbsent(rule.getTestId(), this::testName);
            RuleUse use = new RuleUse(rule.getId(), rule.getName(), rule.getTestId(), testName);
            for (String listId : rule.getDistributionListIds()) {
                uses.computeIfAbsent(listId, key -> new ArrayList<>()).add(use);
            }
        }
        uses.values().forEach(list -> list.sort(BY_TEST_THEN_RULE));
        return uses;
    }

    private String testName(String testId) {
        Test test = testService.getTestById(testId);
        if (test == null) {
            return null;
        }
        return test.getLocalizedName() != null ? test.getLocalizedName() : test.getName();
    }
}
