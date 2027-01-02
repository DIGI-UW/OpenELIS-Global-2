import React from "react";
import { act, render, screen, fireEvent } from "@testing-library/react";
import { IntlProvider } from "react-intl";
import { MemoryRouter, Redirect, Route } from "react-router-dom";
import { SideNav, SideNavItems } from "@carbon/react";
import ConfiguredSideNav from "./ConfiguredSideNav";
import messages from "../../languages/en.json";
import { readFileSync } from "node:fs";
import path from "node:path";
const profile = JSON.parse(
  readFileSync(
    path.resolve(
      process.cwd(),
      "../projects/reporting-uat/menu/menu_config.json",
    ),
    "utf8",
  ),
);

const menus = (definitions) =>
  definitions.map(({ childMenus = [], ...menu }) => ({
    menu: { isActive: true, ...menu },
    childMenus: menus(childMenus),
  }));

test("the reporting instance follows the mock sections with one Results Entry link", () => {
  const { container } = render(
    <MemoryRouter
      initialEntries={[
        "/reports/custom-data-export?view=queue&job=example&uat=navigation",
      ]}
    >
      <IntlProvider locale="en" messages={messages}>
        <SideNav expanded aria-label="Side navigation">
          <SideNavItems>
            <ConfiguredSideNav menus={menus(profile.menus)} />
          </SideNavItems>
        </SideNav>
      </IntlProvider>
    </MemoryRouter>,
  );
  expect(
    screen.getAllByRole("heading").map((heading) => heading.textContent),
  ).toEqual(["Main Menu", "Patient & Orders", "Reports", "Administration"]);
  expect(
    screen.getByRole("link", { name: "Order Test", exact: true }),
  ).toHaveAttribute("href", "/order/clinical/enter");
  expect(
    screen.getByRole("link", { name: "Results Entry", exact: true }),
  ).toHaveAttribute("href", "/Results");
  expect(
    screen.getByRole("link", { name: "Results Validation", exact: true }),
  ).toHaveAttribute("href", "/validation");
  expect(
    screen.getByRole("link", { name: "My Report Queue", exact: true }),
  ).toHaveAttribute("aria-current", "page");
  expect(container.querySelectorAll('[aria-current="page"]')).toHaveLength(1);
  expect(
    screen.getByRole("link", { name: "Custom Data Export", exact: true }),
  ).toHaveAttribute("href", "/reports/custom-data-export?uat=navigation");
  expect(
    screen.getByRole("link", { name: "My Report Queue", exact: true }),
  ).toHaveAttribute(
    "href",
    "/reports/custom-data-export?uat=navigation&view=queue",
  );
  expect(container.querySelector("#menu_home_nav svg")).toBeTruthy();
  const unavailable = container.querySelector(
    "#menu_reports_patient_print_queue_nav",
  );
  expect(unavailable).toHaveAttribute("aria-disabled", "true");
  expect(unavailable).not.toHaveAttribute("href");
  expect(unavailable).toHaveTextContent("Not yet connected");
  expect(
    screen.getByRole("button", { name: "Other reports", exact: true }),
  ).toHaveAttribute("aria-expanded", "false");
  const more = screen.getByRole("button", {
    name: "More tools",
    exact: true,
  });
  expect(more).toHaveAttribute("aria-expanded", "false");
  fireEvent.click(more);
  expect(more).toHaveAttribute("aria-expanded", "true");
  expect(
    screen.getByRole("link", { name: "Alerts", exact: true }),
  ).toHaveAttribute("href", "/Alerts");
  for (const list of container.querySelectorAll(
    ".cds--side-nav__items, .cds--side-nav__menu",
  )) {
    expect([...list.children].every((child) => child.tagName === "LI")).toBe(
      true,
    );
  }
});

