package org.openelisglobal.validationpolicy.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.systemuser.service.SystemUserService;
import org.openelisglobal.systemuser.service.UserService;
import org.openelisglobal.validationpolicy.form.LabUnitPoliciesView;
import org.openelisglobal.validationpolicy.form.LabUnitPolicyForm;
import org.openelisglobal.validationpolicy.form.LabUnitPolicyView;
import org.openelisglobal.validationpolicy.form.LevelRoleOption;
import org.openelisglobal.validationpolicy.form.ValidationPolicyForm;
import org.openelisglobal.validationpolicy.form.ValidationPolicyView;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

/**
 * OGC-1364: the role list of the validation policy says how many active users
 * could sign each level's role, and counts every role in one pass over the
 * users, so the list loads as fast as a single level.
 */
@Transactional
public class LevelRoleSignersIntegrationTest extends BaseWebContextSensitiveTest {

    private static final String CHEMISTRY = "9601";
    private static final String HEMATOLOGY = "9602";
    private static final String ALL_LAB_UNITS = "AllLabUnits";
    private static final String BIOSAFETY = "QA1364 Biosafety";
    private static final String MICROSCOPIST = "QA1364 Microscopist";

    @Autowired
    private ValidationPolicyService validationPolicyService;
    @Autowired
    private UserService userService;
    @Autowired
    private SystemUserService systemUserService;
    @PersistenceContext
    private EntityManager entityManager;

    private String validation;
    private String microscopist;

    @Before
    public void roles() {
        jdbcTemplate.update("INSERT INTO clinlims.site_information (id, name, lastupdated, description, value,"
                + " encrypted, domain_id, value_type) SELECT nextval('clinlims.site_information_seq'),"
                + " 'validate all results', now(), 'all results should be validated even if normal', 'true', false,"
                + " (SELECT id FROM clinlims.site_information_domain WHERE name = 'resultConfiguration'), 'boolean'"
                + " WHERE NOT EXISTS (SELECT 1 FROM clinlims.site_information WHERE name = 'validate all results')");
        jdbcTemplate.update("INSERT INTO clinlims.system_role (id, name, description, is_grouping_role, active,"
                + " editable) VALUES (9420, 'QA1364 Signer Roles', 'grouping', true, true, false)");
        jdbcTemplate.update("INSERT INTO clinlims.system_role (id, name, description, is_grouping_role,"
                + " grouping_parent, active, editable) VALUES (9421, ?, 'global role', false, 9420, true, false)",
                BIOSAFETY);
        jdbcTemplate.update("INSERT INTO clinlims.system_role (id, name, description, is_grouping_role, active,"
                + " editable) SELECT 9419, 'Lab Unit Roles', 'grouping', true, true, false WHERE NOT EXISTS"
                + " (SELECT 1 FROM clinlims.system_role WHERE name = 'Lab Unit Roles')");
        Integer labUnitRoles = jdbcTemplate
                .queryForObject("SELECT id FROM clinlims.system_role WHERE name = 'Lab Unit Roles'", Integer.class);
        jdbcTemplate.update(
                "INSERT INTO clinlims.system_role (id, name, description, is_grouping_role, grouping_parent,"
                        + " active, editable) VALUES (9422, ?, 'lab unit role', false, ?, true, false)",
                MICROSCOPIST, labUnitRoles);
        validation = jdbcTemplate.queryForObject(
                "SELECT CAST(id AS varchar) FROM clinlims.system_role WHERE name = 'Validation'", String.class);
        microscopist = "9422";
    }

    @Test
    public void eachRoleCountsTheActiveUsersWithValidationRightsWhoHoldIt() {
        Map<String, Integer> chemistryBefore = signers(CHEMISTRY);
        Map<String, Integer> hematologyBefore = signers(HEMATOLOGY);
        Map<String, Integer> labWideBefore = signers(null);

        user(97801, "Y", Map.of(CHEMISTRY, Set.of(validation, microscopist)), true);
        user(97802, "Y", Map.of(HEMATOLOGY, Set.of(validation, microscopist)), true);
        user(97803, "Y", Map.of(ALL_LAB_UNITS, Set.of(validation)), false);
        user(97804, "N", Map.of(CHEMISTRY, Set.of(validation, microscopist)), true);
        user(97805, "Y", Map.of(CHEMISTRY, Set.of(microscopist)), true);
        user(97806, "Y", Map.of(CHEMISTRY, Set.of(validation), HEMATOLOGY, Set.of(microscopist)), false);

        assertSigners("chemistry", chemistryBefore, signers(CHEMISTRY), 3, 1, 1);
        assertSigners("hematology", hematologyBefore, signers(HEMATOLOGY), 2, 1, 1);
        assertSigners("lab-wide", labWideBefore, signers(null), 4, 3, 2);
    }

