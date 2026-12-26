package org.openelisglobal.common.daoimpl;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.List;
import javax.sql.DataSource;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.organization.service.OrganizationService;
import org.openelisglobal.organization.valueholder.Organization;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * A LIKE search finds the term as typed: % and _ in the term are searched for,
 * not treated as wildcards.
 */
public class BaseDAOImplLikeEscapeTest extends BaseWebContextSensitiveTest {

    private static final String INSERT_ORGANIZATION = "INSERT INTO clinlims.organization (id, name, short_name,"
            + " mls_sentinel_lab_flag, is_active, lastupdated) VALUES (?, ?, NULL, 'N', 'Y', now())";

    @Autowired
    private DataSource dataSource;

    @Autowired
    private OrganizationService organizationService;

    private JdbcTemplate jdbc;

    @Before
    public void seed() {
        jdbc = new JdbcTemplate(dataSource);
        cleanRows();
        jdbc.update(INSERT_ORGANIZATION, 9980, "Like Escape A_B Lab");
        jdbc.update(INSERT_ORGANIZATION, 9981, "Like Escape AXB Lab");
        jdbc.update(INSERT_ORGANIZATION, 9982, "Like Escape 100% Lab");
        jdbc.update(INSERT_ORGANIZATION, 9983, "Like Escape 1000 Lab");
        jdbc.update(INSERT_ORGANIZATION, 9984, "Like Escape C\\D Lab");
        jdbc.update(INSERT_ORGANIZATION, 9985, "Like Escape CD Lab");
    }

    @After
    public void cleanRows() {
        if (jdbc == null) {
            return;
        }
        jdbc.update("DELETE FROM clinlims.organization WHERE id IN ('9980', '9981', '9982', '9983', '9984', '9985')");
    }

    @Test
    public void underscoreIsSearchedForNotAnyCharacter() {
        List<Organization> matched = organizationService.getPagesOfSearchedOrganizations(1, "escape a_b");

        assertTrue(containsId(matched, "9980"));
        assertFalse(containsId(matched, "9981"));
    }

    @Test
    public void percentIsSearchedForNotAnyText() {
        List<Organization> matched = organizationService.getPagesOfSearchedOrganizations(1, "escape 100%");

        assertTrue(containsId(matched, "9982"));
        assertFalse(containsId(matched, "9983"));
    }

    @Test
    public void backslashIsSearchedForAsText() {
        List<Organization> matched = organizationService.getPagesOfSearchedOrganizations(1, "escape c\\d");

        assertTrue(containsId(matched, "9984"));
        assertFalse(containsId(matched, "9985"));
    }

    @Test
    public void plainTermStillMatchesPartOfTheName() {
        List<Organization> matched = organizationService.getPagesOfSearchedOrganizations(1, "like escape");

        assertTrue(containsId(matched, "9980"));
        assertTrue(containsId(matched, "9983"));
    }

    private static boolean containsId(List<Organization> organizations, String id) {
        return organizations.stream().anyMatch(org -> id.equals(org.getId()));
    }
}
