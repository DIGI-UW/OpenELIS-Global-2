import React from "react";
import { render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import messages from "../../../languages/en.json";
import CaseContextEditor from "../CaseContextEditor";

describe("CaseContextEditor: culture purposes", () => {
  test("offers the purposes the laboratory configured, by their labels", () => {
    render(
      <IntlProvider locale="en" messages={messages}>
        <CaseContextEditor
          detail={{
            id: "case-1",
            domain: "CLINICAL",
            canWrite: true,
            culturePurpose: "CONFIRMATORY_TESTING",
            programs: [],
            purposes: [
              {
                code: "CONFIRMATORY_TESTING",
                displayName: "Confirmatory testing",
                displayKey: "microbiology.case.purpose.CONFIRMATORY_TESTING",
              },
              {
                code: "OUTREACH_CLINIC",
                displayName: "Outreach clinic",
                displayKey: null,
              },
            ],
          }}
          service={{}}
          onSaved={() => {}}
        />
      </IntlProvider>,
    );

    const select = screen.getByLabelText("Culture purpose");
    expect(select).toHaveValue("CONFIRMATORY_TESTING");
    expect(
      screen.getByRole("option", { name: "Confirmatory testing" }),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("option", { name: "Outreach clinic" }),
    ).toBeInTheDocument();
  });
});
