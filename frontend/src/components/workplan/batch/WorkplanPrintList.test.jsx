import React from "react";
import { fireEvent, render, screen } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { MemoryRouter, Route } from "react-router-dom";
import messages from "../../../languages/en.json";
import { ConfigurationContext } from "../../layout/Layout";
import { getFromOpenElisServer } from "../../utils/Utils";
import WorkplanPrintList from "./WorkplanPrintList";

vi.mock("../../utils/Utils", () => ({
  convertAlphaNumLabNumForDisplay: vi.fn((value) => value),
  getFromOpenElisServer: vi.fn(),
}));

const pending = [
  {
    analysisId: "11",
    accessionNumber: "DEV-001",
    patientName: "Doe, Jane",
    testName: "Hemoglobin",
    sampleType: "Whole blood",
    priority: "STAT",
    nonconforming: true,
  },
  {
    analysisId: "12",
    accessionNumber: "DEV-002",
    patientName: "Roe, John",
    testName: "Glucose",
    sampleType: "Serum",
    priority: "ROUTINE",
    nonconforming: false,
  },
];

const renderAt = (entry) =>
  render(
    <MemoryRouter initialEntries={[entry]}>
      <IntlProvider locale="en" messages={messages}>
        <ConfigurationContext.Provider value={{ configurationProperties: {} }}>
          <Route path="/Workplan/print" component={WorkplanPrintList} />
          <Route
            path="*"
            render={({ location }) => (
              <output data-testid="location">{`${location.pathname}${location.search}`}</output>
            )}
          />
        </ConfigurationContext.Provider>
      </IntlProvider>
    </MemoryRouter>,
  );

const pageCalls = () => getFromOpenElisServer.mock.calls.map(([url]) => url);

beforeEach(() => {
  getFromOpenElisServer.mockReset();
  getFromOpenElisServer.mockImplementation((url, callback) => {
    const ids = new URL(url, "http://localhost").searchParams.getAll(
      "analysisId",
    );
    const items =
      ids.length > 0
        ? pending.filter((row) => ids.includes(row.analysisId))
        : pending;
    callback({ items, total: items.length });
  });
});

describe("WorkplanPrintList (OGC-1807)", () => {
  it("prints every test the list's filters keep, with the total", async () => {
    renderAt("/Workplan/print?testSectionId=5&page=4");

    expect(await screen.findByText("DEV-001")).toBeInTheDocument();
    expect(screen.getByText("DEV-002")).toBeInTheDocument();
    expect(pageCalls()).toEqual([
      "/rest/batch-workplans/pending-tests/page?testSectionId=5&page=1&pageSize=100",
    ]);
    expect(screen.getByTestId("workplan-print-total")).toHaveTextContent(
      "Total Tests = 2",
    );
    expect(screen.getByTestId("workplan-print-legend")).toHaveTextContent(
      messages["result.nonconforming.item"],
    );
  });

  it("prints only the chosen tests, whatever the filters", async () => {
    renderAt({
      pathname: "/Workplan/print",
      search: "?testSectionId=5",
      state: { analysisIds: ["12"] },
    });

    expect(await screen.findByText("DEV-002")).toBeInTheDocument();
    expect(screen.queryByText("DEV-001")).not.toBeInTheDocument();
    expect(pageCalls()).toEqual([
      "/rest/batch-workplans/pending-tests/page?analysisId=12&page=1&pageSize=100",
    ]);
  });

  it("leaves a removed row out of the total and prints the rest", async () => {
    const print = vi.spyOn(window, "print").mockImplementation(() => {});
    renderAt("/Workplan/print");
    await screen.findByText("DEV-001");

    fireEvent.click(
      screen.getByLabelText("Leave DEV-001 Hemoglobin off the printed list"),
    );

    expect(screen.getByTestId("workplan-print-total")).toHaveTextContent(
      "Total Tests = 1",
    );
    expect(screen.getByTestId("workplan-print-row-11")).toHaveClass(
      "workplan-print__removed",
    );
    fireEvent.click(screen.getByRole("button", { name: "Print workplan" }));
    expect(print).toHaveBeenCalledTimes(1);
    print.mockRestore();
  });

  it("cannot print once every row is removed", async () => {
    renderAt("/Workplan/print");
    await screen.findByText("DEV-001");

    fireEvent.click(
      screen.getByLabelText("Leave DEV-001 Hemoglobin off the printed list"),
    );
    fireEvent.click(
      screen.getByLabelText("Leave DEV-002 Glucose off the printed list"),
    );

    expect(
      screen.getByRole("button", { name: "Print workplan" }),
    ).toBeDisabled();
  });

  it("says the list failed and prints nothing when a page fails", async () => {
    getFromOpenElisServer.mockImplementation((url, callback) =>
      callback(undefined),
    );
    renderAt("/Workplan/print");

    expect(
      await screen.findByText(messages["workplan.print.list.loadFailed"]),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("button", { name: "Print workplan" }),
    ).toBeDisabled();
  });

  it("says so when no pending test matches", async () => {
    getFromOpenElisServer.mockImplementation((url, callback) =>
      callback({ items: [], total: 0 }),
    );
    renderAt("/Workplan/print?search=none");

    expect(
      await screen.findByText(messages["workplan.print.list.empty"]),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("button", { name: "Print workplan" }),
    ).toBeDisabled();
  });

  it("goes back to Workplan with the same filters", async () => {
    renderAt("/Workplan/print?testSectionId=5");
    await screen.findByText("DEV-001");

    fireEvent.click(screen.getByRole("button", { name: "Back to Workplan" }));

    await waitFor(() =>
      expect(screen.getByTestId("location")).toHaveTextContent(
        "/Workplan?testSectionId=5",
      ),
    );
  });
});
