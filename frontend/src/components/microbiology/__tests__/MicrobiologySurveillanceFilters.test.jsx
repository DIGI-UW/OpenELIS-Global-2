import React from "react";
import { fireEvent, render, screen } from "@testing-library/react";
import { IntlProvider } from "react-intl";
import { vi } from "vitest";
import messages from "../../../languages/en.json";
import MicrobiologySurveillanceFilters from "../MicrobiologySurveillanceFilters";

const state = {
  from: "2026-07-01",
  to: "2026-07-31",
  specimen: [],
  organism: [],
  origin: [],
  significance: ["CLINICALLY_SIGNIFICANT"],
};

const showInclusion = (significance) => {
  render(
    <IntlProvider locale="en" messages={messages}>
      <MicrobiologySurveillanceFilters
        state={state}
        filterOptions={{
          specimenTypes: [],
          organisms: [],
          patientOrigins: [],
          significance,
        }}
        onChange={vi.fn()}
        now={new Date(2026, 7, 4)}
      />
    </IntlProvider>,
  );
  fireEvent.click(screen.getByRole("combobox", { name: /Inclusion/ }));
};

it.each([
  [
    "offered by the server",
    [{ id: "CLINICALLY_SIGNIFICANT", label: "CLINICALLY_SIGNIFICANT" }],
  ],
  ["not offered because no isolate is in range", []],
])(
  "names the selected inclusion instead of its code when it is %s",
  (_, significance) => {
    showInclusion(significance);
    expect(screen.getByText("Clinically significant")).toBeInTheDocument();
    expect(document.body).not.toHaveTextContent(/CLINICALLY_SIGNIFICANT/);
  },
);
