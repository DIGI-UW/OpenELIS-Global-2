package org.openelisglobal.menu;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.menu.service.MenuService;
import org.openelisglobal.menu.util.MenuItem;
import org.openelisglobal.menu.util.MenuUtil;
import org.openelisglobal.menu.valueholder.Menu;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * menu_administration and menu_home must never save as inactive: one switch
 * would otherwise hide the only way into Admin, or the Home link, with no way
 * back from the UI (issue #5901). All three save endpoints in MenuController
 * route through MenuService.save, so the check belongs in MenuServiceImpl, the
 * way MenuPresentationIntegrationTest exercises other save validation there.
 *
 * <p>
 * The test class carries no class-level {@code @Transactional}: like
 * BaseWebContextSensitiveTest's default, each call to a {@code @Transactional}
 * service method runs and commits (or rolls back) in its own real transaction,
 * which is what the batch-rejection test below depends on.
 */
public class MenuProtectedEntrySaveIntegrationTest extends BaseWebContextSensitiveTest {
    @PersistenceContext
    private EntityManager entityManager;
    @Autowired
    private MenuService menus;

    @Before
    public void fixture() throws Exception {
        executeDataSetWithStateManagement("testdata/test-menu-protected-entries.xml");
        MenuUtil.forceRebuild();
    }

    private MenuItem inactiveRequest(String elementId) {
        Menu edit = new Menu();
        edit.setElementId(elementId);
        edit.setIsActive(false);
        MenuItem request = new MenuItem();
        request.setMenu(edit);
        return request;
    }

    @Test
    public void savingAdministrationEntryInactive_isRejectedAndLeavesItActive() {
        try {
            menus.save(inactiveRequest("menu_administration"));
            fail("expected the save to be refused");
        } catch (ResponseStatusException e) {
            assertEquals(HttpStatus.BAD_REQUEST, e.getStatusCode());
            assertTrue(e.getReason(), e.getReason().contains("menu_administration"));
        }
        assertTrue(menus.getMenuByElementId("menu_administration").getIsActive());
    }

    @Test
    public void savingHomeEntryInactive_isRejectedAndLeavesItActive() {
        try {
            menus.save(inactiveRequest("menu_home"));
            fail("expected the save to be refused");
        } catch (ResponseStatusException e) {
            assertEquals(HttpStatus.BAD_REQUEST, e.getStatusCode());
            assertTrue(e.getReason(), e.getReason().contains("menu_home"));
        }
        assertTrue(menus.getMenuByElementId("menu_home").getIsActive());
    }

    @Test
    public void listSaveWithOneProtectedEntryInactive_rejectsTheWholeBatchAtomically() {
        MenuItem validOtherEntry = new MenuItem();
        Menu reports = new Menu();
        reports.setElementId("menu_reports");
        reports.setIsActive(false);
        validOtherEntry.setMenu(reports);

        try {
            // menu_reports is first in the list, so its write would already have gone
            // to the database before the loop reaches menu_home and throws.
            menus.save(List.of(validOtherEntry, inactiveRequest("menu_home")));
            fail("expected the batch to be refused");
        } catch (ResponseStatusException e) {
            assertEquals(HttpStatus.BAD_REQUEST, e.getStatusCode());
        }
        // save(List) is @Transactional on its own (no ambient test transaction here),
        // so the exception must roll the whole batch back, including the entry that
        // was valid on its own and came before the rejected one.
        assertTrue("an entry ahead of the rejected one in the same save must not be committed",
                menus.getMenuByElementId("menu_reports").getIsActive());
    }

    @Test
    public void administrationEntryCanStillBeEditedWhileStayingActive() {
        Menu edit = new Menu();
        edit.setElementId("menu_administration");
        edit.setIsActive(true);
        edit.setIcon("settings");
        MenuItem request = new MenuItem();
        request.setMenu(edit);

        menus.save(request);

        Menu stored = menus.getMenuByElementId("menu_administration");
        assertTrue(stored.getIsActive());
        assertEquals("settings", stored.getIcon());
    }

    @Test
    public void ordinaryEntryCanStillBeSwitchedOff() {
        Menu edit = new Menu();
        edit.setElementId("menu_reports");
        edit.setIsActive(false);
        MenuItem request = new MenuItem();
        request.setMenu(edit);

        menus.save(request);

        assertFalse(menus.getMenuByElementId("menu_reports").getIsActive());
    }

    @Test
    public void aNestedProtectedChildEntryInactiveIsAlsoRejected() {
        // saveMenuItem recurses over the request's own childMenus, independent of
        // the stored parent/child relationship, so a protected entry nested under
        // an unrelated parent must be caught too.
        MenuItem parent = new MenuItem();
        Menu reports = new Menu();
        reports.setElementId("menu_reports");
        reports.setIsActive(true);
        parent.setMenu(reports);
        parent.setChildMenus(List.of(inactiveRequest("menu_home")));

        try {
            menus.save(parent);
            fail("expected the nested protected child to be refused");
        } catch (ResponseStatusException e) {
            assertEquals(HttpStatus.BAD_REQUEST, e.getStatusCode());
            assertTrue(e.getReason(), e.getReason().contains("menu_home"));
        }
        assertTrue(menus.getMenuByElementId("menu_home").getIsActive());
    }

    @Test
    public void aPayloadCarryingAProtectedRowsIdWithElementIdOmittedIsStillRejected() {
        // The check must key off the persisted row, not a client-supplied field:
        // a request naming the row by id alone, with elementId left blank, must not
        // slip past the guard.
        String homeId = menus.getMenuByElementId("menu_home").getId();
        Menu edit = new Menu();
        edit.setId(homeId);
        edit.setIsActive(false);
        MenuItem request = new MenuItem();
        request.setMenu(edit);

        try {
            menus.save(request);
            fail("expected the save to be refused even without elementId in the payload");
        } catch (ResponseStatusException e) {
            assertEquals(HttpStatus.BAD_REQUEST, e.getStatusCode());
            assertTrue(e.getReason(), e.getReason().contains("menu_home"));
        }
        assertTrue(menus.getMenuByElementId("menu_home").getIsActive());
    }

    @Test
    @Transactional
    public void anAlreadyInactiveProtectedEntryCanStillBeSwitchedBackOn() {
        // A lab whose Administration or Home entry was already off (legacy data, or
        // switched off before this fix shipped) must have a way out: the guard only
        // ever blocks turning isActive to false, never to true.
        Menu administration = menus.getMenuByElementId("menu_administration");
        administration.setIsActive(false);
        entityManager.merge(administration);
        entityManager.flush();
        entityManager.clear();

        Menu edit = new Menu();
        edit.setElementId("menu_administration");
        edit.setIsActive(true);
        MenuItem request = new MenuItem();
        request.setMenu(edit);

        menus.save(request);

        assertTrue(menus.getMenuByElementId("menu_administration").getIsActive());
    }

    @Test
    @Transactional
    public void reSavingAProtectedEntryThatIsAlreadyInactiveIsStillRejected() {
        // Simulate the pre-fix broken state directly through the EntityManager,
        // bypassing the service, so the check is proven not to depend on the row's
        // current state. This one method opts into a real Spring-managed
        // transaction (rolled back automatically after the test) purely so the
        // direct entityManager write below is legal.
        Menu administration = menus.getMenuByElementId("menu_administration");
        administration.setIsActive(false);
        entityManager.merge(administration);
        entityManager.flush();
        entityManager.clear();

        try {
            menus.save(inactiveRequest("menu_administration"));
            fail("expected the save to be refused even though the row was already inactive");
        } catch (ResponseStatusException e) {
            assertEquals(HttpStatus.BAD_REQUEST, e.getStatusCode());
        }
    }
}
