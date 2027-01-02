import React from "react";
import { vi } from "vitest";
import { act, fireEvent, render, screen, within } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { MemoryRouter } from "react-router-dom";
import messages from "../../languages/en.json";
import { NotificationContext } from "../layout/Layout";
import UserSessionDetailsContext from "../../UserSessionDetailsContext";
import CytologyDashboard from "./CytologyDashBoard";

vi.mock("../utils/Utils", async (importOriginal) => {
  const actual = await importOriginal();
  return {
    ...actual,
    getFromOpenElisServer: vi.fn(),
    postToOpenElisServerFullResponse: vi.fn(),
  };
});

import { getFromOpenElisServer } from "../utils/Utils";

// The display list echoes each id as its text, so a label can only come from
// React Intl, never from the served value.
const STATUS_LIST = [
  "PREPARING_SLIDES",
  "SCREENING",
  "READY_FOR_CYTOPATHOLOGIST",
  "COMPLETED",
].map((id) => ({ id, value: id }));

const renderDashboard = ({ messageOverrides = {} } = {}) =>
  render(
    <MemoryRouter initialEntries={["/cytology"]}>
      <IntlProvider locale="en" messages={{ ...messages, ...messageOverrides }}>
        <NotificationContext.Provider value={{ notificationVisible: false }}>
          <UserSessionDetailsContext.Provider
            value={{ userSessionDetails: {} }}
          >
            <CytologyDashboard />
          </UserSessionDetailsContext.Provider>
        </NotificationContext.Provider>
      </IntlProvider>
    </MemoryRouter>,
  );

beforeEach(() => {
  getFromOpenElisServer.mockReset();
  getFromOpenElisServer.mockImplementation((url, callback) => {
    if (url.startsWith("/rest/displayList/CYTOLOGY_STATUS")) {
      return callback(STATUS_LIST);
    }
    if (url.startsWith("/rest/cytology/dashboard/count")) {
      return callback({ inProgress: 1, awaitingReview: 0, complete: 0 });
    }
    if (url.startsWith("/rest/cytology/dashboard?")) {
      return callback({
        items: [
          {
            pathologySampleId: 4,
            labNumber: "ACC4",
            firstName: "A",
            lastName: "B",
            status: "SCREENING",
            requestDate: "2026-09-01",
          },
        ],
        paging: { currentPage: "1", totalPages: "1" },
      });
    }
    return callback([]);
  });
});

it("shows the localized stage label in the Stage column, never the raw enum id", async () => {
  renderDashboard();
  const row = (await screen.findByText("ACC4")).closest("tr");
  expect(
    within(row).getByText(messages["cytology.status.screening"]),
  ).toBeInTheDocument();
  expect(within(row).queryByText("SCREENING")).not.toBeInTheDocument();
});

it("lists the stages by label in the status filter", async () => {
  const { container } = renderDashboard();
  await screen.findByText("ACC4");
  const options = Array.from(
    container.querySelector("#statusFilter").querySelectorAll("option"),
  ).map((o) => o.textContent);
  expect(options).toContain(messages["cytology.status.screening"]);
  expect(options).not.toContain("SCREENING");
});

it("preserves status option DOM identity when an earlier status is removed", async () => {
  let statusCallback;
  getFromOpenElisServer.mockImplementation((url, callback) => {
    if (url.startsWith("/rest/displayList/CYTOLOGY_STATUS")) {
      statusCallback = callback;
      return callback(STATUS_LIST);
    }
    if (url.startsWith("/rest/cytology/dashboard/count")) {
      return callback({ inProgress: 1, awaitingReview: 0, complete: 0 });
    }
    if (url.startsWith("/rest/cytology/dashboard?")) {
      return callback({
        items: [],
        paging: { currentPage: "1", totalPages: "1" },
      });
    }
    return callback([]);
  });

  const { container } = renderDashboard();
  const select = container.querySelector("#statusFilter");
  await waitFor(() =>
    expect(select.querySelector('option[value="SCREENING"]')).not.toBeNull(),
  );
  const screeningOption = select.querySelector('option[value="SCREENING"]');

  act(() => statusCallback(STATUS_LIST.slice(1)));

  expect(select.querySelector('option[value="SCREENING"]')).toBe(
    screeningOption,
  );
});

describe("the loading spinner", () => {
  it("shows the translated dashboard.loading text while the first load is pending", () => {
    getFromOpenElisServer.mockImplementation(() => {});

    renderDashboard({
      messageOverrides: { "dashboard.loading": "Cargando panel..." },
    });

    expect(screen.getByText("Cargando panel...")).toBeInTheDocument();
  });
});

it.each(["A&B", "A#B", "A%41", "A+B"])(
  "searches for %s exactly as it was typed (#6145)",
  async (term) => {
    renderDashboard();
    await screen.findByText("ACC4");

    fireEvent.change(screen.getByRole("searchbox"), {
      target: { value: term },
    });

    await waitFor(() => {
      const url = getFromOpenElisServer.mock.calls
        .map(([endPoint]) => endPoint)
        .filter((endPoint) => endPoint.startsWith("/rest/cytology/dashboard?"))
        .at(-1);
      // Read the way the server reads it, so a term cut short by # fails too.
      expect(
        new URL(url, "http://localhost").searchParams.get("searchTerm"),
      ).toBe(term);
    });
  },
);
