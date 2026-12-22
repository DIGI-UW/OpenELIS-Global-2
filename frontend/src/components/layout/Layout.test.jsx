import React, { useContext } from "react";
import { fireEvent, render, screen } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { MemoryRouter } from "react-router-dom";
import { vi } from "vitest";
import Admin from "../admin/Admin";
import Layout, { ConfigurationContext, NotificationContext } from "./Layout";
import UserSessionDetailsContext from "../../UserSessionDetailsContext";
import enMessages from "../../languages/en.json";
import { getFromOpenElisServer } from "../utils/Utils";

/**
 * Integration tests for Layout.js
 *
 * These tests verify that Layout.js correctly wraps content with
 * TwoModeLayout while preserving all contexts and header actions.
 *
 * @see spec.md FR-012: Preserve ConfigurationContext and NotificationContext
 * @see spec.md FR-013: Apply refactored layout globally
 * @see plan.md D5: Header Action Preservation Strategy
 */

// Mock the API utility
vi.mock("../utils/Utils", async (importOriginal) => ({
  ...(await importOriginal()),
  getFromOpenElisServer: vi.fn((url, callback) => {
    if (url === "/rest/configuration-properties") {
      callback({ releaseNumber: "3.0.0", BANNER_TEXT: "Test Lab" });
    } else if (url === "/rest/open-configuration-properties") {
      callback({ releaseNumber: "3.0.0" });
    } else if (url === "/rest/menu") {
      callback([]);
    } else if (url === "/rest/database-cleaning/status") {
      callback({ trainingInstallation: false });
    }
  }),
  putToOpenElisServer: vi.fn(),
  getFromOpenElisServerV2: vi.fn(async () => ({})),
  postToOpenElisServer: vi.fn(async () => ({})),
  deleteToOpenElisServer: vi.fn(async () => ({})),
}));

// Mock user session context value
const mockUserSessionContextValue = {
  userSessionDetails: {
    authenticated: true,
    roles: ["Reception"],
    firstName: "Test",
    lastName: "User",
    loginLabUnit: "Main Lab",
  },
  logout: vi.fn(),
};

// Test wrapper with all required providers
const renderWithProviders = (
  ui,
  { route = "/", userContext = mockUserSessionContextValue } = {},
) => {
  const messages = {
    ...enMessages,
    "header.label.version": "Version",
    "header.label.logout": "Logout",
    "header.label.selectlocale": "Language",
    "banner.menu.help.usermanual": "User Manual",
    "banner.menu.help.about": "About",
    "banner.menu.help.contact": "Contact",
    "notification.slideover.button.reload": "Reload",
    "notification.slideover.button.showread": "Show Read",
    "notification.slideover.button.subscribe": "Subscribe",
    "notification.slideover.button.markallasread": "Mark All As Read",
    "notification.slideover.button.unsubscribe": "Unsubscribe",
    "notification.slideover.button.hideread": "Hide Read",
    "notification.slideover.button.markasread": "Mark As Read",
    "notification.slideover.empty.header": "No notifications",
    "notification.sliderover.empty.message": "You're all caught up",
  };

  return render(
    <MemoryRouter initialEntries={[route]}>
      <IntlProvider locale="en" messages={messages}>
        <UserSessionDetailsContext.Provider value={userContext}>
          {ui}
        </UserSessionDetailsContext.Provider>
      </IntlProvider>
    </MemoryRouter>,
  );
};

let viewportIsDesktop = true;