describe("groups stay open across navigation", () => {
  const qaMenus = () =>
    menus([
      {
        elementId: "menu_qa",
        displayKey: "sideNav.label.qa",
        childMenus: [
          {
            elementId: "menu_qa_qms",
            displayKey: "sideNav.label.qa.qms",
            childMenus: [
              {
                elementId: "menu_reports_audittrail",
                displayKey: "sideNav.title.audittrail",
                childMenus: [
                  {
                    elementId: "menu_reports_audittrail_system",
                    displayKey: "sideNav.label.audittrail.systemEvents",
                    actionURL: "/AuditTrailReport?type=system",
                  },
                  {
                    elementId: "menu_reports_audittrail_order",
                    displayKey: "sideNav.label.audittrail.orderEvents",
                    actionURL: "/AuditTrailReport?type=order",
                  },
                ],
              },
            ],
          },
        ],
      },
    ]);

  let history;
  const renderQa = (entry = "/Dashboard") =>
    render(
      <MemoryRouter initialEntries={[entry]}>
        <IntlProvider locale="en" messages={messages}>
          <Route
            render={(props) => {
              history = props.history;
              return null;
            }}
          />
          <Route
            path="/AuditTrailReport"
            render={({ location }) => (
              <Redirect
                to={{
                  pathname: "/qa/qms/audit-trail",
                  search: location.search,
                }}
              />
            )}
          />
          <SideNav expanded aria-label="Side navigation">
            <SideNavItems>
              <ConfiguredSideNav menus={qaMenus()} />
            </SideNavItems>
          </SideNav>
        </IntlProvider>
      </MemoryRouter>,
    );

  const group = (id) => document.getElementById(id);
  const openGroups = () =>
    ["menu_qa", "menu_qa_qms", "menu_reports_audittrail"].filter(
      (id) => group(id).getAttribute("aria-expanded") === "true",
    );

  it("links a moved audit trail row to its current route", () => {
    renderQa();
    expect(
      document.getElementById("menu_reports_audittrail_system_nav"),
    ).toHaveAttribute("href", "/qa/qms/audit-trail?type=system");
    expect(
      document.getElementById("menu_reports_audittrail_order_nav"),
    ).toHaveAttribute("href", "/qa/qms/audit-trail?type=order");
  });

  it("keeps QA > QMS > Audit Trail open and marks the clicked item", () => {
    renderQa();
    ["menu_qa", "menu_qa_qms", "menu_reports_audittrail"].forEach((id) =>
      fireEvent.click(group(id)),
    );

    fireEvent.click(
      document.getElementById("menu_reports_audittrail_system_nav"),
    );
    expect(openGroups()).toHaveLength(3);
    expect(
      document.getElementById("menu_reports_audittrail_system_nav"),
    ).toHaveAttribute("aria-current", "page");

    fireEvent.click(
      document.getElementById("menu_reports_audittrail_order_nav"),
    );
    expect(openGroups()).toHaveLength(3);
    expect(
      document.getElementById("menu_reports_audittrail_order_nav"),
    ).toHaveAttribute("aria-current", "page");
  });

  it("an old bookmark redirected by the router still opens its groups", () => {
    renderQa("/AuditTrailReport?type=order");
    expect(openGroups()).toHaveLength(3);
    expect(
      document.getElementById("menu_reports_audittrail_order_nav"),
    ).toHaveAttribute("aria-current", "page");
  });

  it("a route no menu item matches leaves the open groups as they were", () => {
    renderQa("/qa/qms/audit-trail?type=system");
    expect(openGroups()).toHaveLength(3);

    act(() => history.push("/qa/qms/page-without-a-menu-entry"));

    expect(openGroups()).toHaveLength(3);
    expect(document.querySelectorAll('[aria-current="page"]')).toHaveLength(0);
  });
});

