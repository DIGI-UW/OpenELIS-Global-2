package org.openelisglobal.microbiology.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Timestamp;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.openelisglobal.microbiology.dao.MicroAntibioticDAO;
import org.openelisglobal.microbiology.dao.MicroInterpretationRuleDAO;
import org.openelisglobal.microbiology.dao.MicroInterpretationRuleHistoryDAO;
import org.openelisglobal.microbiology.dao.MicroOrganismDAO;
import org.openelisglobal.microbiology.form.MicroInterpretationRuleForm;
import org.openelisglobal.microbiology.form.MicroReportingRuleHistoryForm;
import org.openelisglobal.microbiology.valueholder.MicroInterpretationRule;
import org.openelisglobal.microbiology.valueholder.MicroInterpretationRuleHistory;
import org.openelisglobal.systemuser.service.SystemUserService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class MicroInterpretationRuleService {
    private final MicroInterpretationRuleDAO rules;
    private final MicroAntibioticDAO antibiotics;
    private final MicroOrganismDAO organisms;
    private final MicroInterpretationRuleHistoryDAO history;
    private final SystemUserService systemUsers;
    private final ObjectMapper json = new ObjectMapper();

    public MicroInterpretationRuleService(MicroInterpretationRuleDAO rules, MicroAntibioticDAO antibiotics,
            MicroOrganismDAO organisms, MicroInterpretationRuleHistoryDAO history, SystemUserService systemUsers) {
        this.history = history;
        this.systemUsers = systemUsers;
        this.rules = rules;
        this.antibiotics = antibiotics;
        this.organisms = organisms;
    }

    @Transactional
    public MicroInterpretationRule save(MicroInterpretationRuleForm form, String actor) {
        MicroCaseServiceImpl.requireText(actor, "actor");
        if (form == null) {
            throw new IllegalArgumentException("INTERPRETATION_RULE_INVALID");
        }
        String antibioticId = trimToNull(form.antibioticId);
        if (antibioticId == null || antibiotics.get(antibioticId).isEmpty()) {
            throw new IllegalArgumentException("INTERPRETATION_RULE_ANTIBIOTIC_INVALID");
        }
        String organismId = trimToNull(form.organismId);
        String organismGroup = trimToNull(form.organismGroup);
        if ((organismId == null) == (organismGroup == null)) {
            throw new IllegalArgumentException("INTERPRETATION_RULE_TARGET_INVALID");
        }
        String interpretation = trimToNull(form.interpretation);
        if (!"RESISTANT".equals(interpretation)) {
            throw new IllegalArgumentException("INTERPRETATION_RULE_INVALID");
        }
        MicroInterpretationRule rule = form.id == null ? new MicroInterpretationRule()
                : rules.get(form.id).orElseThrow(() -> new IllegalArgumentException("INTERPRETATION_RULE_NOT_FOUND"));
        if (organismGroup != null && !organismGroup.equals(rule.getOrganismGroup())
                && !organisms.getLabGroupNames().contains(organismGroup)) {
            throw new IllegalArgumentException("INTERPRETATION_RULE_GROUP_INVALID");
        }
        String before = form.id == null ? null : snapshot(rule);
        rule.setAntibioticId(antibioticId);
        rule.setOrganismId(organismId);
        rule.setOrganismGroup(organismGroup);
        rule.setInterpretation(interpretation);
        rule.setSource(trimToNull(form.source));
        rule.setActive(form.active == null || form.active);
        rule.setSysUserId(actor);
        String after = snapshot(rule);
        if (after.equals(before)) {
            return rule;
        }
        if (form.id == null) {
            rules.insert(rule);
        } else {
            rule.setVersion(rule.getVersion() + 1);
            rules.update(rule);
        }
        MicroInterpretationRuleHistory entry = new MicroInterpretationRuleHistory();
        entry.setRuleId(rule.getId());
        entry.setVersion(rule.getVersion());
        entry.setChangedAt(new Timestamp(System.currentTimeMillis()));
        entry.setChangedBy(actor);
        entry.setBeforeValue(before);
        entry.setAfterValue(after);
        entry.setSysUserId(actor);
        history.insert(entry);
        return rule;
    }

    public List<MicroReportingRuleHistoryForm> getHistory(String ruleId) {
        Map<String, String> userDisplayById = new HashMap<>();
        return history.getAllMatchingOrdered("ruleId", ruleId, "version", true).stream().map(entry -> {
            MicroReportingRuleHistoryForm form = new MicroReportingRuleHistoryForm();
            form.revision = entry.getVersion();
            form.changedAt = entry.getChangedAt();
            form.changedBy = entry.getChangedBy();
            form.changedByName = MicrobiologyUserDisplayResolver.resolve(systemUsers, entry.getChangedBy(),
                    userDisplayById);
            form.before = entry.getBeforeValue();
            form.after = entry.getAfterValue();
            return form;
        }).toList();
    }

    public List<MicroInterpretationRuleForm> getRules() {
        return rules.getAll().stream().map(rule -> {
            MicroInterpretationRuleForm form = toForm(rule);
            antibiotics.get(rule.getAntibioticId())
                    .ifPresent(antibiotic -> form.antibioticName = antibiotic.getDisplayName());
            if (rule.getOrganismId() != null) {
                organisms.get(rule.getOrganismId())
                        .ifPresent(organism -> form.organismName = organism.getDisplayName());
            }
            return form;
        }).toList();
    }

    public MicroInterpretationRuleForm toForm(MicroInterpretationRule rule) {
        MicroInterpretationRuleForm form = new MicroInterpretationRuleForm();
        form.id = rule.getId();
        form.antibioticId = rule.getAntibioticId();
        form.organismId = rule.getOrganismId();
        form.organismGroup = rule.getOrganismGroup();
        form.interpretation = rule.getInterpretation();
        form.source = rule.getSource();
        form.active = rule.isActive();
        form.version = rule.getVersion();
        return form;
    }

    private String snapshot(MicroInterpretationRule rule) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("antibioticId", rule.getAntibioticId());
        values.put("organismId", rule.getOrganismId());
        values.put("organismGroup", rule.getOrganismGroup());
        values.put("interpretation", rule.getInterpretation());
        values.put("source", rule.getSource());
        values.put("active", rule.isActive());
        try {
            return json.writeValueAsString(values);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("INTERPRETATION_RULE_INVALID");
        }
    }

    private String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
