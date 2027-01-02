import React from "react";
import { render, screen, fireEvent, within } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import userEvent from "@testing-library/user-event";
import { IntlProvider } from "react-intl";
import { MemoryRouter, Route } from "react-router-dom";
import { vi } from "vitest";
import LabUnitManagement from "./LabUnitManagement";
import {
  getFromOpenElisServer,
  postToOpenElisServerJsonResponse,
  putToOpenElisServerFullResponse,
} from "../../utils/Utils";
import messages from "../../../languages/en.json";

// Serve the endpoints the screen depends on so the test exercises the real
// data flow: active locales (multi-language names), domains, and the list.
vi.mock("../../utils/Utils", async (importOriginal) => {
  const actual = await importOriginal();
  return {
    ...actual,
    getFromOpenElisServer: vi.fn((endpoint, callback) => {
      if (endpoint === "/rest/supportedlocales/active") {
        callback([
          {
            id: "1",
            localeCode: "en",
            displayName: "English",
            active: true,
            fallback: true,
            sortOrder: 1,
          },
          {
            id: "2",
            localeCode: "id",
            displayName: "Indonesian",
            active: true,
            fallback: false,
            sortOrder: 2,
          },
        ]);
      } else if (endpoint === "/rest/domains") {
        callback([
          { id: "CLINICAL", labelKey: "label.domain.CLINICAL" },
          { id: "ENVIRONMENTAL", labelKey: "label.domain.ENVIRONMENTAL" },
          { id: "VECTOR", labelKey: "label.domain.VECTOR" },
        ]);
      } else if (endpoint === "/rest/lab-units-management") {
        callback({
          success: true,
          data: [
            {
              id: "10",
              name: "Hematology",
              names: { en: "Hematology", id: "Hematologi" },
              description: "Blood analysis unit",
              domain: "CLINICAL",
              isActive: true,
              sortOrder: 1,
              testCount: 4,
              lastupdated: "1791800000000",
            },
          ],
        });
      } else if (endpoint === "/rest/lab-units-management/10/tests") {
        callback([
          {
            id: "30",
            name: "Configured Gram stain",
            active: true,
            orderable: true,
          },
          {
            id: "31",
            name: "Inactive Gram stain",
            active: false,
            orderable: true,
          },
          {
            id: "32",
            name: "Non-orderable Gram stain",
            active: true,
            orderable: false,
          },
          {
            id: "33",
            name: "Unspecified orderability",
            active: true,
            orderable: null,
          },
        ]);
      } else if (endpoint.includes("/deactivation-impact")) {
        callback({
          success: true,
          data: {
            testCount: 4,
            activeTestCount: 3,
            pendingAnalysisCount: 2,
            historicalAnalysisCount: 17,
            recommendedOption: "deactivate_all",
          },
        });
      } else {
        callback(undefined);
      }
    }),
    postToOpenElisServerJsonResponse: vi.fn(),
    putToOpenElisServerFullResponse: vi.fn(),
  };
});

beforeEach(() => {
  postToOpenElisServerJsonResponse.mockClear();
  putToOpenElisServerFullResponse.mockReset();
  putToOpenElisServerFullResponse.mockImplementation((url, body, callback) =>
    callback({ status: 200 }),
  );
});

const mockIntl = {
  formatMessage: ({ id, defaultMessage }) =>
    messages[id] || defaultMessage || id,
};

// The editor is URL-driven: /MasterListsPage/LabUnitManagement/:labUnitId?/:section?
// Wrap in a matching Route so useParams() sees the current segment when the
// user navigates from the list to the editor.
const renderPage = (initialEntry = "/MasterListsPage/LabUnitManagement") =>
  render(
    <MemoryRouter initialEntries={[initialEntry]}>
      <IntlProvider locale="en" messages={messages}>
        <Route
          path="/MasterListsPage/LabUnitManagement/:labUnitId?/:section?"
          render={() => <LabUnitManagement intl={mockIntl} />}
        />
      </IntlProvider>
    </MemoryRouter>,
  );

