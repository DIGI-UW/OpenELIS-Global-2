package org.openelisglobal.menu.service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.apache.commons.validator.GenericValidator;
import org.openelisglobal.common.service.AuditableBaseObjectServiceImpl;
import org.openelisglobal.common.util.URLUtil;
import org.openelisglobal.common.util.UserContextHolder;
import org.openelisglobal.menu.dao.MenuDAO;
import org.openelisglobal.menu.util.MenuItem;
import org.openelisglobal.menu.util.MenuUtil;
import org.openelisglobal.menu.valueholder.Menu;
import org.openelisglobal.systemmodule.service.SystemModuleUrlService;
import org.openelisglobal.systemmodule.valueholder.SystemModuleParam;
import org.openelisglobal.systemmodule.valueholder.SystemModuleUrl;
import org.openelisglobal.userrole.service.UserRoleService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.MultiValueMap;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.UriComponentsBuilder;

@Service
public class MenuServiceImpl extends AuditableBaseObjectServiceImpl<Menu, String> implements MenuService {

    // The interceptor's admin bypass; some contexts grant only ROLE_ADMIN.
    private static final Set<String> ADMIN_AUTHORITIES = Set.of("ROLE_GLOBAL_ADMIN", "ROLE_ADMIN");

    // Switching either of these off removes the only way back into Admin, or the
    // Home link, with no on-screen way to undo it (issue #5901). Checked here so
    // all three save endpoints in MenuController are covered, not just the UI.
    private static final Set<String> PROTECTED_ELEMENT_IDS = Set.of("menu_administration", "menu_home");

    @Autowired
    protected MenuDAO baseObjectDAO;

    @Autowired
    private SystemModuleUrlService systemModuleUrlService;

    @Autowired
    private UserRoleService userRoleService;

    @Autowired
    private UserContextHolder userContextHolder;

    MenuServiceImpl() {
        super(Menu.class);
        // Menu rows carry globally visible navigation configuration (action URL,
        // active flag, section style, icon), so changes need an attributable
        // trail. saveHistory only writes when getChanges() finds a real diff, so
        // the tree-wide saves that rebuild navigation stay silent.
        this.auditTrailLog = true;
    }

    @Override
    protected MenuDAO getBaseObjectDAO() {
        return baseObjectDAO;
    }

