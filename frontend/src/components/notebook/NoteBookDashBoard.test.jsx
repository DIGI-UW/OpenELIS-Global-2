import React from "react";
import { act, fireEvent, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { IntlProvider } from "react-intl";
import { MemoryRouter } from "react-router-dom";
import messages from "../../languages/en.json";
import UserSessionDetailsContext from "../../UserSessionDetailsContext";
import { NotificationContext } from "../layout/Layout";
import { getFromOpenElisServer } from "../utils/Utils";
import NoteBookDashBoard from "./NoteBookDashBoard";

vi.mock("../utils/Utils", () => ({
  getFromOpenElisServer: vi.fn((url, callback) => {
    callback(
      url === "/rest/notebook/dashboard/metrics"
        ? { total: 0, drafts: 0, pending: 0, finalized: 0 }
        : [],
    );
  }),
}));

function renderDashboard() {
  render(
    <IntlProvider locale="en" messages={messages}>
      <MemoryRouter>
        <NotificationContext.Provider value={{ notificationVisible: false }}>
          <UserSessionDetailsContext.Provider
            value={{ userSessionDetails: { userId: "1" } }}
          >
            <NoteBookDashBoard />
          </UserSessionDetailsContext.Provider>
        </NotificationContext.Provider>
      </MemoryRouter>
    </IntlProvider>,
  );
}

it("encodes an ampersand in the notebook tag filter", async () => {
  const user = userEvent.setup();
  renderDashboard();

  await user.type(screen.getByRole("textbox", { name: "Tag" }), "QC&A");

  expect(getFromOpenElisServer).toHaveBeenLastCalledWith(
    expect.stringMatching(
      /^\/rest\/notebook\/dashboard\/entries\?.*&tags=QC%26A$/,
    ),
    expect.any(Function),
  );
});

it("keeps the latest tag's entries when an earlier search finishes last", () => {
  renderDashboard();
  const tag = screen.getByRole("textbox", { name: "Tag" });
  const pending = [];
  const holdResponse = (_url, callback) => pending.push(callback);
  getFromOpenElisServer
    .mockImplementationOnce(holdResponse)
    .mockImplementationOnce(holdResponse);

  fireEvent.change(tag, { target: { value: "QC" } });
  fireEvent.change(tag, { target: { value: "QC&A" } });
  const [respondToQC, respondToQCA] = pending;

  act(() => {
    respondToQCA([{ title: "Ampersand entry", tags: ["QC&A"] }]);
  });
  expect(screen.getByText("Ampersand entry")).toBeInTheDocument();

  act(() => {
    respondToQC([{ title: "Earlier entry", tags: ["QC"] }]);
  });
  expect(screen.queryByText("Earlier entry")).not.toBeInTheDocument();
  expect(screen.getByText("Ampersand entry")).toBeInTheDocument();
});

it("clears both displayed dates and search bounds on All Entries", async () => {
  const user = userEvent.setup();
  renderDashboard();
  const startDate = () => screen.getByRole("textbox", { name: "Start Date" });
  const endDate = () => screen.getByRole("textbox", { name: "End Date" });

  fireEvent.input(startDate(), { target: { value: "01/15/2026" } });
  fireEvent.input(endDate(), { target: { value: "01/16/2026" } });
  expect(startDate()).toHaveValue("01/15/2026");
  expect(endDate()).toHaveValue("01/16/2026");
  expect(getFromOpenElisServer).toHaveBeenLastCalledWith(
    expect.stringContaining("&fromDate=01%2F15%2F2026&toDate=01%2F16%2F2026&"),
    expect.any(Function),
  );

  await user.click(screen.getByRole("button", { name: "All Entries" }));
  expect(getFromOpenElisServer).toHaveBeenLastCalledWith(
    expect.stringContaining("&fromDate=&toDate=&"),
    expect.any(Function),
  );
  expect(startDate()).toHaveValue("");
  expect(endDate()).toHaveValue("");
});