describe("internal links that open in a new window", () => {
  const renderHelp = () =>
    render(
      <MemoryRouter initialEntries={["/Dashboard"]}>
        <IntlProvider locale="en" messages={messages}>
          <SideNav expanded aria-label="Side navigation">
            <SideNavItems>
              <ConfiguredSideNav
                menus={menus([
                  {
                    elementId: "menu_help",
                    displayKey: "banner.menu.help",
                    childMenus: [
                      {
                        elementId: "menu_help_user_manual",
                        displayKey: "banner.menu.help.usermanual",
                        actionURL: "/docs/UserManual",
                        openInNewWindow: true,
                      },
                      {
                        elementId: "menu_help_form_VL",
                        displayKey: "banner.menu.help.formVL",
                        actionURL: "/documentation/VL.pdf",
                        openInNewWindow: true,
                      },
                      {
                        elementId: "menu_help_same_tab",
                        displayKey: "banner.menu.help.contact",
                        actionURL: "/ReleaseNotes",
                        openInNewWindow: false,
                      },
                    ],
                  },
                ])}
              />
            </SideNavItems>
          </SideNav>
        </IntlProvider>
      </MemoryRouter>,
    );

  it("renders them as plain anchors that open a new tab", () => {
    renderHelp();
    const manual = document.getElementById("menu_help_user_manual_nav");
    expect(manual).toHaveAttribute("href", "/docs/UserManual");
    expect(manual).toHaveAttribute("target", "_blank");
    expect(manual).toHaveAttribute("rel", "noopener noreferrer");
    const vl = document.getElementById("menu_help_form_VL_nav");
    expect(vl).toHaveAttribute("href", "/documentation/VL.pdf");
    expect(vl).toHaveAttribute("target", "_blank");
  });

  it("the click is left to the browser instead of the router", () => {
    renderHelp();
    const click = new MouseEvent("click", { bubbles: true, cancelable: true });
    document.getElementById("menu_help_user_manual_nav").dispatchEvent(click);
    expect(click.defaultPrevented).toBe(false);
  });

  it("keeps router links for internal URLs without openInNewWindow", () => {
    renderHelp();
    const sameTab = document.getElementById("menu_help_same_tab_nav");
    expect(sameTab).toHaveAttribute("href", "/ReleaseNotes");
    expect(sameTab).not.toHaveAttribute("target");
    const click = new MouseEvent("click", { bubbles: true, cancelable: true });
    sameTab.dispatchEvent(click);
    expect(click.defaultPrevented).toBe(true);
  });
});

describe("module menu entries", () => {
  const moduleMenus = menus([
    { elementId: "menu_core", displayKey: "core.key", actionURL: "/Core" },
    {
      elementId: "menu_mod_alpha",
      displayKey: "mod.alpha.menu.title",
      actionURL: "/m/alpha/home",
    },
  ]);
  const renderNav = (extra) =>
    render(
      <MemoryRouter initialEntries={["/"]}>
        <IntlProvider
          locale="en"
          messages={{ ...messages, ...extra }}
          onError={() => {}}
        >
          <SideNav expanded aria-label="Side navigation">
            <SideNavItems>
              <ConfiguredSideNav menus={moduleMenus} />
            </SideNavItems>
          </SideNav>
        </IntlProvider>
      </MemoryRouter>,
    );

  it("hides a module entry until the shell has its label", () => {
    renderNav({});
    expect(screen.getByText("core.key")).toBeInTheDocument();
    expect(screen.queryByText("mod.alpha.menu.title")).toBeNull();
  });

  it("shows the module entry once its label is known", () => {
    renderNav({ "mod.alpha.menu.title": "Specimen Follow-up" });
    expect(screen.getByText("Specimen Follow-up")).toBeInTheDocument();
  });
});

describe("an entry without a page (OGC-1738)", () => {
  const renderUnavailable = (toolTipKey) =>
    render(
      <MemoryRouter initialEntries={["/"]}>
        <IntlProvider locale="en" messages={messages} onError={() => {}}>
          <SideNav expanded aria-label="Side navigation">
            <SideNavItems>
              <ConfiguredSideNav
                menus={menus([
                  {
                    elementId: "menu_report_microbiology_classic",
                    displayKey: "banner.menu.microbiology_classic",
                    toolTipKey,
                  },
                ])}
              />
            </SideNavItems>
          </SideNav>
        </IntlProvider>
      </MemoryRouter>,
    );

  it("says why it is unavailable when its hint has text", () => {
    renderUnavailable("reporting.design.pending");
    const entry = document.getElementById(
      "menu_report_microbiology_classic_nav",
    );
    expect(entry).toHaveAttribute("aria-disabled", "true");
    expect(entry).toHaveTextContent("Classic BacteriologyNot yet connected");
  });

  it("never shows a hint key that has no text", () => {
    renderUnavailable("tooltip.bannner.menu.microbiology_classic");
    const entry = document.getElementById(
      "menu_report_microbiology_classic_nav",
    );
    expect(entry).toHaveAttribute("aria-disabled", "true");
    expect(entry).toHaveTextContent(/^Classic Bacteriology$/);
  });
});

