import React from "react";
import { render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import messages from "../../../languages/en.json";
import { RangeStatusChip, rangeStatusFor } from "./flags";

// builds a numeric row with the fields rangeStatusFor reads
const numericRow = (overrides: Record<string, unknown> = {}) => ({
  resultType: "N",
  resultValue: "5",
  lowerNormalRange: 3,
  upperNormalRange: 7,
  ...overrides,
});

describe("rangeStatusFor", () => {
  it("is Low below the range, High above it and Normal inside it", () => {
    expect(rangeStatusFor(numericRow({ resultValue: "2.9" }))).toBe("LOW");
    expect(rangeStatusFor(numericRow({ resultValue: "7.1" }))).toBe("HIGH");
    expect(rangeStatusFor(numericRow({ resultValue: "5" }))).toBe("NORMAL");
  });

  it("treats the range bounds themselves as Normal", () => {
    expect(rangeStatusFor(numericRow({ resultValue: "3" }))).toBe("NORMAL");
    expect(rangeStatusFor(numericRow({ resultValue: "7" }))).toBe("NORMAL");
  });

  it("reads bounds sent as text", () => {
    const row = numericRow({
      resultValue: "9",
      lowerNormalRange: "3",
      upperNormalRange: "7",
    });
    expect(rangeStatusFor(row)).toBe("HIGH");
  });

  it("works with only one bound", () => {
    const upperOnly = { lowerNormalRange: "", upperNormalRange: 5 };
    expect(rangeStatusFor(numericRow({ ...upperOnly, resultValue: "6" }))).toBe(
      "HIGH",
    );
    expect(rangeStatusFor(numericRow({ ...upperOnly, resultValue: "4" }))).toBe(
      "NORMAL",
    );
    const lowerOnly = { lowerNormalRange: 5, upperNormalRange: null };
    expect(rangeStatusFor(numericRow({ ...lowerOnly, resultValue: "4" }))).toBe(
      "LOW",
    );
  });

  it("reads an upper bound of 0 under a lower bound as open, as the server sends it", () => {
    const atLeastFive = { lowerNormalRange: 5, upperNormalRange: 0 };
    expect(
      rangeStatusFor(numericRow({ ...atLeastFive, resultValue: "4" })),
    ).toBe("LOW");
    expect(
      rangeStatusFor(numericRow({ ...atLeastFive, resultValue: "50" })),
    ).toBe("NORMAL");
    expect(
      rangeStatusFor(numericRow({ ...atLeastFive, resultValue: ">4" })),
    ).toBeNull();
  });

  it("places a qualified value only when the qualifier settles it", () => {
    expect(rangeStatusFor(numericRow({ resultValue: ">200" }))).toBe("HIGH");
    expect(rangeStatusFor(numericRow({ resultValue: ">5" }))).toBeNull();
    expect(rangeStatusFor(numericRow({ resultValue: "<1" }))).toBe("LOW");
    expect(rangeStatusFor(numericRow({ resultValue: "<5" }))).toBeNull();
  });

  it("reads <= and >= the way the result flag does", () => {
    expect(rangeStatusFor(numericRow({ resultValue: ">=10" }))).toBe("HIGH");
    expect(rangeStatusFor(numericRow({ resultValue: "<=2" }))).toBe("LOW");
    expect(rangeStatusFor(numericRow({ resultValue: "<= 2" }))).toBe("LOW");
    // the value may be the bound itself, which is Normal
    expect(rangeStatusFor(numericRow({ resultValue: ">=7" }))).toBeNull();
    expect(rangeStatusFor(numericRow({ resultValue: "<=3" }))).toBeNull();
  });

  it("reads scientific notation", () => {
    const range = { lowerNormalRange: 100, upperNormalRange: 1000 };
    expect(
      rangeStatusFor(numericRow({ ...range, resultValue: "1.2×10²" })),
    ).toBe("NORMAL");
    expect(rangeStatusFor(numericRow({ ...range, resultValue: "2e3" }))).toBe(
      "HIGH",
    );
    expect(
      rangeStatusFor(numericRow({ ...range, resultValue: "5 x 10^1" })),
    ).toBe("LOW");
    expect(
      rangeStatusFor(numericRow({ ...range, resultValue: ">1.5×10³" })),
    ).toBe("HIGH");
  });

  it("shows nothing for a result that is not numeric", () => {
    expect(rangeStatusFor(numericRow({ resultType: "D" }))).toBeNull();
    expect(rangeStatusFor(numericRow({ resultValue: "Positive" }))).toBeNull();
    expect(rangeStatusFor(numericRow({ resultValue: "" }))).toBeNull();
    expect(rangeStatusFor(numericRow({ resultValue: undefined }))).toBeNull();
  });

  it("shows nothing when the range is missing or unset", () => {
    const noRange = { lowerNormalRange: null, upperNormalRange: undefined };
    expect(rangeStatusFor(numericRow(noRange))).toBeNull();
    const zeroRange = { lowerNormalRange: 0, upperNormalRange: 0 };
    expect(rangeStatusFor(numericRow(zeroRange))).toBeNull();
    const invertedRange = { lowerNormalRange: 9, upperNormalRange: 3 };
    expect(rangeStatusFor(numericRow(invertedRange))).toBeNull();
  });

  it("shows nothing when the server says the range does not apply", () => {
    const row = numericRow({ rangeNotAppliedReason: "NO_AGE" });
    expect(rangeStatusFor(row)).toBeNull();
  });
});

describe("RangeStatusChip", () => {
  const renderChip = (status: "HIGH" | "LOW" | "NORMAL" | null) =>
    render(
      <IntlProvider locale="en" messages={messages}>
        <RangeStatusChip status={status} />
      </IntlProvider>,
    );

  it("names the status in words, not colour alone", () => {
    renderChip("HIGH");
    expect(screen.getByTestId("range-status-HIGH")).toHaveTextContent("High");
  });

  it("renders Low and Normal labels", () => {
    renderChip("LOW");
    expect(screen.getByTestId("range-status-LOW")).toHaveTextContent("Low");
    renderChip("NORMAL");
    expect(screen.getByTestId("range-status-NORMAL")).toHaveTextContent(
      "Normal",
    );
  });

  it("renders nothing without a status", () => {
    const { container } = renderChip(null);
    expect(container).toBeEmptyDOMElement();
  });
});
