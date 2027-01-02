/**
 * BatchWorkplanPrint (OGC-1200 FR-I2): the bench sheet lists the tests in the
 * run's planned order, numbered, with each blank, control and duplicate place
 * on its own marked line; a batch whose run has no plan prints in batch order.
 */
import React from "react";
import { vi } from "vitest";
import { act, render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import messages from "../../../languages/en.json";

const { utilsMock } = vi.hoisted(() => ({
  utilsMock: {
    getFromOpenElisServer: vi.fn(),
    convertAlphaNumLabNumForDisplay: (value) => value,
  },
}));

vi.mock("../../utils/Utils", () => utilsMock);
vi.mock("react-router-dom", async () => ({
  ...(await vi.importActual("react-router-dom")),
  useParams: () => ({ id: "5" }),
}));

import { ConfigurationContext } from "../../layout/Layout";
import BatchWorkplanPrint from "./BatchWorkplanPrint";

const BATCH = {
  id: 5,
  name: "Glucose AM",
  status: "ACTIVE",
  runId: 9,
  itemCount: 2,
  releases: [],
  items: [
    {
      analysisId: 501,
      accessionNumber: "DEV0126000001",
      patientName: "Ann",
      testName: "Glucose",
    },
    {
      analysisId: 502,
      accessionNumber: "DEV0126000002",
      patientName: "Ben",
      testName: "Glucose",
    },
  ],
};

const PLAN = [
  { id: 1, position: 1, kind: "BLANK", testId: "7", testName: "Glucose" },
  {
    id: 2,
    position: 2,
    kind: "CONTROL",
    testId: "7",
    testName: "Glucose",
    controlLevel: "NORMAL",
  },
  { id: 3, position: 3, kind: "SAMPLE", testId: "7", analysisId: "502" },
  {
    id: 4,
    position: 4,
    kind: "DUPLICATE",
    testId: "7",
    testName: "Glucose",
    parentAnalysisId: "502",
    parentAccession: "DEV0126000002",
  },
  { id: 5, position: 5, kind: "SAMPLE", testId: "7", analysisId: "501" },
];

const renderSheet = (plan, batch = BATCH, configurationProperties = {}) => {
  utilsMock.getFromOpenElisServer.mockImplementation((url, callback) => {
    if (typeof callback === "function") {
      callback(String(url).includes("/positions") ? plan : batch);
    }
  });
  render(
    <IntlProvider locale="en" messages={messages}>
      <ConfigurationContext.Provider value={{ configurationProperties }}>
        <BatchWorkplanPrint />
      </ConfigurationContext.Provider>
    </IntlProvider>,
  );
};

const cellsOf = (testId) =>
  Array.from(screen.getByTestId(testId).querySelectorAll("td")).map((cell) => ({
    text: cell.textContent,
    span: Number(cell.getAttribute("colspan") || 1),
  }));

const width = (cells) => cells.reduce((sum, cell) => sum + cell.span, 0);

const bodyRows = () =>
  screen
    .getAllByRole("row")
    .map((row) => row.textContent)
    .filter((text) => text.includes("DEV0126"));

describe("OGC-1200 FR-I2 the batch bench sheet", () => {
  beforeEach(() => utilsMock.getFromOpenElisServer.mockReset());

  it("prints the planned order with the QC places marked", () => {
    renderSheet(PLAN);

    expect(utilsMock.getFromOpenElisServer).toHaveBeenCalledWith(
      "/rest/result-runs/9/positions",
      expect.any(Function),
    );
    expect(screen.getByText("Pos.")).toBeInTheDocument();
    expect(screen.getByTestId("bench-row-1")).toHaveTextContent("Blank");
    expect(screen.getByTestId("bench-row-1")).toHaveClass(
      "batch-workplan-print__qc",
    );
    expect(screen.getByTestId("bench-row-2")).toHaveTextContent(
      "Control: Normal",
    );
    expect(screen.getByTestId("bench-row-3")).toHaveTextContent(
      "DEV0126000002",
    );
    expect(screen.getByTestId("bench-row-3")).toHaveTextContent("Ben");
    expect(screen.getByTestId("bench-row-4")).toHaveTextContent(
      "Duplicate of DEV0126000002",
    );
    expect(screen.getByTestId("bench-row-5")).toHaveTextContent(
      "DEV0126000001",
    );
    expect(screen.getByTestId("bench-row-5")).not.toHaveClass(
      "batch-workplan-print__qc",
    );
  });

  it("prints a duplicate's aliquot number so the bench finds its tube (FR-I3)", () => {
    renderSheet(
      PLAN.map((line) =>
        line.kind === "DUPLICATE"
          ? { ...line, aliquotNumber: "DEV0126000002-1.1" }
          : line,
      ),
    );

    expect(screen.getByTestId("bench-row-4")).toHaveTextContent(
      "Duplicate of DEV0126000002, Aliquot DEV0126000002-1.1",
    );
  });

  it("keeps the planned places in line with every Workplan print setting on", () => {
    const items = BATCH.items.map((item) => ({
      ...item,
      subjectNumber: `SUBJ-${item.analysisId}`,
      nextVisitDate: "15/01/2027",
    }));
    renderSheet(
      PLAN,
      { ...BATCH, items },
      {
        SUBJECT_ON_WORKPLAN: "true",
        NEXT_VISIT_DATE_ON_WORKPLAN: "true",
        RESULTS_ON_WORKPLAN: "true",
      },
    );

    const columns = screen.getAllByRole("columnheader");
    const tables = screen.getAllByRole("table");
    const headerCount = tables[tables.length - 1].querySelectorAll("th").length;
    expect(columns.map((header) => header.textContent)).toContain("Result");
    expect(screen.getByTestId("bench-row-3")).toHaveTextContent("SUBJ-502");
    expect(screen.getByTestId("bench-row-3")).not.toHaveTextContent("Ben");
    expect(screen.getByTestId("bench-row-3")).toHaveTextContent("15/01/2027");
    expect(width(cellsOf("bench-row-1"))).toBe(headerCount);
    expect(width(cellsOf("bench-row-3"))).toBe(headerCount);
    expect(cellsOf("bench-row-1")[0].text).toBe("1");
    expect(cellsOf("bench-row-3")[0].text).toBe("3");
  });

  it("holds the tests and the Print button until the run's places arrive", () => {
    let deliverPlan;
    utilsMock.getFromOpenElisServer.mockImplementation((url, callback) => {
      if (typeof callback !== "function") {
        return;
      }
      if (String(url).includes("/positions")) {
        deliverPlan = callback;
      } else {
        callback(BATCH);
      }
    });
    render(
      <IntlProvider locale="en" messages={messages}>
        <ConfigurationContext.Provider value={{ configurationProperties: {} }}>
          <BatchWorkplanPrint />
        </ConfigurationContext.Provider>
      </IntlProvider>,
    );

    expect(
      screen.queryByTestId("workplan-print-table"),
    ).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: /print/i })).toBeDisabled();

    act(() => deliverPlan(PLAN));

    expect(screen.getByTestId("workplan-print-table")).toBeInTheDocument();
    expect(screen.getByText("Pos.")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /print/i })).toBeEnabled();
  });

  it("says the places could not be loaded when the plan fails, and lists the batch order", () => {
    renderSheet(undefined);

    expect(
      screen.getByText(
        "The run's planned places could not be loaded. The tests are listed in batch order.",
      ),
    ).toBeInTheDocument();
    expect(screen.queryByText("Pos.")).not.toBeInTheDocument();
    const rows = bodyRows();
    expect(rows[0]).toContain("DEV0126000001");
    expect(rows[1]).toContain("DEV0126000002");
  });

  it("prints a batch without a run straight away, in batch order", () => {
    renderSheet(PLAN, { ...BATCH, runId: undefined });

    expect(utilsMock.getFromOpenElisServer).toHaveBeenCalledTimes(1);
    expect(screen.getByRole("button", { name: /print/i })).toBeEnabled();
    expect(screen.queryByText("Pos.")).not.toBeInTheDocument();
    expect(
      screen.queryByText(
        "The run's planned places could not be loaded. The tests are listed in batch order.",
      ),
    ).not.toBeInTheDocument();
  });

  const NOT_RELEASED =
    "This batch has not been released; generate its workplan first.";

  it("does not call an archived batch that was released unreleased", () => {
    renderSheet(PLAN, {
      ...BATCH,
      status: "ARCHIVED",
      generatedAt: 1798670641365,
    });

    expect(screen.queryByText(NOT_RELEASED)).not.toBeInTheDocument();
  });

  it("still warns for an archived batch that was never released", () => {
    renderSheet([], { ...BATCH, status: "ARCHIVED", generatedAt: null });

    expect(screen.getByText(NOT_RELEASED)).toBeInTheDocument();
  });

  it("warns for a batch back in setup", () => {
    renderSheet([], { ...BATCH, status: "DRAFT", generatedAt: null });

    expect(screen.getByText(NOT_RELEASED)).toBeInTheDocument();
  });

  it("prints the batch order, unnumbered, when the run has no plan", () => {
    renderSheet([]);

    expect(screen.queryByText("Pos.")).not.toBeInTheDocument();
    expect(screen.queryByTestId("bench-row-1")).not.toBeInTheDocument();
    const rows = bodyRows();
    expect(rows[0]).toContain("DEV0126000001");
    expect(rows[1]).toContain("DEV0126000002");
  });

  it("says no control lot was checked instead of an empty QC table", () => {
    renderSheet([]);

    expect(screen.getByTestId("bench-qc-none")).toHaveTextContent(
      "No control lot was checked when this batch was released.",
    );
    expect(screen.getAllByRole("table")).toHaveLength(1);
  });

  it("lists each control lot checked at release", () => {
    renderSheet([], {
      ...BATCH,
      releases: [
        {
          controlLotId: "L1",
          testName: "Glucose",
          lotNumber: "LOT-9",
          qcStatus: "PASS",
          releasedAt: "2026-12-30T08:00:00Z",
        },
      ],
    });

    expect(screen.queryByTestId("bench-qc-none")).not.toBeInTheDocument();
    expect(screen.getAllByRole("table")).toHaveLength(2);
    expect(screen.getByText("LOT-9")).toBeInTheDocument();
    expect(screen.getByText("QC pass")).toBeInTheDocument();
  });
});
