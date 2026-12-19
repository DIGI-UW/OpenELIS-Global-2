package org.openelisglobal.common.daoimpl;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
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
 * Matching a property against null finds the rows where that column is NULL,
 * the way {@code IS NULL} does, and no row that has a value.
 */
public class BaseDAOImplNullMatchTest extends BaseWebContextSensitiveTest {

    @Autowired
    private DataSource dataSource;

    @Autowired
    private OrganizationService organizationService;

    private JdbcTemplate jdbc;

    @Before
    public void seed() {
        jdbc = new JdbcTemplate(dataSource);
        cleanRows();
        jdbc.update("INSERT INTO clinlims.organization (id, name, short_name, mls_sentinel_lab_flag, is_active,"
                + " lastupdated) VALUES ('9970', 'Null Match No Short Name', NULL, 'N', 'Y', now())");
        jdbc.update("INSERT INTO clinlims.organization (id, name, short_name, mls_sentinel_lab_flag, is_active,"
                + " lastupdated) VALUES ('9971', 'Null Match With Short Name', 'NMSN', 'N', 'Y', now())");
    }

    @After
    public void cleanRows() {
        if (jdbc == null) {
            return;
        }
        jdbc.update("DELETE FROM clinlims.organization WHERE id IN ('9970', '9971')");
    }

    @Test
    public void getAllMatching_withNull_returnsOnlyRowsWhoseColumnIsNull() {
        List<Organization> matched = organizationService.getAllMatching("shortName", null);

        assertTrue(matched.stream().anyMatch(org -> "9970".equals(org.getId())));
        assertFalse(matched.stream().anyMatch(org -> "9971".equals(org.getId())));
        matched.forEach(org -> assertNull(org.getShortName()));
    }
}
