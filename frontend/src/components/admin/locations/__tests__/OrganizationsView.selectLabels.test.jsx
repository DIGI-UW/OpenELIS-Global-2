import React from "react";
import { render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { MemoryRouter, Route } from "react-router-dom";
import messages from "../../../../languages/en.json";

/**
 * The row and select-all checkboxes of the Locations list name themselves
 * through Carbon's aria-label, not the deprecated ariaLabel prop that logs a
 * warning on every page load. Carbon warns once per prop per module, so this
 * file renders the list once with a fresh console spy.
 */
const { api } = vi.hoisted(() => ({
  api: {
    listOrganizations: vi.fn(),
    getThisLaboratory: vi.fn(),
    listIdentifierCollisions: vi.fn(),
    searchAreas: vi.fn(),
    getLists: vi.fn(),
    getJson: vi.fn(),
    pathText: (location) =>
      location && Array.isArray(location.path) ? location.path.join(" / ") : "",
  },
}));

vi.mock("../locationsApi", () => api);

import OrganizationsView from "../OrganizationsView";
import { LocationsContext } from "../LocationsPage";

const LISTS = {
  categories: [],
  ownerships: [],
  serviceTypes: [],
  siteTypes: [],
  environmentalZones: [],
  referralStatuses: [],
  identifierLabels: ["Code"],
  facilityTypes: [{ id: "5", name: "referring clinic", hierarchyLevel: null }],
  areaLevels: [],
};

describe("Locations list checkboxes", () => {
  it("name every checkbox without Carbon's deprecated ariaLabel warning", async () => {
    const warn = vi.spyOn(console, "warn").mockImplementation(() => {});
    api.getThisLaboratory.mockResolvedValue(null);
    api.listIdentifierCollisions.mockResolvedValue([]);
    api.searchAreas.mockResolvedValue([]);
    api.listOrganizations.mockResolvedValue({
      items: [
        {
          id: "4",
          name: "Health Services Inc",
          code: "HSI002",
          kind: "facility",
          types: [{ id: "5", name: "referring clinic", hierarchyLevel: null }],
          location: null,
          wardCount: 0,
          inUse: { open: 0, total: 0 },
          active: true,
        },
      ],
      total: 1,
      page: 1,
      pageSize: 25,
    });
    try {
      render(
        <IntlProvider locale="en" messages={messages}>
          <LocationsContext.Provider
            value={{
              lists: LISTS,
              reloadLists: vi.fn(),
              notify: vi.fn(),
              go: vi.fn(),
            }}
          >
            <MemoryRouter initialEntries={["/MasterListsPage/locations"]}>
              <Route path="/MasterListsPage/locations">
                <OrganizationsView view="organizations" lists={LISTS} />
              </Route>
            </MemoryRouter>
          </LocationsContext.Provider>
        </IntlProvider>,
      );

      expect(
        await screen.findByRole("checkbox", {
          name: "Select Health Services Inc",
        }),
      ).toBeInTheDocument();
      expect(
        screen.getByRole("checkbox", { name: "Select all rows" }),
      ).toBeInTheDocument();
      const deprecations = warn.mock.calls.filter((call) =>
        String(call[0]).includes("This prop syntax has been deprecated"),
      );
      expect(deprecations).toEqual([]);
    } finally {
      warn.mockRestore();
    }
  });
});
