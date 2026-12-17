import React from "react";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { describe, expect, it, vi } from "vitest";
import messages from "../../../../languages/en.json";
import { EXTERNAL_ORDER_STATUS } from "../../useExternalOrder";
import ExternalOrderSection from "./ExternalOrderSection";

const HAEMOGLOBIN = {
  kind: "test",
  id: "12",
  name: "Haemoglobin",
  choices: [
    { sampleTypeId: "3", sampleTypeName: "Whole blood" },
    { sampleTypeId: "4", sampleTypeName: "Capillary blood" },
  ],
};

const loadedOrder = (overrides = {}) => ({
  status: EXTERNAL_ORDER_STATUS.LOADED,
  externalOrderId: "ORD-1239",
  awaitingSpecimen: [HAEMOGLOBIN],
  chooseSampleType: vi.fn(),
  ...overrides,
});

const renderSection = (externalOrder, isReadOnly = false) =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <ExternalOrderSection
        externalOrder={externalOrder}
        isReadOnly={isReadOnly}
      />
    </IntlProvider>,
  );

describe("ExternalOrderSection: a test the order sends without a sample type", () => {
  it("offers that test's sample types in the shared searchable select", async () => {
    renderSection(loadedOrder());

    const chooser = screen.getByRole("combobox", {
      name: "Sample type for Haemoglobin",
    });
    await userEvent.click(chooser);

    expect(
      screen.getAllByRole("option").map((option) => option.textContent),
    ).toEqual(["Whole blood", "Capillary blood"]);
  });

  it("adds the test to the sample type the user chooses", async () => {
    const externalOrder = loadedOrder();
    renderSection(externalOrder);

    await userEvent.type(
      screen.getByRole("combobox", { name: "Sample type for Haemoglobin" }),
      "capi",
    );
    await userEvent.click(
      screen.getByRole("option", { name: "Capillary blood" }),
    );

    expect(externalOrder.chooseSampleType).toHaveBeenCalledWith(
      HAEMOGLOBIN,
      "4",
    );
  });

  it("cannot be changed on a read-only step", () => {
    renderSection(loadedOrder(), true);

    expect(
      screen.getByRole("combobox", { name: "Sample type for Haemoglobin" }),
    ).toBeDisabled();
  });

  it("asks nothing when every test of the order has a sample type", () => {
    renderSection(loadedOrder({ awaitingSpecimen: [] }));

    expect(screen.getByTestId("external-order-loaded")).toBeInTheDocument();
    expect(
      screen.queryByTestId("external-order-awaiting"),
    ).not.toBeInTheDocument();
  });
});
