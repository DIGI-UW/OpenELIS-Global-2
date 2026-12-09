import React from "react";
import { render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import messages from "../../../../languages/en.json";

/**
 * OGC-1753: a record's history names each changed field by the form's label
 * and shows list values by their names, so a cleared supervising facility, a
 * category change or a deactivation reads as the form does, not as stored
 * keys and dictionary ids.
 */
const { api } = vi.hoisted(() => ({ api: { getHistory: vi.fn() } }));

vi.mock("../locationsApi", () => api);

import HistoryPanel from "../HistoryPanel";
import { LocationsContext } from "../LocationsPage";

const LISTS = {
  categories: [
    { id: "1372", label: "Health centre" },
    { id: "1371", label: "District hospital" },
  ],
  ownerships: [{ id: "1376", label: "Government" }],
  serviceTypes: [{ id: "INPATIENT", label: "Inpatient" }],
  referralStatuses: [{ id: "Approved", label: "Approved" }],
};

const ENTRIES = [
  {
    id: "2",
    action: "EDITED",
    when: "2026-12-09 08:13",
    user: "ELIS, Open",
    changes: [
      { field: "supervisingFacility", oldValue: "Walk HC", newValue: null },
      { field: "categoryId", oldValue: "1372", newValue: "1371" },
      { field: "ownershipId", oldValue: null, newValue: "1376" },
      { field: "identifier:MFL", oldValue: "17", newValue: "18" },
    ],
  },
  {
    id: "1",
    action: "DEACTIVATED",
    when: "2026-12-09 08:09",
    user: "ELIS, Open",
    changes: [{ field: "active", oldValue: "Y", newValue: "N" }],
  },
];

const renderPanel = () =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <LocationsContext.Provider
        value={{ lists: LISTS, reloadLists: vi.fn(), notify: vi.fn() }}
      >
        <HistoryPanel id="39" name="Walk Aid Post" />
      </LocationsContext.Provider>
    </IntlProvider>,
  );

const line = (label) =>
  screen.getByText(
    (content, element) =>
      element.tagName === "DIV" &&
      !element.querySelector("div") &&
      element.textContent.startsWith(`${label}:`),
  );

describe("HistoryPanel field names and values (OGC-1753)", () => {
  beforeEach(() => {
    api.getHistory.mockReset();
    api.getHistory.mockResolvedValue(ENTRIES);
  });

  it("names each field by the form's label and shows list values by name", async () => {
    renderPanel();
    await screen.findByText("Walk HC");

    expect(line("Supervising facility")).toHaveTextContent(
      "Supervising facility: Walk HC (empty)",
    );
    expect(line("Category")).toHaveTextContent(
      "Category: Health centre District hospital",
    );
    expect(line("Ownership")).toHaveTextContent(
      "Ownership: (empty) Government",
    );
    expect(line("MFL")).toHaveTextContent("MFL: 17 18");
    expect(line("Active")).toHaveTextContent("Active: Yes No");
    expect(
      screen.queryByText(/categoryId|supervisingFacility|1372/),
    ).toBeNull();
  });
});
