import React from "react";
import { render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import messages from "../../../../languages/en.json";
import RunQcItems, { RunQcItemLine } from "./RunQcItems";

const renderItems = (items: RunQcItemLine[]) =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <RunQcItems items={items} />
    </IntlProvider>,
  );

describe("OGC-1200 FR-C13 field items on a run", () => {
  it("labels a field blank and a field duplicate with their order", () => {
    renderItems([
      {
        id: 7,
        kind: "BLANK",
        observed: "0.9",
        evaluation: "FAIL",
        detail: "Result = 0.9 (threshold 0.5)",
        scope: "FIELD",
        orderNumber: "DEV01260000000000501",
      },
      {
        id: 8,
        kind: "DUPLICATE",
        observed: "130",
        evaluation: "PASS",
        detail: "RPD = 6.1% (threshold 10%)",
        scope: "FIELD",
        orderNumber: "DEV01260000000000501",
      },
    ]);

    const blank = screen.getByTestId("run-qc-item-field-7");
    expect(blank).toHaveTextContent(
      "Field blank (from order DEV01260000000000501) · 0.9 · Result = 0.9 (threshold 0.5)",
    );
    expect(blank).toHaveTextContent("Fail");
    expect(screen.getByTestId("run-qc-item-field-8")).toHaveTextContent(
      "Field duplicate (from order DEV01260000000000501) · 130",
    );
  });

  it("keeps a lab item and a field item of the same id apart", () => {
    renderItems([
      {
        id: 7,
        kind: "DUPLICATE",
        observed: "100",
        parentAccession: "DEV01260000000000444",
        evaluation: "NOT_EVALUATED",
        scope: "LAB",
      },
      {
        id: 7,
        kind: "BLANK",
        observed: "0.1",
        evaluation: "PASS",
        scope: "FIELD",
        orderNumber: "DEV01260000000000501",
      },
    ]);

    expect(screen.getByTestId("run-qc-item-7")).toHaveTextContent(
      "Duplicate of DEV01260000000000444 · 100",
    );
    expect(screen.getByTestId("run-qc-item-7")).not.toHaveTextContent(
      "from order",
    );
    expect(screen.getByTestId("run-qc-item-field-7")).toHaveTextContent(
      "Field blank (from order DEV01260000000000501)",
    );
  });

  it("shows a lab item without a scope as before", () => {
    renderItems([
      { id: 3, kind: "BLANK", observed: "0.4", evaluation: "PASS" },
    ]);

    expect(screen.getByTestId("run-qc-item-3")).toHaveTextContent(
      "Blank · 0.4",
    );
  });
});
