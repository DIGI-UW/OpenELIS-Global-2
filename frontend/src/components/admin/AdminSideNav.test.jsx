// Tests for the Test Catalog Management entry in the admin SideNav.

// ========== MOCKS (before imports) ==========
const mockHistory = { push: vi.fn() };
let mockLocation = { pathname: "/MasterListsPage", search: "" };

vi.mock("react-router-dom", async (importOriginal) => {
  const actual = await importOriginal();
  return {
    ...actual,
    useHistory: () => mockHistory,
    useLocation: () => mockLocation,
  };
});

// The nav fetches the open test's name for the "Editing: <name>" context line.
vi.mock("../utils/Utils", () => ({
  getFromOpenElisServer: vi.fn((_endpoint, callback) =>
    callback({ name: "Hemoglobin" }),
  ),
}));

// ========== IMPORTS ==========
import React from "react";
import { render, act, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import AdminSideNav from "./AdminSideNav";
import { announceTestSaved } from "./testCatalog/testSavedSignal";
import { V1_SECTIONS } from "./testCatalog/sectionConfig";
import { SAMPLE_TYPE_SECTIONS } from "./sampleTypeManagement/sectionConfig";
import { LAB_UNIT_SECTIONS } from "./labUnitManagement/sectionConfig";
import { MICROBIOLOGY_REFERENCE_SECTIONS } from "./microbiologyReference/sectionConfig";
import messages from "../../languages/en.json";

const renderNav = () =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <AdminSideNav />
    </IntlProvider>,
  );

beforeEach(() => vi.clearAllMocks());

