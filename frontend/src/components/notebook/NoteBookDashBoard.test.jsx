import React from "react";
import { fireEvent, render, screen } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import { IntlProvider } from "react-intl";
import { MemoryRouter } from "react-router-dom";
import { vi } from "vitest";
import messages from "../../languages/en.json";
import UserSessionDetailsContext from "../../UserSessionDetailsContext";
import { NotificationContext } from "../layout/contexts";
import NoteBookDashBoard from "./NoteBookDashBoard";

const { mockGetFromOpenElisServer } = vi.hoisted(() => ({
  mockGetFromOpenElisServer: vi.fn(),
}));

vi.mock("../utils/Utils", () => ({
  getFromOpenElisServer: mockGetFromOpenElisServer,
}));

vi.mock("../common/CustomDatePicker", () => ({
  default: ({ id, labelText, value, onChange }) => (
    <input
      id={id}
      aria-label={labelText}
      value={value || ""}
      onChange={(event) => onChange(event.target.value)}
    />
  ),
}));

const renderDashboard = () =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <MemoryRouter>
        <UserSessionDetailsContext.Provider
          value={{ userSessionDetails: { userId: 1 } }}
        >
          <NotificationContext.Provider value={{ notificationVisible: false }}>
            <NoteBookDashBoard />
          </NotificationContext.Provider>
        </UserSessionDetailsContext.Provider>
      </MemoryRouter>
    </IntlProvider>,
  );

const getEntryRequests = () =>
  mockGetFromOpenElisServer.mock.calls.filter(([endpoint]) =>
    endpoint.startsWith("/rest/notebook/dashboard/entries?"),
  );

describe("NoteBookDashBoard filter behavior", () => {
  beforeEach(() => {
    mockGetFromOpenElisServer.mockReset();
  });

  it("encodes special characters in tag filters", async () => {
    renderDashboard();

    const tagInput = screen.getByLabelText(
      messages["notebook.tags.modal.add.label"],
    );

    fireEvent.change(tagInput, {
      target: { value: "blood & urine" },
    });

    await waitFor(() => {
      const requests = getEntryRequests();
      expect(requests.length).toBeGreaterThanOrEqual(2);
      expect(requests[requests.length - 1][0]).toContain(
        "tags=blood%20%26%20urine",
      );
    });
  });

  it("aborts the previous request when filters change", async () => {
    renderDashboard();

    const initialRequest = getEntryRequests()[0];
    const initialSignal = initialRequest[2];

    expect(initialSignal).toBeInstanceOf(AbortSignal);
    expect(initialSignal.aborted).toBe(false);

    fireEvent.change(
      screen.getByLabelText(messages["notebook.tags.modal.add.label"]),
      { target: { value: "new-tag" } },
    );

    await waitFor(() => {
      expect(getEntryRequests().length).toBeGreaterThanOrEqual(2);
      expect(initialSignal.aborted).toBe(true);
    });
  });

  it("clears tag and date filters when All Entries is clicked", async () => {
    renderDashboard();

    const tagInput = screen.getByLabelText(
      messages["notebook.tags.modal.add.label"],
    );
    const startDate = screen.getByLabelText(messages["eorder.date.start"]);
    const endDate = screen.getByLabelText(messages["eorder.date.end"]);

    fireEvent.change(tagInput, {
      target: { value: "blood" },
    });
    fireEvent.change(startDate, {
      target: { value: "01/12/2026" },
    });
    fireEvent.change(endDate, {
      target: { value: "15/12/2026" },
    });

    expect(tagInput).toHaveValue("blood");
    expect(startDate).toHaveValue("01/12/2026");
    expect(endDate).toHaveValue("15/12/2026");

    fireEvent.click(
      screen.getByRole("button", {
        name: messages["notebook.heading.allEntries"],
      }),
    );

    await waitFor(() => {
      expect(tagInput).toHaveValue("");
      expect(startDate).toHaveValue("");
      expect(endDate).toHaveValue("");
    });
  });
});
