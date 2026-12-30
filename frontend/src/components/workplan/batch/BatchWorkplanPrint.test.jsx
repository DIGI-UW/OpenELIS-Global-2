import React from "react";
import { render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { MemoryRouter, Route } from "react-router-dom";
import messages from "../../../languages/en.json";
import { ConfigurationContext } from "../../layout/Layout";
import { getFromOpenElisServer } from "../../utils/Utils";
import BatchWorkplanPrint from "./BatchWorkplanPrint";

vi.mock("../../utils/Utils", () => ({
  convertAlphaNumLabNumForDisplay: vi.fn((value) => value),
  getFromOpenElisServer: vi.fn(),
}));

const batch = {
  id: 24,
  name: "Cytology AM",
  status: "ACTIVE",
  itemCount: 1,
  generatedAt: "2026-12-29T07:00:00Z",
  releases: [],
  items: [
    {
      analysisId: "31",
      accessionNumber: "DEV-031",
      patientName: "Doe, Jane",
      subjectNumber: "SUBJ-31",
      nextVisitDate: "15/01/2027",
      testName: "Pap smear",
      sampleType: "Cervical",
      priority: "ROUTINE",
      nonconforming: true,
    },
  ],
};

const renderPrint = (configurationProperties) =>
  render(
    <MemoryRouter initialEntries={["/Workplan/batch/24/print"]}>
      <IntlProvider locale="en" messages={messages}>
        <ConfigurationContext.Provider value={{ configurationProperties }}>
          <Route path="/Workplan/batch/:id/print">
            <BatchWorkplanPrint />
          </Route>
        </ConfigurationContext.Provider>
      </IntlProvider>
    </MemoryRouter>,
  );

const headers = () =>
  screen.getAllByRole("columnheader").map((header) => header.textContent);

beforeEach(() => {
  getFromOpenElisServer.mockReset();
  getFromOpenElisServer.mockImplementation((url, callback) => callback(batch));
});

describe("BatchWorkplanPrint follows the Workplan print settings (OGC-1807)", () => {
  it("has no Result column and names the patient while the settings are off", async () => {
    renderPrint({});

    expect(await screen.findByText("Doe, Jane")).toBeInTheDocument();
    expect(headers()).not.toContain("Result");
    expect(screen.queryByText("SUBJ-31")).not.toBeInTheDocument();
    expect(
      screen.getByAltText(messages["result.nonconforming.item"]),
    ).toBeInTheDocument();
  });

  it("says what the nonconforming marker means, as the printed list does", async () => {
    renderPrint({});

    const legend = await screen.findByTestId("workplan-print-legend");
    expect(legend).toHaveTextContent(messages["result.nonconforming.item"]);
    expect(
      screen.queryByTestId("workplan-print-total"),
    ).not.toBeInTheDocument();
  });

  it("shows the subject number, next visit and a Result column when on", async () => {
    renderPrint({
      SUBJECT_ON_WORKPLAN: "true",
      NEXT_VISIT_DATE_ON_WORKPLAN: "true",
      RESULTS_ON_WORKPLAN: "true",
    });

    expect(await screen.findByText("SUBJ-31")).toBeInTheDocument();
    expect(screen.queryByText("Doe, Jane")).not.toBeInTheDocument();
    expect(screen.getByText("15/01/2027")).toBeInTheDocument();
    expect(headers()).toContain("Result");
  });
});