describe("section boundary styling (#4817)", () => {
  it("renders a divider before a top-level menu item that immediately follows a section heading", () => {
    const { container } = render(
      <MemoryRouter initialEntries={["/"]}>
        <IntlProvider locale="en" messages={messages}>
          <SideNav expanded aria-label="Side navigation">
            <SideNavItems>
              <ConfiguredSideNav
                menus={menus([
                  {
                    elementId: "menu_reports",
                    displayKey: "sidenav.label.reports",
                    presentationStyle: "section",
                    childMenus: [
                      {
                        elementId: "menu_reports_routine",
                        displayKey: "sidenav.label.reports.routine",
                        actionURL: "/reports/routine",
                      },
                    ],
                  },
                  {
                    elementId: "menu_admin",
                    displayKey: "sidenav.label.admin",
                    actionURL: "/MasterListsPage",
                  },
                ])}
              />
            </SideNavItems>
          </SideNav>
        </IntlProvider>
      </MemoryRouter>,
    );

    const items = container.querySelector(".cds--side-nav__items");
    const children = [...items.children];

    // Reports section: divider, then section heading, then child menu item
    expect(children[0]).toHaveClass("cds--side-nav__divider");
    expect(children[1]).toHaveClass("configured-nav-section");
    expect(children[2].querySelector("#menu_reports_routine_nav")).toBeTruthy();

    // Divider separating reports section from the following top-level Admin item
    expect(children[3]).toHaveClass("cds--side-nav__divider");
    expect(children[4].querySelector("#menu_admin_nav")).toBeTruthy();

    expect(children.every((child) => child.tagName === "LI")).toBe(true);
  });

  it("does not render duplicate dividers between consecutive top-level items after a section", () => {
    const { container } = render(
      <MemoryRouter initialEntries={["/"]}>
        <IntlProvider locale="en" messages={messages}>
          <SideNav expanded aria-label="Side navigation">
            <SideNavItems>
              <ConfiguredSideNav
                menus={menus([
                  {
                    elementId: "menu_reports",
                    displayKey: "sidenav.label.reports",
                    presentationStyle: "section",
                    childMenus: [
                      {
                        elementId: "menu_reports_routine",
                        displayKey: "sidenav.label.reports.routine",
                        actionURL: "/reports/routine",
                      },
                    ],
                  },
                  {
                    elementId: "menu_admin",
                    displayKey: "sidenav.label.admin",
                    actionURL: "/MasterListsPage",
                  },
                  {
                    elementId: "menu_help",
                    displayKey: "banner.menu.help",
                    actionURL: "/Help",
                  },
                ])}
              />
            </SideNavItems>
          </SideNav>
        </IntlProvider>
      </MemoryRouter>,
    );

    const items = container.querySelector(".cds--side-nav__items");
    const children = [...items.children];

    expect(children).toHaveLength(6);
    expect(children[3]).toHaveClass("cds--side-nav__divider");
    expect(children[4].querySelector("#menu_admin_nav")).toBeTruthy();
    expect(children[5].querySelector("#menu_help_nav")).toBeTruthy();
  });
});

