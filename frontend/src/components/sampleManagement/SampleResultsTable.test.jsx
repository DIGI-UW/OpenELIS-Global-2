import React from "react";
import { render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import messages from "../../languages/en.json";
import SampleResultsTable from "./SampleResultsTable";

vi.mock("../utils/Utils", () => ({
  postToOpenElisServerFullResponse: vi.fn(),
}));

const item = (id, externalId, childAliquots) => ({
  id,
  externalId,
  sampleType: "Whole blood",
  quantity: 2,
  unitOfMeasure: "mL",
  effectiveRemainingQuantity: 1.5,
  isAliquot: false,
  nestingLevel: 0,
  childAliquots,
  orderedTests: [],
});

function renderTable(sampleItems) {
  return render(
    <IntlProvider locale="en" messages={messages}>
      <SampleResultsTable sampleItems={sampleItems} />
    </IntlProvider>,
  );
}

describe("SampleResultsTable aliquot count", () => {
  it("counts one aliquot in the singular and two in the plural", () => {
    renderTable([
      item("1", "DEV01260000000003264-1", [{ id: "9" }]),
      item("2", "DEV01260000000003264-2", [{ id: "10" }, { id: "11" }]),
    ]);

    expect(screen.getByText("(1 aliquot)")).toBeInTheDocument();
    expect(screen.getByText("(2 aliquots)")).toBeInTheDocument();
    expect(screen.queryByText(/1 aliquots/)).not.toBeInTheDocument();
  });

  it("shows no count on a tube without aliquots", () => {
    renderTable([item("1", "DEV01260000000003264-1", [])]);

    expect(screen.queryByText(/aliquot/)).not.toBeInTheDocument();
  });
});