describe("LabUnitManagement", () => {
  test("renders lab unit list with domain tag and test count", async () => {
    renderPage();

    expect(
      await screen.findByRole("heading", { name: "Lab Unit Management" }),
    ).toBeInTheDocument();
    expect(screen.getByText("Add Lab Unit")).toBeInTheDocument();
    expect(screen.getByText("Hematology")).toBeInTheDocument();
  });

  test("a deep link to a lab unit that does not exist says so, never an endless spinner (OGC-1461)", async () => {
    renderPage("/MasterListsPage/LabUnitManagement/99999999/basic-info");

    expect(await screen.findByTestId("lab-unit-not-found")).toHaveTextContent(
      messages["label.labUnit.notFound"],
    );
    expect(screen.queryByText(messages["label.labUnit.loading"])).toBeNull();
  });

  test("add form renders one name input per active locale", async () => {
    renderPage();

    const addButton = await screen.findByText("Add Lab Unit");
    fireEvent.click(addButton);

    expect(screen.getByText("Add New Lab Unit")).toBeInTheDocument();
    // One input per active language from the localization mechanism —
    // not hard-coded English/French.
    expect(screen.getByLabelText(/Name \(English\)/)).toBeInTheDocument();
    expect(screen.getByLabelText("Name (Indonesian)")).toBeInTheDocument();
    // Domain radio group is required (OGC-361 CFG-1).
    expect(screen.getByText("Domain")).toBeInTheDocument();
  });

  test("can navigate back to list from add form", async () => {
    renderPage();

    const addButton = await screen.findByText("Add Lab Unit");
    fireEvent.click(addButton);

    const backButton = screen.getByText("← Back to List");
    fireEvent.click(backButton);

    expect(
      screen.getByRole("heading", { name: "Lab Unit Management" }),
    ).toBeInTheDocument();
    expect(screen.getByText("Add Lab Unit")).toBeInTheDocument();
  });

  // OGC-189 (QA LU-W-3): the 20-character cap was gated behind `view === "add"`,
  // so a 32-character name entered in the editor saved and persisted.
  test("enforces the 20-character name cap when editing, not just adding", async () => {
    renderPage();

    fireEvent.click(await screen.findByText("Edit"));

    const nameInput = await screen.findByLabelText(/Name \(English\)/);
    fireEvent.change(nameInput, { target: { value: "a".repeat(32) } });
    fireEvent.click(screen.getByText("Save"));

    expect(
      await screen.findByText("Name must be 20 characters or less"),
    ).toBeInTheDocument();
    // Rejected client-side, so no update request is issued.
    expect(postToOpenElisServerJsonResponse).not.toHaveBeenCalled();
  });

  test("accepts a name of exactly 20 characters when editing", async () => {
    renderPage();

    fireEvent.click(await screen.findByText("Edit"));

    const nameInput = await screen.findByLabelText(/Name \(English\)/);
    fireEvent.change(nameInput, { target: { value: "a".repeat(20) } });
    fireEvent.click(screen.getByText("Save"));

    // Boundary is inclusive — without this the fix could pass by rejecting
    // every rename.
    expect(
      screen.queryByText("Name must be 20 characters or less"),
    ).not.toBeInTheDocument();
  });

  test("returning to the list refetches it (counts/order changed in editor)", async () => {
    renderPage();

    await screen.findByText("Add Lab Unit");
    const listCalls = () =>
      getFromOpenElisServer.mock.calls.filter(
        ([endpoint]) => endpoint === "/rest/lab-units-management",
      ).length;
    const callsAfterLoad = listCalls();

    // Editor sections (Assigned Tests, Display Order) mutate counts and
    // ordering server-side, so coming back to the list must re-read it.
    fireEvent.click(screen.getByText("Add Lab Unit"));
    fireEvent.click(screen.getByText("← Back to List"));

    expect(listCalls()).toBeGreaterThan(callsAfterLoad);
  });
});

/**
 * OGC-189 (M3) — guarded deactivation.
 *
 * The Active toggle used to save silently with tests still attached: no impact
 * summary, no options, no confirmation (QA LU-W-10). Switching a unit off now
 * opens the guarded flow instead.
 */