describe("section heading edge cases (#5805)", () => {
  it("omits an active top-level section heading and trailing divider when all children are inactive", () => {
    const { container } = render(
      <MemoryRouter initialEntries={["/"]}>
        <IntlProvider locale="en" messages={messages}>
          <SideNav expanded aria-label="Side navigation">
            <SideNavItems>
              <ConfiguredSideNav
                menus={menus([
                  {
                    elementId: "menu_home",
                    displayKey: "home.label",
                    actionURL: "/Dashboard",
                  },
                  {
                    elementId: "menu_reports",
                    displayKey: "sidenav.label.reports",
                    presentationStyle: "section",
                    childMenus: [
                      {
                        elementId: "menu_reports_routine",
                        displayKey: "sidenav.label.reports.routine",
                        actionURL: "/reports/routine",
                        isActive: false,
                      },
                    ],
                  },
                  {
                    elementId: "menu_admin",
                    displayKey: "sidenav.label.admin",
                    actionURL: "/MasterListsPage",
                  },
                ])}
              />
            </SideNavItems>
          </SideNav>
        </IntlProvider>
      </MemoryRouter>,
    );

    const items = container.querySelector(".cds--side-nav__items");
    const children = [...items.children];

    expect(screen.queryByRole("heading", { name: "Reports" })).toBeNull();
    expect(container.querySelector(".configured-nav-section")).toBeNull();
    expect(container.querySelectorAll(".cds--side-nav__divider")).toHaveLength(
      0,
    );
    expect(children).toHaveLength(2);
    expect(children[0].querySelector("#menu_home_nav")).toBeTruthy();
    expect(children[1].querySelector("#menu_admin_nav")).toBeTruthy();
  });

  it("omits an active top-level section heading with empty childMenus", () => {
    const { container } = render(
      <MemoryRouter initialEntries={["/"]}>
        <IntlProvider locale="en" messages={messages}>
          <SideNav expanded aria-label="Side navigation">
            <SideNavItems>
              <ConfiguredSideNav
                menus={menus([
                  {
                    elementId: "menu_reports",
                    displayKey: "sidenav.label.reports",
                    presentationStyle: "section",
                    childMenus: [],
                  },
                  {
                    elementId: "menu_admin",
                    displayKey: "sidenav.label.admin",
                    actionURL: "/MasterListsPage",
                  },
                ])}
              />
            </SideNavItems>
          </SideNav>
        </IntlProvider>
      </MemoryRouter>,
    );

    const items = container.querySelector(".cds--side-nav__items");
    const children = [...items.children];

    expect(screen.queryByRole("heading", { name: "Reports" })).toBeNull();
    expect(container.querySelectorAll(".cds--side-nav__divider")).toHaveLength(
      0,
    );
    expect(children).toHaveLength(1);
    expect(children[0].querySelector("#menu_admin_nav")).toBeTruthy();
  });

  it("renders nested items with presentationStyle 'section' as normal items/submenus inside SideNavMenu", () => {
    const { container } = render(
      <MemoryRouter initialEntries={["/"]}>
        <IntlProvider locale="en" messages={messages}>
          <SideNav expanded aria-label="Side navigation">
            <SideNavItems>
              <ConfiguredSideNav
                menus={menus([
                  {
                    elementId: "menu_qa",
                    displayKey: "sideNav.label.qa",
                    childMenus: [
                      {
                        elementId: "menu_qa_sub_leaf",
                        displayKey: "sideNav.label.qa.qms",
                        actionURL: "/qa/qms",
                        presentationStyle: "section",
                        childMenus: [],
                      },
                      {
                        elementId: "menu_qa_sub_group",
                        displayKey: "sideNav.title.audittrail",
                        presentationStyle: "section",
                        childMenus: [
                          {
                            elementId: "menu_reports_audittrail_system",
                            displayKey: "sideNav.label.audittrail.systemEvents",
                            actionURL: "/qa/qms/audit-trail?type=system",
                          },
                        ],
                      },
                    ],
                  },
                ])}
              />
            </SideNavItems>
          </SideNav>
        </IntlProvider>
      </MemoryRouter>,
    );

    const submenuList = container.querySelector(".cds--side-nav__menu");
    expect(submenuList).toBeTruthy();
    expect(submenuList.querySelector(".cds--side-nav__divider")).toBeNull();
    expect(submenuList.querySelector(".configured-nav-section")).toBeNull();
    expect(submenuList.querySelector("h2")).toBeNull();

    const leafLink = document.getElementById("menu_qa_sub_leaf_nav");
    expect(leafLink).toBeTruthy();
    expect(leafLink).toHaveAttribute("href", "/qa/qms");

    const nestedGroup = document.getElementById("menu_qa_sub_group");
    expect(nestedGroup).toBeTruthy();
    expect(nestedGroup.tagName).toBe("BUTTON");
    expect(
      document.getElementById("menu_reports_audittrail_system_nav"),
    ).toHaveAttribute("href", "/qa/qms/audit-trail?type=system");
  });

  it("does not render a nested section heading directly inside a top-level section", () => {
    const { container } = render(
      <MemoryRouter initialEntries={["/"]}>
        <IntlProvider locale="en" messages={messages}>
          <SideNav expanded aria-label="Side navigation">
            <SideNavItems>
              <ConfiguredSideNav
                menus={menus([
                  {
                    elementId: "menu_reports",
                    displayKey: "sidenav.label.reports",
                    presentationStyle: "section",
                    childMenus: [
                      {
                        elementId: "menu_reports_routine",
                        displayKey: "sidenav.label.reports.routine",
                        actionURL: "/reports/routine",
                        presentationStyle: "section",
                      },
                    ],
                  },
                ])}
              />
            </SideNavItems>
          </SideNav>
        </IntlProvider>
      </MemoryRouter>,
    );

    expect(
      screen.getAllByRole("heading").map((heading) => heading.textContent),
    ).toEqual(["Reports"]);
    expect(container.querySelectorAll(".cds--side-nav__divider")).toHaveLength(
      1,
    );
    expect(document.getElementById("menu_reports_routine_nav")).toHaveAttribute(
      "href",
      "/reports/routine",
    );
  });
});
