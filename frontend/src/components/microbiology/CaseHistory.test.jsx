import React from "react";
import { render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import messages from "../../languages/en.json";
import CaseHistory from "./CaseHistory";

vi.mock("./MicrobiologyTime", () => ({ useLabTimestamp: () => () => "" }));

describe("CaseHistory", () => {
  it("lists a referral discrepancy with its organism level and graded agents", () => {
    render(
      <IntlProvider locale="en" messages={messages}>
        <CaseHistory
          open
          activities={[
            {
              id: "discrepancy-7",
              activityType: "REFERRAL_DISCREPANCY",
              structuredData: JSON.stringify({
                isolateLabel: "ISO-1",
                organism: "SPECIES",
                agents: [{ agent: "Meropenem", grade: "VERY_MAJOR" }],
              }),
            },
          ]}
        />
      </IntlProvider>,
    );
    expect(
      screen.getByText(
        "Referral discrepancy: ISO-1: Species-level difference, Meropenem (Very major error)",
      ),
    ).toBeInTheDocument();
  });
});