describe("LabUnitManagement deactivation flow (OGC-189 M3)", () => {
  const openFlow = async () => {
    renderPage();
    fireEvent.click(await screen.findByText("Edit"));
    // Carbon renders the Toggle as a button with role="switch"; clicking the
    // label text does not fire onToggle.
    const toggle = await screen.findByRole("switch", {
      name: messages["label.labUnit.active"],
    });
    fireEvent.click(toggle);
  };

  test("switching a lab unit off opens the impact summary instead of saving", async () => {
    await openFlow();

    expect(
      await screen.findByText("This lab unit currently holds:"),
    ).toBeInTheDocument();
    // The counts come from the server, not from a cached list.
    expect(screen.getByText("4 assigned tests (3 active)")).toBeInTheDocument();
    expect(screen.getByText("2 pending analyses")).toBeInTheDocument();
    // Nothing is written until the flow is confirmed.
    expect(postToOpenElisServerJsonResponse).not.toHaveBeenCalled();
  });

  test("does not warn about reflex targets", async () => {
    await openFlow();
    await screen.findByText("This lab unit currently holds:");

    // Removed 2026-09-07. The warning named the reflex TARGET tests assigned to
    // this unit, but the reflex gate gates on the unit the work LANDS in (the
    // parent's, T159) — so it warned about reflexes that keep firing and stayed
    // silent on the ones that break.
    expect(
      screen.queryByText("Reflex rules will stop firing"),
    ).not.toBeInTheDocument();
    expect(
      screen.queryByText(/reflex or calculation targets/),
    ).not.toBeInTheDocument();
  });

  test("all three options are offered", async () => {
    await openFlow();
    await screen.findByText("This lab unit currently holds:");

    // D6 — all three ship, including "keep".
    expect(screen.getByLabelText(/Keep assignments/)).toBeInTheDocument();
    expect(
      screen.getByLabelText(/Deactivate all assigned tests/),
    ).toBeInTheDocument();
    expect(screen.getByLabelText(/Reassign the tests/)).toBeInTheDocument();
    // The server's recommendedOption drives the preselection. With the
    // reflex-risk input removed it is "deactivate_all" for a unit holding
    // tests, so assert on what the server actually sent rather than pinning a
    // specific radio here.
    expect(
      screen.getByLabelText(/Deactivate all assigned tests/),
    ).toBeChecked();
  });

  test("confirmation is required before the unit can be deactivated", async () => {
    await openFlow();
    await screen.findByText("This lab unit currently holds:");

    // Carbon's danger Button renders its kind into textContent
    // ("dangerDeactivate lab unit"), so match on the label substring.
    const submit = screen.getByRole("button", {
      name: /Deactivate lab unit$/,
    });
    expect(submit).toBeDisabled();

    // Even the right option is not enough on its own.
    fireEvent.click(screen.getByLabelText(/Keep assignments/));
    expect(submit).toBeDisabled();

    fireEvent.change(screen.getByLabelText("Type DEACTIVATE to confirm"), {
      target: { value: "deactivate" },
    });
    expect(submit).toBeDisabled();

    fireEvent.change(screen.getByLabelText("Type DEACTIVATE to confirm"), {
      target: { value: "DEACTIVATE" },
    });
    expect(submit).toBeEnabled();
  });

  test("pending analyses are called out as staying on the worklists", async () => {
    await openFlow();
    await screen.findByText("This lab unit currently holds:");

    // M2 guarantees the unit stays reachable until its work finishes; say so
    // rather than letting the user assume it disappears.
    expect(
      screen.getByText(
        "This lab unit stays on the worklists until its 2 pending analyses are completed.",
      ),
    ).toBeInTheDocument();
  });
});

