import React from "react";
import { fireEvent, render, screen, within } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import messages from "../../../languages/en.json";
import { ConfigurationContext } from "../../layout/Layout";
import WorkplanPrintTable from "./WorkplanPrintTable";

const rows = [
  {
    analysisId: "11",
    accessionNumber: "DEV-001",
    patientName: "Doe, Jane",
    subjectNumber: "SUBJ-77",
    nextVisitDate: "15/01/2027",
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

const renderTable = (configurationProperties, props = {}) =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <ConfigurationContext.Provider value={{ configurationProperties }}>
        <WorkplanPrintTable rows={rows} {...props} />
      </ConfigurationContext.Provider>
    </IntlProvider>,
  );

const headers = () =>
  screen.getAllByRole("columnheader").map((header) => header.textContent);

describe("WorkplanPrintTable (OGC-1807)", () => {
  it("marks a row of an EQA order with the EQA badge, as the legacy pages did", () => {
    render(
      <IntlProvider locale="en" messages={messages}>
        <ConfigurationContext.Provider value={{ configurationProperties: {} }}>
          <WorkplanPrintTable
            rows={[
              { ...rows[0], eqaSample: true, eqaPriority: "URGENT" },
              rows[1],
            ]}
          />
        </ConfigurationContext.Provider>
      </IntlProvider>,
    );

    expect(
      within(screen.getByTestId("workplan-print-row-11")).getByText("EQA"),
    ).toBeInTheDocument();
    expect(
      within(screen.getByTestId("workplan-print-row-12")).queryByText("EQA"),
    ).not.toBeInTheDocument();
  });

  it("shows the patient and no optional column while the settings are off", () => {
    renderTable({
      SUBJECT_ON_WORKPLAN: "false",
      NEXT_VISIT_DATE_ON_WORKPLAN: "false",
      RESULTS_ON_WORKPLAN: "false",
    });

    expect(headers()).toContain("Patient");
    expect(headers()).not.toContain(messages["patient.subject.number"]);
    expect(headers()).not.toContain(messages["sample.entry.nextVisit.date"]);
    expect(headers()).not.toContain("Result");
    expect(screen.getByText("Doe, Jane")).toBeInTheDocument();
    expect(screen.queryByText("SUBJ-77")).not.toBeInTheDocument();
    expect(screen.queryByText("15/01/2027")).not.toBeInTheDocument();
  });

  it("follows each Workplan print setting once it is on", () => {
    renderTable({
      SUBJECT_ON_WORKPLAN: "true",
      NEXT_VISIT_DATE_ON_WORKPLAN: "TRUE",
      RESULTS_ON_WORKPLAN: "true",
    });

    expect(headers()).toContain(messages["patient.subject.number"]);
    expect(headers()).not.toContain("Patient");
    expect(headers()).toContain(messages["sample.entry.nextVisit.date"]);
    expect(headers()).toContain("Result");
    expect(screen.getByText("SUBJ-77")).toBeInTheDocument();
    expect(screen.queryByText("Doe, Jane")).not.toBeInTheDocument();
    expect(screen.getByText("15/01/2027")).toBeInTheDocument();
  });

  it("marks only the nonconforming test", () => {
    renderTable({});

    const marked = within(screen.getByTestId("workplan-print-row-11"));
    const plain = within(screen.getByTestId("workplan-print-row-12"));
    expect(
      marked.getByAltText(messages["result.nonconforming.item"]),
    ).toBeInTheDocument();
    expect(plain.queryByRole("img")).not.toBeInTheDocument();
  });

  it("offers a Remove box per row only when removable", () => {
    const onRemoveChange = vi.fn();
    const { unmount } = renderTable({});
    expect(screen.queryByRole("checkbox")).not.toBeInTheDocument();
    unmount();

    renderTable(
      {},
      { removable: true, removed: new Set(["12"]), onRemoveChange },
    );

    expect(screen.getByTestId("workplan-print-row-12")).toHaveClass(
      "workplan-print__removed",
    );
    expect(screen.getByTestId("workplan-print-row-11")).not.toHaveClass(
      "workplan-print__removed",
    );
    fireEvent.click(
      screen.getByLabelText(/^Leave .+ Hemoglobin off the printed list$/),
    );
    expect(onRemoveChange).toHaveBeenCalledWith("11", true);
  });
});