    @Test
    public void countingEveryRoleCostsAboutWhatCountingOneLevelCosts() {
        for (int i = 0; i < 20; i++) {
            user(97810 + i, "Y", Map.of(CHEMISTRY, Set.of(validation, microscopist)), i % 2 == 0);
        }
        Statistics statistics = entityManager.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        boolean enabled = statistics.isStatisticsEnabled();
        statistics.setStatisticsEnabled(true);
        try {
            validationPolicyService.getLabWideDefault();
            List<LevelRoleOption> options = validationPolicyService.levelRoleOptions(null);

            statistics.clear();
            validationPolicyService.getLabWideDefault();
            long oneLevel = statistics.getPrepareStatementCount();
            statistics.clear();
            validationPolicyService.levelRoleOptions(null);
            long everyRole = statistics.getPrepareStatementCount();

            assertTrue("the list offers several roles", options.size() >= 3);
            assertTrue("counting " + options.size() + " roles took " + everyRole + " statements, one level took "
                    + oneLevel, everyRole <= 3 * oneLevel);
        } finally {
            statistics.setStatisticsEnabled(enabled);
        }
    }

    @Test
    public void theLabUnitListCountsEveryOverrideInOnePass() {
        validationPolicyService.saveLabWideDefault(new ValidationPolicyForm("ALL", 1, null), "1");
        List<String> units = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            units.add(labUnit("QA1364 Unit " + i));
        }
        int microscopistsBefore = signers(units.get(0)).get(MICROSCOPIST);
        for (int i = 0; i < 20; i++) {
            user(97830 + i, "Y", Map.of(units.get(i % 2), Set.of(validation, microscopist)), i % 3 == 0);
        }
        List<Integer> twoLevels = List.of(Integer.valueOf(validation), Integer.valueOf(microscopist));
        Statistics statistics = entityManager.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        boolean enabled = statistics.isStatisticsEnabled();
        statistics.setStatisticsEnabled(true);
        try {
            validationPolicyService.addLabUnitOverride(new LabUnitPolicyForm(units.get(0), "ALL", 2, twoLevels), "1");
            validationPolicyService.getLabUnitPolicies();
            statistics.clear();
            validationPolicyService.getLabUnitPolicies();
            long oneOverride = statistics.getPrepareStatementCount();
            for (int i = 1; i < units.size(); i++) {
                validationPolicyService.addLabUnitOverride(new LabUnitPolicyForm(units.get(i), "ALL", 2, twoLevels),
                        "1");
            }
            statistics.clear();
            LabUnitPoliciesView view = validationPolicyService.getLabUnitPolicies();
            long sixOverrides = statistics.getPrepareStatementCount();

            assertTrue("listing six overrides took " + sixOverrides + " statements, one took " + oneOverride,
                    sixOverrides <= 2 * oneOverride);
            for (LabUnitPolicyView override : view.overrides()) {
                if (!units.contains(override.testSectionId())) {
                    continue;
                }
                Map<String, Integer> expected = signers(override.testSectionId());
                for (ValidationPolicyView.Level level : override.levelRoles()) {
                    assertEquals(override.labUnitName() + ": " + level.roleName(),
                            expected.get(level.roleName()).intValue(), level.signers());
                }
            }
            assertEquals(10, signers(units.get(0)).get(MICROSCOPIST) - microscopistsBefore);
        } finally {
            statistics.setStatisticsEnabled(enabled);
        }
    }

    private String labUnit(String name) {
        Long localizationId = jdbcTemplate.queryForObject("SELECT nextval('clinlims.localization_seq')", Long.class);
        jdbcTemplate.update("INSERT INTO clinlims.localization (id, description) VALUES (?, ?)", localizationId, name);
        Long id = jdbcTemplate.queryForObject("SELECT nextval('clinlims.test_section_seq')", Long.class);
        jdbcTemplate.update("INSERT INTO clinlims.test_section (id, name, description, is_external, is_active,"
                + " lastupdated, sort_order, name_localization_id, domain) VALUES (?, ?, ?, 'N', 'Y', now(), 1, ?,"
                + " 'CLINICAL')", id, name, name, localizationId);
        return String.valueOf(id);
    }

    private void assertSigners(String scope, Map<String, Integer> before, Map<String, Integer> after, int validators,
            int microscopists, int biosafety) {
        assertEquals(scope + ": Validation", validators, after.get("Validation") - before.get("Validation"));
        assertEquals(scope + ": " + MICROSCOPIST, microscopists, after.get(MICROSCOPIST) - before.get(MICROSCOPIST));
        assertEquals(scope + ": " + BIOSAFETY, biosafety, after.get(BIOSAFETY) - before.get(BIOSAFETY));
    }

    private Map<String, Integer> signers(String labUnitId) {
        return validationPolicyService.levelRoleOptions(labUnitId).stream()
                .collect(Collectors.toMap(LevelRoleOption::name, LevelRoleOption::signers));
    }

    private void user(int id, String active, Map<String, Set<String>> labUnitRoles, boolean biosafety) {
        jdbcTemplate.update(
                "INSERT INTO clinlims.system_user (id, login_name, last_name, first_name, is_active,"
                        + " is_employee, lastupdated) VALUES (?, ?, 'Signer', 'Level', ?, 'Y', NOW())",
                id, "signer" + id, active);
        userService.saveUserLabUnitRoles(systemUserService.get(String.valueOf(id)), labUnitRoles, "1");
        if (biosafety) {
            jdbcTemplate.update("INSERT INTO clinlims.system_user_role (system_user_id, role_id) VALUES (?, 9421)", id);
        }
    }
}
