import React from "react";
import { fireEvent, render, screen, within } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { MemoryRouter } from "react-router-dom";
import messages from "../../../../languages/en.json";

/**
 * OGC-1753: a facility's record shows its supervising facility beside its
 * location, offers active facilities found by name or code (never the facility
 * itself), and saves the choice; clearing it saves a blank, which the server
 * reads as "no supervising facility". Other kinds have no such field.
 */
const { api, notify } = vi.hoisted(() => ({
  api: {
    listOrganizations: vi.fn(),
    getOrganization: vi.fn(),
    createOrganization: vi.fn(),
    updateOrganization: vi.fn(),
    getUsage: vi.fn(),
    setActive: vi.fn(),
    listWards: vi.fn(),
    createWard: vi.fn(),
    updateWard: vi.fn(),
    moveWard: vi.fn(),
    getHistory: vi.fn(),
    getLists: vi.fn(),
    listIdentifierCollisions: vi.fn(() => Promise.resolve([])),
    getAreaLevels: vi.fn(),
    listAreas: vi.fn(),
    searchAreas: vi.fn(),
    createArea: vi.fn(),
    updateArea: vi.fn(),
    setAreaActive: vi.fn(),
    getJson: vi.fn(),
    pathText: (location) =>
      location && Array.isArray(location.path) ? location.path.join(" / ") : "",
  },
  notify: vi.fn(),
}));

vi.mock("../locationsApi", () => api);

import RecordForm from "../RecordForm";
import { LocationsContext } from "../LocationsPage";

const LISTS = {
  categories: [],
  ownerships: [],
  serviceTypes: [],
  siteTypes: [{ id: "Vector trap", label: "Vector trap" }],
  environmentalZones: [],
  referralStatuses: [],
  identifierLabels: ["Code"],
  facilityTypes: [{ id: "5", name: "referring clinic", hierarchyLevel: null }],
  areaLevels: [],
};

const LAE = {
  id: "9101",
  name: "Lae",
  levelName: "District",
  path: ["Morobe Province", "Lae"],
};

const row = (id, name, code) => ({
  id,
  name,
  shortName: null,
  code,
  kind: "facility",
  types: [{ id: "5", name: "referring clinic", hierarchyLevel: null }],
  category: null,
  ownership: null,
  location: LAE,
  wardCount: 0,
  inUse: { open: 0, total: 0 },
  active: true,
  registry: false,
  reviewOverdue: false,
  accreditationExpired: false,
  matchNote: null,
});

const detail = (overrides = {}) => ({
  row: row("4", "Butibam Aid Post", "LAE-BAP"),
  parentId: "9101",
  streetAddress: "",
  city: "",
  state: "",
  zipCode: "",
  phone: "",
  fax: "",
  email: "",
  internetAddress: "",
  contactName: "",
  description: "",
  gpsLatitude: null,
  gpsLongitude: null,
  serviceType: null,
  source: "LOCAL",
  identifiers: [{ id: 1, label: "Code", value: "LAE-BAP", reporting: true }],
  wards: [],
  referral: null,
  site: null,
  lastupdated: 1000,
  historyCount: 0,
  supervisingFacility: null,
  ...overrides,
});

const wrap = (node) =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <LocationsContext.Provider
        value={{ lists: LISTS, reloadLists: vi.fn(), notify, go: vi.fn() }}
      >
        <MemoryRouter>{node}</MemoryRouter>
      </LocationsContext.Provider>
    </IntlProvider>,
  );

const facilityForm = () =>
  wrap(
    <RecordForm
      id="4"
      kind="facility"
      lists={LISTS}
      onCancel={vi.fn()}
      onSaved={vi.fn()}
    />,
  );