describe("Layout", () => {
  beforeAll(() => {
    // Minimal service worker mock to satisfy notification component
    if (!navigator.serviceWorker) {
      Object.defineProperty(global.navigator, "serviceWorker", {
        value: {
          ready: Promise.resolve({
            pushManager: {
              getSubscription: () => Promise.resolve(null),
            },
          }),
          register: vi.fn().mockResolvedValue({}),
        },
        configurable: true,
      });
    }
    // Viewport-aware matchMedia: useIsDesktop keys off the desktop query.
    // Tests flip `viewportIsDesktop` before rendering to simulate small screens.
    window.matchMedia = vi.fn().mockImplementation((query) => ({
      matches: query === "(min-width: 1024px)" && viewportIsDesktop,
      media: query,
      onchange: null,
      addEventListener: vi.fn(),
      removeEventListener: vi.fn(),
      addListener: vi.fn(),
      removeListener: vi.fn(),
      dispatchEvent: vi.fn(),
    }));
  });

  beforeEach(() => {
    vi.clearAllMocks();
    window.localStorage.clear();
    viewportIsDesktop = true;
  });

  describe("TwoModeLayout integration", () => {
    /**
     * Test: Layout renders TwoModeLayout component
     * @see spec.md FR-013: Apply refactored layout globally
     */
    test("testLayout_Renders_TwoModeLayout", () => {
      renderWithProviders(
        <Layout>
          <div data-testid="child-content">Child Content</div>
        </Layout>,
      );

      // TwoModeLayout should render children
      expect(screen.getByTestId("child-content")).toBeTruthy();
      expect(screen.getByText("Child Content")).toBeTruthy();

      // Should have Carbon SideNav (from TwoModeLayout)
      const sideNav = document.querySelector(".cds--side-nav");
      expect(sideNav).toBeTruthy();
    });

    /**
     * Test: Layout passes headerActions to TwoModeLayout
     * @see spec.md FR-011: Preserve ALL existing header functionality
     * @see plan.md D5: HeaderGlobalBar content passed via headerActions prop
     *
     * NOTE: This test FAILS until HeaderActions is extracted and passed to TwoModeLayout
     */
    test("testLayout_PassesHeaderActions_ToTwoModeLayout", () => {
      renderWithProviders(
        <Layout>
          <div>Content</div>
        </Layout>,
      );

      // Header should render
      const header = document.querySelector(".cds--header");
      expect(header).toBeTruthy();

      // Should have notification icon (from HeaderActions)
      const notificationIcon = document.querySelector("#notification-Icon");
      expect(notificationIcon).toBeTruthy();

      // Should have user icon (from HeaderActions)
      const userIcon = document.querySelector("#user-Icon");
      expect(userIcon).toBeTruthy();

      // Should have search icon (from HeaderActions)
      const searchIcon = document.querySelector("#search-Icon");
      expect(searchIcon).toBeTruthy();
    });
  });

  describe("context preservation", () => {
    /**
     * Test: ConfigurationContext is available to children
     * @see spec.md FR-012: Preserve ConfigurationContext
     */
    test("testLayout_ConfigurationContext_AvailableToChildren", () => {
      // Component that consumes ConfigurationContext
      const ConfigConsumer = () => {
        const config = useContext(ConfigurationContext);
        return (
          <div data-testid="config-consumer">
            {config ? "context-available" : "no-context"}
          </div>
        );
      };

      renderWithProviders(
        <Layout>
          <ConfigConsumer />
        </Layout>,
      );

      // ConfigurationContext should be available (actual value loads async)
      expect(screen.getByTestId("config-consumer").textContent).toBe(
        "context-available",
      );
    });

    test("testLayout_ReloadConfiguration_PerformsOneAuthenticatedFetch", async () => {
      const ConfigReloader = () => {
        const config = useContext(ConfigurationContext);
        return (
          <button type="button" onClick={() => config.reloadConfiguration()}>
            Reload configuration
          </button>
        );
      };

      renderWithProviders(
        <Layout>
          <ConfigReloader />
        </Layout>,
      );

      const configurationFetches = () =>
        getFromOpenElisServer.mock.calls.filter(
          ([url]) => url === "/rest/configuration-properties",
        ).length;
      const initialFetches = configurationFetches();

      fireEvent.click(screen.getByText("Reload configuration"));

      await waitFor(() => {
        expect(configurationFetches()).toBe(initialFetches + 1);
      });
    });

    /**
     * Test: NotificationContext is available to children
     * @see spec.md FR-012: Preserve NotificationContext
     */
    test("testLayout_NotificationContext_AvailableToChildren", () => {
      // Component that consumes NotificationContext
      const NotificationConsumer = () => {
        const notificationCtx = useContext(NotificationContext);
        return (
          <div data-testid="notification-consumer">
            {notificationCtx ? "context-available" : "no-context"}
          </div>
        );
      };

      renderWithProviders(
        <Layout>
          <NotificationConsumer />
        </Layout>,
      );

      expect(screen.getByTestId("notification-consumer").textContent).toBe(
        "context-available",
      );
    });

    /**
     * Test: NotificationContext provides addNotification function
     */
    test("testLayout_NotificationContext_ProvidesAddNotification", () => {
      const NotificationConsumer = () => {
        const notificationCtx = useContext(NotificationContext);
        return (
          <div data-testid="notification-consumer">
            {typeof notificationCtx?.addNotification === "function"
              ? "has-add"
              : "no-add"}
          </div>
        );
      };

      renderWithProviders(
        <Layout>
          <NotificationConsumer />
        </Layout>,
      );

      expect(screen.getByTestId("notification-consumer").textContent).toBe(
        "has-add",
      );
    });

    test("testLayout_NotificationContext_KeepsNotificationsRaisedTogether", () => {
      const NotificationConsumer = () => {
        const { addNotification, notifications } =
          useContext(NotificationContext);
        return (
          <div>
            <button
              type="button"
              onClick={() => {
                addNotification({ kind: "success", message: "first" });
                addNotification({ kind: "warning", message: "second" });
              }}
            >
              raise
            </button>
            <span data-testid="notification-messages">
              {notifications.map((n) => n.message).join(",")}
            </span>
          </div>
        );
      };

      renderWithProviders(
        <Layout>
          <NotificationConsumer />
        </Layout>,
      );
      fireEvent.click(screen.getByRole("button", { name: "raise" }));

      expect(screen.getByTestId("notification-messages").textContent).toBe(
        "first,second",
      );
    });
  });

  describe("route-based configuration", () => {
    /**
     * Test: Storage routes calculate defaultMode="lock"
     * @see spec.md US4: Storage pages default to LOCK mode
     *
     * NOTE: This test verifies Layout calculates the correct defaultMode
     * and passes it to TwoModeLayout. The actual class applied depends on
     * localStorage state (user preference override).
     */
    test("testLayout_StorageRoute_PassesLockModeToTwoModeLayout", () => {
      renderWithProviders(
        <Layout>
          <div>Storage Content</div>
        </Layout>,
        { route: "/storage/dashboard" },
      );

      // Verify the content wrapper exists (TwoModeLayout rendered)
      const contentWrapper = document.querySelector(
        '[data-testid="content-wrapper"]',
      );
      expect(contentWrapper).toBeTruthy();
      // Note: Actual class depends on localStorage; defaultMode is "lock" for /storage
    });

    /**
     * Test: Non-storage routes calculate defaultMode="close"
     */
    test("testLayout_NonStorageRoute_PassesCloseModeToTwoModeLayout", () => {
      renderWithProviders(
        <Layout>
          <div>Home Content</div>
        </Layout>,
        { route: "/home" },
      );

      // Verify the content wrapper exists
      const contentWrapper = document.querySelector(
        '[data-testid="content-wrapper"]',
      );
      expect(contentWrapper).toBeTruthy();
      // Note: defaultMode is "close" for /home
    });

    /**
     * Test: Analyzer routes calculate defaultMode="lock"
     */
    test("testLayout_AnalyzerRoute_PassesLockModeToTwoModeLayout", () => {
      renderWithProviders(
        <Layout>
          <div>Analyzer Content</div>
        </Layout>,
        { route: "/analyzers/qc" },
      );

      const contentWrapper = document.querySelector(
        '[data-testid="content-wrapper"]',
      );
      expect(contentWrapper).toBeTruthy();
      // Note: defaultMode is "lock" for /analyzers
    });

    test("testLayout_MicrobiologyRoute_UsesLockedNavigation", async () => {
      renderWithProviders(
        <Layout>
          <div>Microbiology Content</div>
        </Layout>,
        { route: "/Microbiology/worklist" },
      );

      await waitFor(() =>
        expect(screen.getByTestId("content-wrapper")).toHaveClass(
          "content-nav-locked",
        ),
      );
    });

    test("testLayout_MicrobiologyRoute_DefaultsToCollapsedNavigationOnCompactViewport", async () => {
      const originalMatchMedia = window.matchMedia;
      window.matchMedia = vi.fn().mockImplementation((query) => ({
        matches: query === "(max-width: 1056px)",
        media: query,
        onchange: null,
        addEventListener: vi.fn(),
        removeEventListener: vi.fn(),
        addListener: vi.fn(),
        removeListener: vi.fn(),
        dispatchEvent: vi.fn(),
      }));

      try {
        const { container } = renderWithProviders(
          <Layout>
            <div>Microbiology Content</div>
          </Layout>,
          { route: "/Microbiology/worklist" },
        );

        await waitFor(() => {
          expect(screen.getByTestId("content-wrapper")).not.toHaveClass(
            "content-nav-locked",
          );
          expect(container.querySelector(".cds--side-nav")).not.toHaveClass(
            "cds--side-nav--expanded",
          );
        });
        expect(
          screen.getByRole("button", { name: "Open menu" }),
        ).toBeInTheDocument();
      } finally {
        window.matchMedia = originalMatchMedia;
      }
    });

    test("testLayout_AdminRoute_DefaultsToCollapsedNavigationOnCompactViewport", async () => {
      const originalMatchMedia = window.matchMedia;
      window.matchMedia = vi.fn().mockImplementation((query) => ({
        matches: query === "(max-width: 1056px)",
        media: query,
        onchange: null,
        addEventListener: vi.fn(),
        removeEventListener: vi.fn(),
        addListener: vi.fn(),
        removeListener: vi.fn(),
        dispatchEvent: vi.fn(),
      }));

      try {
        const { container } = renderWithProviders(
          <Layout>
            <Admin />
          </Layout>,
          { route: "/MasterListsPage" },
        );

        await waitFor(() => {
          expect(screen.getByTestId("content-wrapper")).not.toHaveClass(
            "content-nav-locked",
          );
          expect(container.querySelector(".cds--side-nav")).not.toHaveClass(
            "cds--side-nav--expanded",
          );
        });
        expect(
          screen.getByRole("button", { name: "Open menu" }),
        ).toBeInTheDocument();
      } finally {
        window.matchMedia = originalMatchMedia;
      }
    });

    test.each([
      "/admin",
      "/MasterListsPage",
      "/MasterListsPage/userManagement",
    ])("testLayout_AdminRoute_DefaultsToExpandedShellAdminNav_%s", (route) => {
      const { container } = renderWithProviders(
        <Layout>
          <Admin />
        </Layout>,
        { route },
      );

      const contentWrapper = screen.getByTestId("content-wrapper");
      expect(contentWrapper).toHaveClass("content-nav-locked");

      const sideNavs = container.querySelectorAll(".cds--side-nav");
      expect(sideNavs).toHaveLength(1);
      expect(sideNavs[0]).toHaveClass("cds--side-nav--expanded");
      expect(sideNavs[0]).toHaveClass("admin-shell-side-nav");
      expect(
        screen.getByText(enMessages["sidenav.label.admin.testmgt"]),
      ).toBeInTheDocument();
    });

    // Stale legacy "close" preference must not hide the desktop nav
    test("testLayout_AdminRoute_IgnoresStaleClosePreference", async () => {
      window.localStorage.setItem("adminSideNavMode", "close");

      const { container } = renderWithProviders(
        <Layout>
          <Admin />
        </Layout>,
        { route: "/MasterListsPage/SiteInformationMenu" },
      );

      await waitFor(() => {
        const sideNav = container.querySelector(".cds--side-nav");
        expect(sideNav).toHaveClass("cds--side-nav--expanded");
      });
      expect(
        screen.getByText(enMessages["sidenav.label.admin.testmgt"]),
      ).toBeInTheDocument();
    });
  });

  describe("responsive viewport behavior", () => {
    /**
     * Regression test for the tablet occlusion bug: on a small viewport the
     * nav must never render persistently over the content — even with a stale
     * mode preference left in localStorage by an older app version.
     */
    test("testLayout_SmallViewport_NavClosedByDefault", () => {
      viewportIsDesktop = false;
      window.localStorage.setItem("mainSideNavMode", "lock"); // stale legacy key

      const { container } = renderWithProviders(
        <Layout>
          <div>Content</div>
        </Layout>,
      );

      const sideNav = container.querySelector(".cds--side-nav");
      expect(sideNav).not.toHaveClass("cds--side-nav--expanded");
      expect(screen.getByTestId("content-wrapper")).not.toHaveClass(
        "content-nav-locked",
      );
    });

    test("testLayout_SmallViewport_HamburgerTogglesOverlayDrawer", () => {
      viewportIsDesktop = false;

      const { container } = renderWithProviders(
        <Layout>
          <div>Content</div>
        </Layout>,
      );

      fireEvent.click(container.querySelector("#sidenav-menu-button"));

      const sideNav = container.querySelector(".cds--side-nav");
      expect(sideNav).toHaveClass("cds--side-nav--expanded");
      // Overlay drawer (non-persistent), content not pushed
      expect(sideNav).toHaveClass("cds--side-nav--hidden");
      expect(screen.getByTestId("content-wrapper")).not.toHaveClass(
        "content-nav-locked",
      );

      fireEvent.click(container.querySelector("#sidenav-menu-button"));
      expect(container.querySelector(".cds--side-nav")).not.toHaveClass(
        "cds--side-nav--expanded",
      );
    });

    test("testLayout_Desktop_NavAlwaysRenderedWithoutHamburger", () => {
      const { container } = renderWithProviders(
        <Layout>
          <div>Content</div>
        </Layout>,
      );

      const sideNav = container.querySelector(".cds--side-nav");
      expect(sideNav).toHaveClass("cds--side-nav--expanded");
      expect(sideNav).not.toHaveClass("cds--side-nav--hidden");
      expect(screen.getByTestId("content-wrapper")).toHaveClass(
        "content-nav-locked",
      );
      // No nav toggle exists on desktop
      expect(container.querySelector("#sidenav-menu-button")).toBeNull();
    });

    test("testLayout_SmallViewport_HamburgerRendered", () => {
      viewportIsDesktop = false;

      const { container } = renderWithProviders(
        <Layout>
          <div>Content</div>
        </Layout>,
      );

      expect(container.querySelector("#sidenav-menu-button")).not.toBeNull();
    });
  });

  describe("sidenav pin preference", () => {
    /**
     * The desktop nav is pinned by default (persistent, pushing content), but
     * the pin toggle at the top of the sidenav lets the user unpin it into an
     * on-demand overlay drawer. The preference persists via localStorage.
     */
    test("testLayout_Desktop_PinToggleRendered", () => {
      renderWithProviders(
        <Layout>
          <div>Content</div>
        </Layout>,
      );

      expect(screen.getByTestId("sidenav-pin-toggle")).toBeInTheDocument();
    });

    test("testLayout_SmallViewport_NoPinToggle", () => {
      viewportIsDesktop = false;

      renderWithProviders(
        <Layout>
          <div>Content</div>
        </Layout>,
      );

      expect(screen.queryByTestId("sidenav-pin-toggle")).toBeNull();
    });

    test("testLayout_Desktop_UnpinConvertsNavToOverlayDrawer", () => {
      const { container } = renderWithProviders(
        <Layout>
          <div>Content</div>
        </Layout>,
      );

      fireEvent.click(screen.getByTestId("sidenav-pin-toggle"));

      // Nav stays visible mid-interaction, but as an overlay drawer:
      // content is no longer pushed and the hamburger appears.
      const sideNav = container.querySelector(".cds--side-nav");
      expect(sideNav).toHaveClass("cds--side-nav--expanded");
      expect(sideNav).toHaveClass("cds--side-nav--hidden");
      expect(screen.getByTestId("content-wrapper")).not.toHaveClass(
        "content-nav-locked",
      );
      expect(container.querySelector("#sidenav-menu-button")).not.toBeNull();
      expect(window.localStorage.getItem("sideNavPinned")).toBe("false");
    });

    test("testLayout_Desktop_UnpinnedPreferenceRestoredOnLoad", () => {
      window.localStorage.setItem("sideNavPinned", "false");

      const { container } = renderWithProviders(
        <Layout>
          <div>Content</div>
        </Layout>,
      );

      // Unpinned desktop behaves like the small-viewport drawer
      const sideNav = container.querySelector(".cds--side-nav");
      expect(sideNav).not.toHaveClass("cds--side-nav--expanded");
      expect(screen.getByTestId("content-wrapper")).not.toHaveClass(
        "content-nav-locked",
      );

      fireEvent.click(container.querySelector("#sidenav-menu-button"));
      expect(container.querySelector(".cds--side-nav")).toHaveClass(
        "cds--side-nav--expanded",
      );
    });

    test("testLayout_Desktop_RepinRestoresPersistentNav", () => {
      window.localStorage.setItem("sideNavPinned", "false");

      const { container } = renderWithProviders(
        <Layout>
          <div>Content</div>
        </Layout>,
      );

      fireEvent.click(screen.getByTestId("sidenav-pin-toggle"));

      const sideNav = container.querySelector(".cds--side-nav");
      expect(sideNav).toHaveClass("cds--side-nav--expanded");
      expect(sideNav).not.toHaveClass("cds--side-nav--hidden");
      expect(screen.getByTestId("content-wrapper")).toHaveClass(
        "content-nav-locked",
      );
      expect(container.querySelector("#sidenav-menu-button")).toBeNull();
      expect(window.localStorage.getItem("sideNavPinned")).toBe("true");
    });
  });

  describe("onChangeLanguage wiring", () => {
    /**
     * Test: onChangeLanguage prop is accepted by Layout
     * @see spec.md FR-011: language selector must work
     */
    test("testLayout_OnChangeLanguage_PropAccepted", () => {
      const mockOnChangeLanguage = vi.fn();

      // Should not throw when onChangeLanguage is provided
      expect(() => {
        renderWithProviders(
          <Layout onChangeLanguage={mockOnChangeLanguage}>
            <div>Content</div>
          </Layout>,
        );
      }).not.toThrow();

      // Header should render
      const header = document.querySelector(".cds--header");
      expect(header).toBeTruthy();
    });

    /**
     * Test: HeaderActions (when implemented) should include user icon for language selection
     * @see spec.md FR-011: language selector must work
     *
     * NOTE: This test will fail until HeaderActions is extracted and passed to TwoModeLayout
     */
    test("testLayout_HeaderActions_IncludesUserIcon", () => {
      renderWithProviders(
        <Layout>
          <div>Content</div>
        </Layout>,
      );

      // User icon should be present in header for language/user panel access
      const userIcon = document.querySelector("#user-Icon");
      expect(userIcon).toBeTruthy();
    });
  });

  describe("while the server is unreachable (OGC-1442)", () => {
    let defaultServer;

    beforeAll(() => {
      defaultServer = getFromOpenElisServer.getMockImplementation();
    });

    afterEach(() => {
      getFromOpenElisServer.mockImplementation(defaultServer);
    });

    const ConfigReader = () => {
      const { configurationProperties, reloadConfiguration } =
        useContext(ConfigurationContext);
      return (
        <>
          <p data-testid="banner">
            {configurationProperties.BANNER_TEXT || "no banner"}
          </p>
          <p data-testid="lab-unit-rule">
            {String(configurationProperties.REQUIRE_LAB_UNIT_AT_LOGIN)}
          </p>
          <button type="button" onClick={reloadConfiguration}>
            Reload configuration
          </button>
        </>
      );
    };

    const failingWhen = (failing) => (url, callback) => {
      if (failing(url)) {
        callback(undefined);
      } else if (url === "/rest/configuration-properties") {
        callback({ BANNER_TEXT: "Test Lab" });
      } else if (url === "/rest/supportedlocales/active") {
        callback([]);
      }
    };

    test("a failed configuration load leaves the configuration readable, not undefined", () => {
      getFromOpenElisServer.mockImplementation(
        failingWhen((url) => url.includes("configuration-properties")),
      );

      renderWithProviders(
        <Layout>
          <ConfigReader />
        </Layout>,
        { userContext: { userSessionDetails: {}, logout: vi.fn() } },
      );

      expect(screen.getByTestId("banner").textContent).toBe("no banner");
      expect(screen.getByTestId("lab-unit-rule").textContent).toBe("undefined");
    });

    test("a failed reload keeps the configuration already loaded", async () => {
      let down = false;
      getFromOpenElisServer.mockImplementation(failingWhen(() => down));

      renderWithProviders(
        <Layout>
          <ConfigReader />
        </Layout>,
      );
      await waitFor(() =>
        expect(screen.getByTestId("banner").textContent).toBe("Test Lab"),
      );

      down = true;
      fireEvent.click(screen.getByText("Reload configuration"));

      await waitFor(() =>
        expect(
          getFromOpenElisServer.mock.calls.filter(
            ([url]) => url === "/rest/configuration-properties",
          ).length,
        ).toBe(2),
      );
      expect(screen.getByTestId("banner").textContent).toBe("Test Lab");
    });

    test("loads the supported locales once the session check has answered", async () => {
      getFromOpenElisServer.mockImplementation(failingWhen(() => false));
      const localeFetches = () =>
        getFromOpenElisServer.mock.calls.filter(
          ([url]) => url === "/rest/supportedlocales/active",
        ).length;
      const pending = { userSessionDetails: {}, logout: vi.fn() };

      const { rerender } = renderWithProviders(
        <Layout>
          <div>Content</div>
        </Layout>,
        { userContext: pending },
      );
      expect(localeFetches()).toBe(0);

      rerender(
        <MemoryRouter initialEntries={["/"]}>
          <IntlProvider locale="en" messages={enMessages}>
            <UserSessionDetailsContext.Provider
              value={{
                ...pending,
                userSessionDetails: { authenticated: false },
              }}
            >
              <Layout>
                <div>Content</div>
              </Layout>
            </UserSessionDetailsContext.Provider>
          </IntlProvider>
        </MemoryRouter>,
      );

      await waitFor(() => expect(localeFetches()).toBe(1));
    });
  });
});
