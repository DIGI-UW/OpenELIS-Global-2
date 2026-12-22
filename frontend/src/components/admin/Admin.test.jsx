import React from "react";
import { render, screen, fireEvent } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { MemoryRouter, Route } from "react-router-dom";
import { vi } from "vitest";
import Admin from "./Admin";
import AdminDashboard from "./AdminDashboard";
import UserSessionDetailsContext from "../../UserSessionDetailsContext";
import messages from "../../languages/en.json";

vi.mock("../utils/Utils", () => ({
  getFromOpenElisServer: vi.fn(),
  getFromOpenElisServerV2: vi.fn(async () => ({})),
  postToOpenElisServer: vi.fn(),
  putToOpenElisServer: vi.fn(),
  deleteToOpenElisServer: vi.fn(),
  Roles: {
    GLOBAL_ADMIN: "Global Administrator",
    USER_ACCOUNT_ADMIN: "User Account Administrator",
  },
}));

vi.mock("./userManagement/UserManagement", () => ({
  default: () => <div data-testid="user-management" />,
}));

const renderAdmin = (route = "/MasterListsPage") => {
  const basePath = route.startsWith("/admin") ? "/admin" : "/MasterListsPage";

  return render(
    <MemoryRouter initialEntries={[route]}>
      <IntlProvider locale="en" messages={messages}>
        <Route path={basePath} component={Admin} />
        <Route
          path="*"
          render={({ location }) => (
            <span data-testid="current-path">{location.pathname}</span>
          )}
        />
      </IntlProvider>
    </MemoryRouter>,
  );
};

describe("Admin for a User Account Administrator", () => {
  const renderAs = (roles, route) =>
    render(
      <UserSessionDetailsContext.Provider
        value={{ userSessionDetails: { roles } }}
      >
        <MemoryRouter initialEntries={[route]}>
          <IntlProvider locale="en" messages={messages}>
            <Route path="/MasterListsPage" component={Admin} />
            <Route
              path="*"
              render={({ location }) => (
                <span data-testid="current-path">{location.pathname}</span>
              )}
            />
          </IntlProvider>
        </MemoryRouter>
      </UserSessionDetailsContext.Provider>,
    );

  test.each(["/MasterListsPage", "/MasterListsPage/commonproperties"])(
    "opens user management instead of %s",
    (route) => {
      renderAs(["User Account Administrator"], route);

      expect(screen.getByTestId("current-path")).toHaveTextContent(
        "/MasterListsPage/userManagement",
      );
      expect(screen.getByTestId("user-management")).toBeInTheDocument();
      expect(
        screen.queryByTestId("admin-dashboard-tile"),
      ).not.toBeInTheDocument();
    },
  );

  test("keeps every admin page when the user is also a Global Administrator", () => {
    renderAs(
      ["User Account Administrator", "Global Administrator"],
      "/MasterListsPage",
    );

    expect(screen.getAllByTestId("admin-dashboard-tile")).toHaveLength(15);
  });
});

describe("Admin", () => {
  test.each(["/MasterListsPage", "/admin"])(
    "renders a dashboard on the base admin route %s",
    (route) => {
      const { container } = renderAdmin(route);

      expect(
        screen.getByText(messages["admin.dashboard.title"]),
      ).toBeInTheDocument();
      expect(
        screen.getByText(messages["unifiedSystemUser.browser.title"]),
      ).toBeInTheDocument();
      expect(
        screen.getByText(messages["sidenav.label.admin.locations"]),
      ).toBeInTheDocument();
      expect(
        screen.getByText(messages["master.lists.page.test.management"]),
      ).toBeInTheDocument();
      expect(screen.getAllByTestId("admin-dashboard-tile")).toHaveLength(15);
      expect(
        container.querySelectorAll(".admin-dashboard__tile-icon"),
      ).toHaveLength(15);
      expect(
        container.querySelectorAll(".admin-dashboard__tile-arrow"),
      ).toHaveLength(15);
      expect(document.querySelector(".cds--side-nav")).not.toBeInTheDocument();
    },
  );

  test("dashboard links navigate within the current admin route family", () => {
    render(
      <MemoryRouter initialEntries={["/MasterListsPage"]}>
        <IntlProvider locale="en" messages={messages}>
          <AdminDashboard basePath="/MasterListsPage" />
          <Route
            path="*"
            render={({ location }) => (
              <span data-testid="current-path">{location.pathname}</span>
            )}
          />
        </IntlProvider>
      </MemoryRouter>,
    );

    fireEvent.click(
      screen.getByText(messages["unifiedSystemUser.browser.title"]),
    );

    expect(screen.getByTestId("current-path")).toHaveTextContent(
      "/MasterListsPage/userManagement",
    );
  });

  test("the stuck analyzer events tile stays inside the admin route family", () => {
    // Opening it from the admin shell must not drop the reader back to the
    // main navigation, so it has an admin route of its own.
    render(
      <MemoryRouter initialEntries={["/MasterListsPage"]}>
        <IntlProvider locale="en" messages={messages}>
          <AdminDashboard basePath="/MasterListsPage" />
          <Route
            path="*"
            render={({ location }) => (
              <span data-testid="current-path">{location.pathname}</span>
            )}
          />
        </IntlProvider>
      </MemoryRouter>,
    );

    const tile = screen
      .getByText(messages["analyzer.importIssues.events.title"])
      .closest("a");
    expect(tile).toHaveAttribute(
      "href",
      "/MasterListsPage/stuckAnalyzerEvents",
    );

    fireEvent.click(tile);

    expect(screen.getByTestId("current-path")).toHaveTextContent(
      "/MasterListsPage/stuckAnalyzerEvents",
    );
  });
});