describe("AdminSideNav — Test Catalog Management entry", () => {
  it("does not expose the superseded Analyzer Test Name mapping screen", () => {
    const { container } = renderNav();

    expect(screen.queryByText("Analyzer Test Name")).not.toBeInTheDocument();
    expect(container.querySelector('a[href$="/AnalyzerTestName"]')).toBeNull();
  });

  it("opens Distribution Lists from the Notifications group (OGC-1506 FR-B7)", () => {
    const { container } = renderNav();

    const link = container.querySelector(
      'a[href$="/MasterListsPage/notificationTriggerConfig/lists"]',
    );
    expect(link).not.toBeNull();
    expect(link).toHaveTextContent(
      messages["sidenav.label.admin.notifications.lists"],
    );
  });

  it("builds every microbiology reference route from shared section config", () => {
    mockLocation = {
      pathname: "/MasterListsPage/MicrobiologyReference/organisms",
      search: "",
    };
    const { container } = renderNav();

    MICROBIOLOGY_REFERENCE_SECTIONS.forEach(({ key }) => {
      expect(
        container
          .querySelector(`[data-testid="microbiology-reference-${key}"]`)
          .getAttribute("href"),
      ).toBe(`/MasterListsPage/MicrobiologyReference/${key}`);
    });
    expect(
      container
        .querySelector('[data-testid="microbiology-reference-organisms"]')
        .getAttribute("aria-current"),
    ).toBe("page");
  });

  it("lists all 9 sections but DISABLED (not navigable) off an editor route", () => {
    mockLocation = { pathname: "/MasterListsPage/reflex", search: "" };
    const { container } = renderNav();

    V1_SECTIONS.forEach((key) => {
      const item = container.querySelector(`[data-cy="section-${key}"]`);
      // present (breadth is always visible) ...
      expect(item).not.toBeNull();
      // ... but disabled and not a link to anywhere
      expect(item.getAttribute("aria-disabled")).toBe("true");
      expect(item.getAttribute("href")).toBeNull();
      expect(item.getAttribute("aria-describedby")).toBe(
        "testCatalogSectionsHelp",
      );
    });

    // the helper caption explains how to enable them
    const help = container.querySelector(
      '[data-cy="testCatalogSectionsContext"]',
    );
    expect(help).not.toBeNull();
    expect(help.textContent).toBe("Click a test to edit its sections");

    // the list item is present and labelled as the entry (not "back")
    const list = container.querySelector('[data-cy="testCatalogList"]');
    expect(list).not.toBeNull();
    expect(list.textContent).toBe("Test Catalogue Editor");
  });

  it("makes the 9 sections live routed links when editing a test", () => {
    mockLocation = {
      pathname: "/MasterListsPage/TestCatalogEditor/7/methods",
      search: "",
    };
    const { container } = renderNav();

    V1_SECTIONS.forEach((key) => {
      const item = container.querySelector(`[data-cy="section-${key}"]`);
      expect(item).not.toBeNull();
      expect(item.getAttribute("aria-disabled")).toBeNull();
    });
    // each links to the routed section URL
    expect(
      container
        .querySelector('[data-cy="section-ranges"]')
        .getAttribute("href"),
    ).toBe("/MasterListsPage/TestCatalogEditor/7/ranges");
    // the active section (methods) is aria-current; others are not
    expect(
      container
        .querySelector('[data-cy="section-methods"]')
        .getAttribute("aria-current"),
    ).toBe("page");
    expect(
      container
        .querySelector('[data-cy="section-basic-info"]')
        .getAttribute("aria-current"),
    ).toBeNull();

    // wayfinding: list item flips to "back to list", context names the test
    expect(
      container.querySelector('[data-cy="testCatalogList"]').textContent,
    ).toBe("← All Tests");
    expect(
      container.querySelector('[data-cy="testCatalogSectionsContext"]')
        .textContent,
    ).toBe("Editing: Hemoglobin");
  });

  it("falls back to a generic context label when the test name can't load", async () => {
    const { getFromOpenElisServer } = await import("../utils/Utils");
    getFromOpenElisServer.mockImplementationOnce((_endpoint, callback) =>
      callback(null),
    );
    mockLocation = {
      pathname: "/MasterListsPage/TestCatalogEditor/7/methods",
      search: "",
    };
    const { container } = renderNav();
    expect(
      container.querySelector('[data-cy="testCatalogSectionsContext"]')
        .textContent,
    ).toBe("Editing test");
  });

  it("names the test as saved after a Basic Info save, and stops listening once closed", async () => {
    const { getFromOpenElisServer } = await import("../utils/Utils");
    mockLocation = {
      pathname: "/MasterListsPage/TestCatalogEditor/7/basic-info",
      search: "",
    };
    const { container, unmount } = renderNav();
    const context = () =>
      container.querySelector('[data-cy="testCatalogSectionsContext"]')
        .textContent;
    expect(context()).toBe("Editing: Hemoglobin");

    getFromOpenElisServer.mockImplementation((_endpoint, callback) =>
      callback({ name: "Hemoglobin A1c(Whole Blood)" }),
    );
    act(() => announceTestSaved("7"));
    expect(context()).toBe("Editing: Hemoglobin A1c(Whole Blood)");

    act(() => {
      unmount();
    });
    const calls = getFromOpenElisServer.mock.calls.length;
    act(() => announceTestSaved("7"));
    expect(getFromOpenElisServer.mock.calls.length).toBe(calls);
    getFromOpenElisServer.mockImplementation((_endpoint, callback) =>
      callback({ name: "Hemoglobin" }),
    );
  });

  it("aborts the in-flight test-name fetch on unmount", async () => {
    const { getFromOpenElisServer } = await import("../utils/Utils");
    mockLocation = {
      pathname: "/MasterListsPage/TestCatalogEditor/7/methods",
      search: "",
    };
    const { unmount } = renderNav();
    // getFromOpenElisServer(endpoint, callback, signal) — the 3rd arg
    const signal = getFromOpenElisServer.mock.calls.at(-1)[2];
    expect(signal).toBeInstanceOf(AbortSignal);
    expect(signal.aborted).toBe(false);
    // act() so React 17 flushes the passive-effect cleanup synchronously
    act(() => {
      unmount();
    });
    expect(signal.aborted).toBe(true);
  });

  it("shows entity links first, then only the sample-type sections, when editing a sample type", () => {
    mockLocation = {
      pathname: "/MasterListsPage/SampleTypeEditor/38/basic-info",
      search: "",
    };
    const { container } = renderNav();

    const sampleTypesLink = container.querySelector(
      '[data-cy="sampleTypeManagement"]',
    );
    const testsLink = container.querySelector('[data-cy="testCatalogList"]');
    expect(sampleTypesLink.textContent).toBe("← All Sample Types");
    expect(testsLink.textContent).toBe("Test Catalogue Editor");

    // both entity links precede the editing caption and its sections
    const caption = container.querySelector(
      '[data-cy="sampleTypeSectionsContext"]',
    );
    expect(caption).not.toBeNull();
    expect(
      sampleTypesLink.compareDocumentPosition(testsLink) &
        Node.DOCUMENT_POSITION_FOLLOWING,
    ).toBeTruthy();
    expect(
      testsLink.compareDocumentPosition(caption) &
        Node.DOCUMENT_POSITION_FOLLOWING,
    ).toBeTruthy();

    // sample-type sections are live routed links
    SAMPLE_TYPE_SECTIONS.forEach((key) => {
      const item = container.querySelector(
        `[data-cy="sampleType-section-${key}"]`,
      );
      expect(item).not.toBeNull();
      expect(item.getAttribute("href")).toBe(
        `/MasterListsPage/SampleTypeEditor/38/${key}`,
      );
    });

    // the test editor's (disabled) sections are not rendered at all
    V1_SECTIONS.forEach((key) => {
      expect(container.querySelector(`[data-cy="section-${key}"]`)).toBeNull();
    });
  });

  it("stays expanded on the list routes so leaving an editor doesn't collapse it", () => {
    mockLocation = {
      pathname: "/MasterListsPage/SampleTypeEditor",
      search: "",
    };
    const first = renderNav();
    expect(
      screen.getByRole("button", { name: "Test Catalogue Management" }),
    ).toHaveAttribute("aria-expanded", "true");
    first.unmount();

    mockLocation = { pathname: "/MasterListsPage/TestCatalogList", search: "" };
    const second = renderNav();
    expect(
      screen.getByRole("button", { name: "Test Catalogue Management" }),
    ).toHaveAttribute("aria-expanded", "true");
    second.unmount();

    // ...but stays collapsed by default outside the Test Catalog area
    mockLocation = { pathname: "/MasterListsPage/reflex", search: "" };
    renderNav();
    expect(
      screen.getByRole("button", { name: "Test Catalogue Management" }),
    ).toHaveAttribute("aria-expanded", "false");
  });

  it("uses the /admin base prefix when on an /admin editor route", () => {
    mockLocation = {
      pathname: "/admin/TestCatalogEditor/7/storage",
      search: "",
    };
    const { container } = renderNav();
    expect(
      container
        .querySelector('[data-cy="section-storage"]')
        .getAttribute("href"),
    ).toBe("/admin/TestCatalogEditor/7/storage");
  });

  /**
   * With nothing selected, the panels and sample types contexts used to fall
   * through to the tests branch: the reader stood on the Panels list and was
   * shown the nine test sections, greyed, under "Click a test to edit its
   * sections". Each entity now greys out its own sections and says so.
   */
  describe("sections with nothing selected", () => {
    it("greys the panel sections and names panels, on the panels list", () => {
      mockLocation = {
        pathname: "/MasterListsPage/TestCatalogList",
        search: "?entity=panels",
      };
      const { container } = renderNav();

      const caption = container.querySelector(
        '[data-cy="panelSectionsContext"]',
      );
      expect(caption).not.toBeNull();
      expect(caption.textContent).toBe("Click a panel to edit its sections");

      const sections = container.querySelectorAll(
        '[data-cy^="panel-section-"]',
      );
      expect(sections.length).toBeGreaterThan(0);
      sections.forEach((s) => {
        expect(s.getAttribute("aria-disabled")).toBe("true");
        expect(s.getAttribute("aria-describedby")).toBe("panelSectionsHelp");
      });
      expect(container.querySelector('[data-cy^="section-"]')).toBeNull();
    });

    it("greys the sample type sections and names sample types, on their list", () => {
      mockLocation = {
        pathname: "/MasterListsPage/SampleTypeEditor",
        search: "",
      };
      const { container } = renderNav();

      const caption = container.querySelector(
        '[data-cy="sampleTypeSectionsContext"]',
      );
      expect(caption).not.toBeNull();
      expect(caption.textContent).toBe(
        "Click a sample type to edit its sections",
      );

      const sections = container.querySelectorAll(
        '[data-cy^="sampleType-section-"]',
      );
      expect(sections.length).toBeGreaterThan(0);
      sections.forEach((s) =>
        expect(s.getAttribute("aria-disabled")).toBe("true"),
      );
    });

    it("greys the lab unit sections and names lab units, on the lab units list", () => {
      mockLocation = {
        pathname: "/MasterListsPage/LabUnitManagement",
        search: "",
      };
      const { container } = renderNav();

      const caption = container.querySelector(
        '[data-cy="labUnitSectionsContext"]',
      );
      expect(caption).not.toBeNull();
      expect(caption.textContent).toBe("Click a lab unit to edit its sections");

      const sections = container.querySelectorAll(
        '[data-cy^="labUnit-section-"]',
      );
      expect(sections.length).toBe(LAB_UNIT_SECTIONS.length);
      sections.forEach((s) => {
        expect(s.getAttribute("aria-disabled")).toBe("true");
        expect(s.getAttribute("aria-describedby")).toBe("labUnitSectionsHelp");
      });

      // the test sections must not be borrowed here
      expect(container.querySelector('[data-cy^="section-"]')).toBeNull();
    });
  });

  it("makes the lab unit sections live routed links when editing a lab unit", () => {
    mockLocation = {
      pathname: "/MasterListsPage/LabUnitManagement/5/basic-info",
      search: "",
    };
    const { container } = renderNav();

    LAB_UNIT_SECTIONS.forEach((key) => {
      const item = container.querySelector(
        `[data-cy="labUnit-section-${key}"]`,
      );
      expect(item).not.toBeNull();
      expect(item.getAttribute("aria-disabled")).toBeNull();
      expect(item.getAttribute("href")).toBe(
        `/MasterListsPage/LabUnitManagement/5/${key}`,
      );
    });
  });

  it("labels the Lab Units entry as 'Lab Units Editor' off an editor route", () => {
    mockLocation = { pathname: "/MasterListsPage/TestCatalogList", search: "" };
    const { container } = renderNav();
    expect(
      container.querySelector('[data-cy="labUnitManagement"]').textContent,
    ).toBe("Lab Units Editor");
  });

  it("offers no sections to pick from on the catalog import screen", () => {
    // Importing a file edits no single record, so the greyed list that tells a
    // reader to click a test would be an instruction the page cannot honour.
    mockLocation = { pathname: "/MasterListsPage/CatalogImport", search: "" };
    const { container } = renderNav();

    expect(container.querySelectorAll('[aria-disabled="true"]')).toHaveLength(
      0,
    );
    expect(
      screen.queryByText(
        messages["sidenav.label.admin.testCatalog.sectionsHelper"],
      ),
    ).not.toBeInTheDocument();
    V1_SECTIONS.forEach((sectionKey) => {
      expect(
        container.querySelector(`[data-cy="section-${sectionKey}"]`),
      ).toBeNull();
    });
    // The entity links the screen is reached from stay in place.
    expect(container.querySelector('[data-cy="catalogImport"]')).not.toBeNull();
    expect(
      container.querySelector('[data-cy="testCatalogList"]'),
    ).not.toBeNull();
  });

  it("links the Phrase library inside the admin route family", () => {
    mockLocation = { pathname: "/admin/MacroLibrary", search: "" };
    const { container } = renderNav();

    const link = container.querySelector('[data-testid="text-macro-library"]');
    expect(link).toHaveAttribute("href", "/admin/MacroLibrary");
    expect(link).toHaveTextContent("Phrase library");
  });

  it("opens Report Management as a top-level entry (OGC-1111)", () => {
    mockLocation = { pathname: "/MasterListsPage", search: "" };
    const { container } = renderNav();

    const link = container.querySelector('[data-cy="reportManagement"]');
    expect(link).toHaveAttribute("href", "/MasterListsPage/reportManagement");
    expect(link).toHaveTextContent("Report Management");
    expect(link.closest(".cds--side-nav__menu")).toBeNull();
  });

  it("no longer lists Printed Report Configuration, which Report Management replaces (OGC-1111)", () => {
    mockLocation = { pathname: "/MasterListsPage", search: "" };
    const { container } = renderNav();

    expect(
      container.querySelector(
        '[href="/MasterListsPage/PrintedReportsConfigurationMenu"]',
      ),
    ).toBeNull();
    expect(container).not.toHaveTextContent("Printed Report Configuration");
  });

  it("keeps the stuck analyzer events inside the admin route family", () => {
    // Every item in this nav stays in the admin shell; a link out would swap
    // the whole navigation underneath the reader.
    mockLocation = { pathname: "/MasterListsPage", search: "" };
    const { container } = renderNav();

    const link = container.querySelector('[data-cy="stuckAnalyzerEvents"]');
    expect(link).toHaveAttribute(
      "href",
      "/MasterListsPage/stuckAnalyzerEvents",
    );
    expect(
      Array.from(container.querySelectorAll("a[href]")).filter(
        (a) =>
          !a.getAttribute("href").startsWith("/MasterListsPage") &&
          !a.getAttribute("href").startsWith("/admin") &&
          a.getAttribute("target") !== "_blank" &&
          a.getAttribute("href") !== "/Dashboard",
      ),
    ).toHaveLength(0);
  });
});