describe("LabUnitManagement deactivation into another unit (OGC-1459)", () => {
  let base;
  beforeEach(() => {
    base = getFromOpenElisServer.getMockImplementation();
    getFromOpenElisServer.mockImplementation((endpoint, callback) => {
      if (endpoint === "/rest/lab-units-management") {
        callback({
          success: true,
          data: [
            {
              id: "10",
              name: "Hematology",
              names: { en: "Hematology" },
              domain: "CLINICAL",
              isActive: true,
              sortOrder: 1,
              testCount: 4,
              lastupdated: "1791800000000",
            },
            {
              id: "11",
              name: "Chemistry",
              names: { en: "Chemistry" },
              domain: "CLINICAL",
              isActive: true,
              sortOrder: 2,
              testCount: 0,
            },
            {
              id: "12",
              name: "Parasitology",
              names: { en: "Parasitology" },
              domain: "CLINICAL",
              isActive: false,
              sortOrder: 3,
              testCount: 0,
            },
          ],
        });
      } else {
        base(endpoint, callback);
      }
    });
  });
  afterEach(() => {
    getFromOpenElisServer.mockImplementation(base);
  });

  const openReassign = async () => {
    renderPage();
    fireEvent.click((await screen.findAllByText("Edit"))[0]);
    fireEvent.click(
      await screen.findByRole("switch", {
        name: messages["label.labUnit.active"],
      }),
    );
    await screen.findByText("This lab unit currently holds:");
    fireEvent.click(screen.getByLabelText(/Reassign the tests/));
  };

  // OGC-1463 review: a deactivation refused as stale offers Refresh in the
  // dialog, which loads the unit as it is now.
  test("a stale deactivation offers Refresh, which reloads the unit", async () => {
    postToOpenElisServerJsonResponse.mockImplementation((url, body, cb) =>
      cb({ success: false, status: 409, conflict: "stale" }),
    );
    await openReassign();
    fireEvent.change(document.querySelector("#lu-deactivate-destination"), {
      target: { value: "11" },
    });
    fireEvent.change(screen.getByLabelText("Type DEACTIVATE to confirm"), {
      target: { value: "DEACTIVATE" },
    });
    fireEvent.click(
      screen.getByRole("button", { name: /Deactivate lab unit$/ }),
    );

    const notice = await screen.findByTestId("lab-unit-deactivate-stale");
    expect(notice).toHaveTextContent(messages["error.staleSave.section"]);
    const listAndImpact = getFromOpenElisServer.getMockImplementation();
    getFromOpenElisServer.mockImplementation((endpoint, callback) =>
      /\/rest\/lab-units-management\/10$/.test(endpoint)
        ? callback({
            success: true,
            data: {
              id: "10",
              name: "Hematology",
              names: { en: "Hematology" },
              domain: "CLINICAL",
              isActive: true,
              lastupdated: "1791900000000",
            },
          })
        : listAndImpact(endpoint, callback),
    );
    const loadsBefore = getFromOpenElisServer.mock.calls.length;
    fireEvent.click(within(notice).getByRole("button", { name: "Refresh" }));

    await waitFor(() =>
      expect(screen.queryByTestId("lab-unit-deactivate-stale")).toBeNull(),
    );
    expect(
      getFromOpenElisServer.mock.calls
        .slice(loadsBefore)
        .some(([url]) => /\/rest\/lab-units-management\/\d+$/.test(url)),
    ).toBe(true);
  });

  test("offers only active units to take the tests", async () => {
    await openReassign();

    const destinations = Array.from(
      document.querySelectorAll("#lu-deactivate-destination option"),
    ).map((o) => o.textContent);
    expect(destinations).toContain("Chemistry");
    expect(destinations).not.toContain("Parasitology");
  });

  test("says why when the server refuses the deactivation", async () => {
    postToOpenElisServerJsonResponse.mockImplementation((url, body, cb) =>
      cb({
        success: false,
        message: "the destination lab unit is inactive; reactivate it first",
      }),
    );
    await openReassign();
    fireEvent.change(document.querySelector("#lu-deactivate-destination"), {
      target: { value: "11" },
    });
    fireEvent.change(screen.getByLabelText("Type DEACTIVATE to confirm"), {
      target: { value: "DEACTIVATE" },
    });
    fireEvent.click(
      screen.getByRole("button", { name: /Deactivate lab unit$/ }),
    );

    expect(
      await screen.findByText(
        "the destination lab unit is inactive; reactivate it first",
      ),
    ).toBeInTheDocument();
    expect(
      screen.getByText("This lab unit currently holds:"),
    ).toBeInTheDocument();
  });

  // OGC-1459 review: the inactive-destination refusal reads in the user's
  // language, not the server's English text.
  test("an inactive destination refusal is shown as the translated message", async () => {
    postToOpenElisServerJsonResponse.mockImplementation((url, body, cb) =>
      cb({
        success: false,
        refusal: "destination.inactive",
        message: "the destination lab unit is inactive; reactivate it first",
      }),
    );
    await openReassign();
    fireEvent.change(document.querySelector("#lu-deactivate-destination"), {
      target: { value: "11" },
    });
    fireEvent.change(screen.getByLabelText("Type DEACTIVATE to confirm"), {
      target: { value: "DEACTIVATE" },
    });
    fireEvent.click(
      screen.getByRole("button", { name: /Deactivate lab unit$/ }),
    );

    expect(
      await screen.findByText(
        messages["error.labUnit.deactivate.destinationInactive"],
      ),
    ).toBeInTheDocument();
    expect(
      screen.queryByText(
        "the destination lab unit is inactive; reactivate it first",
      ),
    ).toBeNull();
  });

  /** OGC-1463: a save from a page older than another admin's change is refused. */
  test("sends the loaded version and shows a stale save", async () => {
    putToOpenElisServerFullResponse.mockImplementation((url, body, cb) =>
      cb({
        status: 409,
        json: () => Promise.resolve({ success: false, conflict: "stale" }),
      }),
    );
    renderPage("/MasterListsPage/LabUnitManagement/10/basic-info");
    const description = await waitFor(() => {
      const el = document.getElementById("lu-description");
      expect(el).not.toBeNull();
      return el;
    });
    fireEvent.change(description, { target: { value: "Changed here" } });
    fireEvent.click(screen.getByText("Save"));

    expect(await screen.findByTestId("lab-unit-stale-save")).toHaveTextContent(
      messages["error.staleSave.section"],
    );
    expect(
      JSON.parse(putToOpenElisServerFullResponse.mock.calls[0][1]).lastupdated,
    ).toBe("1791800000000");
  });

  /** OGC-1465: a rename onto another unit's name says so. */
  test("a rename onto another unit's name names the problem", async () => {
    putToOpenElisServerFullResponse.mockImplementation((url, body, cb) =>
      cb({
        status: 409,
        json: () =>
          Promise.resolve({
            success: false,
            message: "A lab unit with this name already exists",
          }),
      }),
    );
    renderPage("/MasterListsPage/LabUnitManagement/10/basic-info");
    const description = await waitFor(() => {
      const el = document.getElementById("lu-description");
      expect(el).not.toBeNull();
      return el;
    });
    fireEvent.change(description, { target: { value: "Changed here" } });
    fireEvent.click(screen.getByText("Save"));

    expect(
      await screen.findByText(
        new RegExp(messages["error.labUnit.name.duplicate"]),
      ),
    ).toBeInTheDocument();
    expect(screen.queryByTestId("lab-unit-stale-save")).toBeNull();
  });

  test("a refused save shows the server's reason", async () => {
    putToOpenElisServerFullResponse.mockImplementation((url, body, cb) =>
      cb({
        status: 422,
        json: () =>
          Promise.resolve({
            success: false,
            message: "Select an active, orderable test in this lab unit",
          }),
      }),
    );
    renderPage("/MasterListsPage/LabUnitManagement/10/basic-info");
    const description = await waitFor(() => {
      const el = document.getElementById("lu-description");
      expect(el).not.toBeNull();
      return el;
    });
    fireEvent.change(description, { target: { value: "Changed here" } });
    fireEvent.click(screen.getByText("Save"));

    expect(
      await screen.findByText(
        /Select an active, orderable test in this lab unit/,
      ),
    ).toBeInTheDocument();
  });
});