    @Override
    @Transactional(readOnly = true)
    public Menu getMenuByElementId(String elementId) {
        return getMatch("elementId", elementId).orElse(null);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Menu> getAllActiveMenus() {
        return getAllMatching("isActive", true);
    }

    @Override
    @Transactional
    public MenuItem save(MenuItem menuItem) {
        MenuItem item = saveMenuItem(menuItem);
        rebuildAfterCommit();
        return item;
    }

    @Override
    @Transactional
    public List<MenuItem> save(List<MenuItem> menuItems) {
        List<MenuItem> menuItemsNew = new ArrayList<>();
        for (MenuItem menuItem : menuItems) {
            MenuItem item = saveMenuItem(menuItem);
            menuItemsNew.add(item);
        }
        rebuildAfterCommit();
        return menuItemsNew;
    }

    private void rebuildAfterCommit() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    MenuUtil.forceRebuild();
                }
            });
        } else {
            MenuUtil.forceRebuild();
        }
    }

    private MenuItem saveMenuItem(MenuItem menuItem) {
        Menu menu = menuItem.getMenu();
        Menu oldMenu;
        if (GenericValidator.isBlankOrNull(menu.getId())) {
            oldMenu = getMatch("elementId", menu.getElementId()).orElse(null);
        } else {
            oldMenu = get(menu.getId());
        }

        // Resolved against the persisted row's own elementId, not the payload's,
        // so a request carrying a protected row's id with elementId omitted or
        // spoofed still gets caught.
        String protectedCheckElementId = oldMenu != null ? oldMenu.getElementId() : menu.getElementId();
        if (PROTECTED_ELEMENT_IDS.contains(protectedCheckElementId) && !menu.getIsActive()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "menu entry " + protectedCheckElementId
                    + " must stay switched on; turning it off would remove the only way into it");
        }

        if (oldMenu == null) {
            MenuUtil.updateMenu(menu);
        } else {
            // Detach before mutating. The audit trail in AuditableBaseObjectServiceImpl
            // reloads the row to diff old against new, and inside one persistence
            // context that reload hands back this very instance -- already carrying
            // the edits, so every change looks like no change and nothing is
            // recorded. Detached, the reload reads the persisted state and the diff
            // is real; BaseDAOImpl.update merges, so the write itself is unaffected.
            getBaseObjectDAO().evict(oldMenu);
            boolean edited = !Objects.equals(oldMenu.getActionURL(), menu.getActionURL())
                    || oldMenu.getIsActive() != menu.getIsActive();
            oldMenu.setActionURL(menu.getActionURL());
            oldMenu.setIsActive(menu.getIsActive());
            if (menu.isPresentationStyleSpecified()) {
                String style = normalize(menu.getPresentationStyle());
                if (style != null && !"section".equals(style)) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported menu presentation style");
                }
                edited |= !Objects.equals(oldMenu.getPresentationStyle(), style);
                oldMenu.setPresentationStyle(style);
            }
            if (menu.isIconSpecified()) {
                String icon = normalize(menu.getIcon());
                if (icon != null && !icon.matches("[a-z][a-z0-9-]{0,59}")) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid menu icon name");
                }
                edited |= !Objects.equals(oldMenu.getIcon(), icon);
                oldMenu.setIcon(icon);
            }
            // The menu configuration file no longer changes a row someone edited here.
            if (edited) {
                oldMenu.setConfigSource(MenuConfigurationSeeder.FROM_ADMIN);
            }
            menuItem.setMenu(save(oldMenu));
        }

        List<MenuItem> oldChildren = menuItem.getChildMenus();
        menuItem.setChildMenus(new ArrayList<>());
        for (MenuItem oldChild : oldChildren) {
            menuItem.getChildMenus().add(saveMenuItem(oldChild));
        }
        return menuItem;
    }

    @Override
    @Transactional(readOnly = true)
    public List<MenuItem> filterByPrivilege(List<MenuItem> menuTree) {
        if (holdsAdminAuthority()) {
            return menuTree;
        }
        String sysUserId = userContextHolder.getCurrentSysUserId();
        if (GenericValidator.isBlankOrNull(sysUserId)) {
            return menuTree;
        }

        Set<String> permittedModules = userRoleService.getAllPermittedPagesForUser(sysUserId);
        Map<String, List<SystemModuleUrl>> urlsByPath = systemModuleUrlService.getAll().stream()
                .collect(Collectors.groupingBy(SystemModuleUrl::getUrlPath));
        Set<String> visibleElementIds = new HashSet<>();
        collectIndependentlyVisible(menuTree, permittedModules, urlsByPath, visibleElementIds);

        // filterByIncludes adds ancestors, so emptied folders drop out.
        return MenuUtil.filterByIncludes(menuTree, visibleElementIds, Collections.emptySet());
    }

    private boolean holdsAdminAuthority() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getAuthorities().stream().map(GrantedAuthority::getAuthority)
                .anyMatch(ADMIN_AUTHORITIES::contains);
    }

    private void collectIndependentlyVisible(List<MenuItem> menuItems, Set<String> permittedModules,
            Map<String, List<SystemModuleUrl>> urlsByPath, Set<String> visibleElementIds) {
        for (MenuItem menuItem : menuItems) {
            if (isIndependentlyVisible(menuItem, permittedModules, urlsByPath)) {
                visibleElementIds.add(menuItem.getMenu().getElementId());
            }
            collectIndependentlyVisible(menuItem.getChildMenus(), permittedModules, urlsByPath, visibleElementIds);
        }
    }

    private boolean isIndependentlyVisible(MenuItem menuItem, Set<String> permittedModules,
            Map<String, List<SystemModuleUrl>> urlsByPath) {
        String actionURL = menuItem.getMenu().getActionURL();
        if (GenericValidator.isBlankOrNull(actionURL)) {
            // A childless node with no URL is a placeholder (menu_billing).
            return menuItem.getChildMenus().isEmpty();
        }

        List<SystemModuleUrl> candidates = urlsByPath.get(URLUtil.getResourcePath(actionURL));
        if (candidates == null || candidates.isEmpty()) {
            return true;
        }

        MultiValueMap<String, String> queryParams = UriComponentsBuilder.fromUriString(actionURL).build()
                .getQueryParams();
        boolean anyCandidateApplies = false;
        for (SystemModuleUrl candidate : candidates) {
            if (!paramMatches(candidate.getParam(), queryParams)) {
                continue;
            }
            anyCandidateApplies = true;
            if (permittedModules.contains(candidate.getSystemModule().getSystemModuleName())) {
                return true;
            }
        }
        return !anyCandidateApplies;
    }

    private boolean paramMatches(SystemModuleParam param, MultiValueMap<String, String> queryParams) {
        return param == null || Objects.equals(param.getValue(), queryParams.getFirst(param.getName()));
    }

    private String normalize(String value) {
        return GenericValidator.isBlankOrNull(value) ? null : value.trim();
    }
}