describe("Supervising facility on the Locations record form (OGC-1753)", () => {
  beforeEach(() => {
    Object.values(api).forEach((fn) => fn.mockReset && fn.mockReset());
    notify.mockReset();
    api.listIdentifierCollisions.mockResolvedValue([]);
    api.searchAreas.mockResolvedValue([]);
  });

  it("shows the stored supervising facility and saves it unchanged", async () => {
    api.getOrganization.mockResolvedValue(
      detail({
        supervisingFacility: {
          id: "77",
          name: "Butibam Health Centre",
          code: "LAE-BHC",
          location: LAE,
          active: true,
        },
      }),
    );
    api.updateOrganization.mockResolvedValue({
      detail: detail(),
      warnings: [],
    });
    facilityForm();
    const picker = await screen.findByRole("combobox", {
      name: "Supervising facility",
    });
    expect(picker).toHaveValue("Butibam Health Centre");
    expect(
      screen.getByText(/LAE-BHC · Morobe Province \/ Lae\./),
    ).toBeInTheDocument();
    fireEvent.click(screen.getByTestId("locations-save"));
    await waitFor(() => expect(api.updateOrganization).toHaveBeenCalled());
    expect(api.updateOrganization.mock.calls[0][1].supervisingFacilityId).toBe(
      "77",
    );
    expect(api.updateOrganization.mock.calls[0][1].parentId).toBe("9101");
  });

  it("finds active facilities by name or code, leaves the facility itself out, and saves the one picked", async () => {
    api.getOrganization.mockResolvedValue(detail());
    api.listOrganizations.mockResolvedValue({
      items: [
        row("4", "Butibam Aid Post", "LAE-BAP"),
        row("77", "Butibam Health Centre", "LAE-BHC"),
      ],
      total: 2,
      page: 1,
      pageSize: 20,
    });
    api.updateOrganization.mockResolvedValue({
      detail: detail(),
      warnings: [],
    });
    facilityForm();
    const picker = await screen.findByRole("combobox", {
      name: "Supervising facility",
    });
    fireEvent.change(picker, { target: { value: "butibam" } });
    await waitFor(() =>
      expect(api.listOrganizations).toHaveBeenCalledWith({
        view: "organizations",
        q: "butibam",
        status: "active",
        pageSize: 21,
      }),
    );
    const option = await screen.findByText("Butibam Health Centre");
    expect(
      screen.queryAllByText("Butibam Aid Post", { selector: "li *" }),
    ).toHaveLength(0);
    fireEvent.click(option);
    fireEvent.click(screen.getByTestId("locations-save"));
    await waitFor(() => expect(api.updateOrganization).toHaveBeenCalled());
    expect(api.updateOrganization.mock.calls[0][1].supervisingFacilityId).toBe(
      "77",
    );
  });

  it("shows twenty facilities and asks for more of the name when more match", async () => {
    api.getOrganization.mockResolvedValue(detail());
    const others = Array.from({ length: 21 }, (_, i) =>
      row(String(100 + i), `Walk Health Centre ${i + 1}`, `WHC-${i + 1}`),
    );
    api.listOrganizations.mockResolvedValue({
      items: others,
      total: 26,
      page: 1,
      pageSize: 21,
    });
    facilityForm();
    const picker = await screen.findByRole("combobox", {
      name: "Supervising facility",
    });
    fireEvent.change(picker, { target: { value: "walk" } });
    const hint = await screen.findByText(
      "Showing the first 20. Type more to narrow the list.",
    );
    const menu = within(
      document.getElementById(picker.getAttribute("aria-controls")),
    );
    expect(menu.getAllByRole("option")).toHaveLength(21);
    expect(screen.getByText("Walk Health Centre 20")).toBeInTheDocument();
    expect(screen.getByText(/WHC-20/)).toHaveClass("locationsSearchSub");
    expect(screen.queryByText("Walk Health Centre 21")).not.toBeInTheDocument();
    expect(hint).toHaveClass("cds--label", "locationsSearchMore");
    expect(hint.closest('[role="option"]')).toHaveAttribute("disabled");
    fireEvent.click(hint);
    expect(picker).toHaveValue("walk");
  });

  it("asks for nothing more when every match but the facility itself is shown", async () => {
    api.getOrganization.mockResolvedValue(detail());
    const others = Array.from({ length: 20 }, (_, i) =>
      row(String(100 + i), `Walk Health Centre ${i + 1}`, `WHC-${i + 1}`),
    );
    api.listOrganizations.mockResolvedValue({
      items: [row("4", "Butibam Aid Post", "LAE-BAP"), ...others],
      total: 21,
      page: 1,
      pageSize: 21,
    });
    facilityForm();
    const picker = await screen.findByRole("combobox", {
      name: "Supervising facility",
    });
    fireEvent.change(picker, { target: { value: "walk" } });
    await screen.findByText("Walk Health Centre 20");
    const menu = within(
      document.getElementById(picker.getAttribute("aria-controls")),
    );
    expect(menu.getAllByRole("option")).toHaveLength(20);
    expect(
      screen.queryByText("Showing the first 20. Type more to narrow the list."),
    ).not.toBeInTheDocument();
  });

  it("saves a blank when the supervising facility is cleared", async () => {
    api.getOrganization.mockResolvedValue(
      detail({
        supervisingFacility: {
          id: "77",
          name: "Butibam Health Centre",
          code: "LAE-BHC",
          location: LAE,
          active: true,
        },
      }),
    );
    api.updateOrganization.mockResolvedValue({
      detail: detail(),
      warnings: [],
    });
    facilityForm();
    await screen.findByRole("combobox", { name: "Supervising facility" });
    const clears = screen.getAllByRole("button", {
      name: "Clear selected item",
    });
    fireEvent.click(clears[clears.length - 1]);
    fireEvent.click(screen.getByTestId("locations-save"));
    await waitFor(() => expect(api.updateOrganization).toHaveBeenCalled());
    expect(api.updateOrganization.mock.calls[0][1].supervisingFacilityId).toBe(
      "",
    );
  });

  it("shows the server's reason when the supervising facility is refused", async () => {
    api.getOrganization.mockResolvedValue(detail());
    api.updateOrganization.mockRejectedValue(
      Object.assign(new Error("The record was not saved"), {
        status: 422,
        fieldErrors: {
          supervisingFacility:
            "Butibam Health Centre is already supervised, directly or not, by Butibam Aid Post",
        },
      }),
    );
    facilityForm();
    await screen.findByRole("combobox", { name: "Supervising facility" });
    fireEvent.click(screen.getByTestId("locations-save"));
    expect(
      await screen.findByText(
        "Butibam Health Centre is already supervised, directly or not, by Butibam Aid Post",
      ),
    ).toBeInTheDocument();
  });

  it("offers no supervising facility on a sampling site", async () => {
    api.createOrganization.mockResolvedValue({
      detail: detail({ row: { ...row("8", "Trap", "VT-1"), kind: "site" } }),
      warnings: [],
    });
    wrap(
      <RecordForm
        isNew
        kind="site"
        lists={LISTS}
        onCancel={vi.fn()}
        onSaved={vi.fn()}
      />,
    );
    expect(
      screen.queryByRole("combobox", { name: "Supervising facility" }),
    ).not.toBeInTheDocument();
    fireEvent.change(screen.getByLabelText(/^Name/), {
      target: { value: "Trap" },
    });
    fireEvent.change(screen.getByLabelText("Code Value"), {
      target: { value: "VT-1" },
    });
    fireEvent.click(screen.getByTestId("locations-save"));
    await waitFor(() => expect(api.createOrganization).toHaveBeenCalled());
    expect(
      api.createOrganization.mock.calls[0][0].supervisingFacilityId,
    ).toBeNull();
  });
});