test("saves the lab's tracked-media requirement and configured Gram stain test", async () => {
  renderPage();
  fireEvent.click(await screen.findByText("Edit"));
  fireEvent.click(
    await screen.findByRole("switch", {
      name: messages["microbiology.culture.requireTrackedMedia"],
    }),
  );
  fireEvent.click(
    screen.getByRole("combobox", {
      name: messages["microbiology.culture.gramTest"],
    }),
  );
  expect(
    screen.queryByRole("option", { name: "Inactive Gram stain" }),
  ).not.toBeInTheDocument();
  expect(
    screen.queryByRole("option", { name: "Non-orderable Gram stain" }),
  ).not.toBeInTheDocument();
  expect(
    screen.queryByRole("option", { name: "Unspecified orderability" }),
  ).not.toBeInTheDocument();
  fireEvent.click(await screen.findByText("Configured Gram stain"));
  fireEvent.click(screen.getByText("Save"));
  expect(putToOpenElisServerFullResponse).toHaveBeenCalled();
  expect(JSON.parse(putToOpenElisServerFullResponse.mock.calls[0][1])).toEqual(
    expect.objectContaining({
      requireTrackedMedia: true,
      gramStainTestId: "30",
      isActive: true,
    }),
  );
});

describe("LabUnitManagement list view MultiSelect domain filter & summary counts (T211 & T212)", () => {
  const multiDomainUnits = [
    {
      id: "10",
      name: "Hematology",
      names: { en: "Hematology" },
      description: "Blood analysis",
      domain: "CLINICAL",
      isActive: true,
      sortOrder: 1,
      testCount: 4,
    },
    {
      id: "11",
      name: "Water Testing",
      names: { en: "Water Testing" },
      description: "Potable water sampling",
      domain: "ENVIRONMENTAL",
      isActive: true,
      sortOrder: 2,
      testCount: 6,
    },
    {
      id: "12",
      name: "Soil Surveillance",
      names: { en: "Soil Surveillance" },
      description: "Archived env unit",
      domain: "ENVIRONMENTAL",
      isActive: false,
      sortOrder: 3,
      testCount: 2,
    },
    {
      id: "13",
      name: "Mosquito ID",
      names: { en: "Mosquito ID" },
      description: "Vector biology",
      domain: "VECTOR",
      isActive: true,
      sortOrder: 4,
      testCount: 5,
    },
  ];

  beforeEach(() => {
    getFromOpenElisServer.mockImplementation((endpoint, callback) => {
      if (endpoint === "/rest/supportedlocales/active") {
        callback([
          {
            id: "1",
            localeCode: "en",
            displayName: "English",
            active: true,
            fallback: true,
            sortOrder: 1,
          },
        ]);
      } else if (endpoint === "/rest/domains") {
        callback([
          { id: "CLINICAL", labelKey: "label.domain.CLINICAL" },
          { id: "ENVIRONMENTAL", labelKey: "label.domain.ENVIRONMENTAL" },
          { id: "VECTOR", labelKey: "label.domain.VECTOR" },
        ]);
      } else if (endpoint === "/rest/lab-units-management") {
        callback({ success: true, data: multiDomainUnits });
      } else {
        callback(undefined);
      }
    });
  });

  test("filters by multiple domains via Carbon MultiSelect combined with search and status via AND", async () => {
    const user = userEvent.setup();
    renderPage();

    await screen.findByText("Hematology");

    const domainFilter = screen.getByRole("combobox", {
      name: /Filter by Domain/i,
    });
    await user.click(domainFilter);

    await user.click(screen.getByRole("option", { name: "Clinical" }));
    await user.click(screen.getByRole("option", { name: "Environmental" }));

    // Multi-domain filter shows Clinical + Environmental, hides Vector
    expect(screen.getByText("Hematology")).toBeInTheDocument();
    expect(screen.getByText("Water Testing")).toBeInTheDocument();
    expect(screen.getByText("Soil Surveillance")).toBeInTheDocument();
    expect(screen.queryByText("Mosquito ID")).not.toBeInTheDocument();

    // Combine with Status = Active via AND → excludes inactive Soil Surveillance
    const statusFilter = screen.getByLabelText(
      messages["label.labUnit.filterStatus"],
    );
    fireEvent.change(statusFilter, { target: { value: "active" } });

    expect(screen.getByText("Hematology")).toBeInTheDocument();
    expect(screen.getByText("Water Testing")).toBeInTheDocument();
    expect(screen.queryByText("Soil Surveillance")).not.toBeInTheDocument();

    // Combine with Search text via AND → narrows to Water Testing only
    const searchInput = screen.getByPlaceholderText(
      messages["placeholder.labUnit.search"],
    );
    fireEvent.change(searchInput, { target: { value: "Water" } });

    expect(screen.queryByText("Hematology")).not.toBeInTheDocument();
    expect(screen.getByText("Water Testing")).toBeInTheDocument();
  });

  test("displays total and filtered assignment counts in the summary panel (T212)", async () => {
    const user = userEvent.setup();
    renderPage();

    await screen.findByText("Hematology");

    // 4 + 6 + 2 + 5 = 17 assigned tests total
    expect(screen.getByText("17 assigned tests")).toBeInTheDocument();

    const domainFilter = screen.getByRole("combobox", {
      name: /Filter by Domain/i,
    });
    await user.click(domainFilter);
    await user.click(screen.getByRole("option", { name: "Environmental" }));

    // Environmental units hold 6 + 2 = 8 of 17 assigned tests
    expect(screen.getByText("Assigned tests: 8 of 17")).toBeInTheDocument();
  });
});
