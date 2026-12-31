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

  const timeline = (...activities) =>
    render(
      <IntlProvider locale="en" messages={messages}>
        <CaseHistory
          open
          activities={activities.map((activity, index) => ({
            id: `a${index}`,
            ...activity,
            structuredData: JSON.stringify(activity.structuredData),
          }))}
        />
      </IntlProvider>,
    );
  const qmrl = {
    performingLabId: "116",
    performingLabName: "QMRL",
    referenceLabNumber: "QM-1",
  };
  const here = {
    performingLabId: null,
    performingLabName: null,
    referenceLabNumber: null,
  };

  it("says which laboratory performed a culture or an AST run done elsewhere", () => {
    timeline(
      {
        activityType: "CULTURE_INOCULATED",
        structuredData: { cultureId: "c1", data: qmrl },
      },
      {
        activityType: "AST_RUN_CREATED",
        note: "AST run created",
        structuredData: {
          astRunId: "r1",
          ...qmrl,
          referenceLabNumber: null,
        },
      },
      {
        activityType: "AST_RUN_CREATED",
        note: "AST run created",
        structuredData: { astRunId: "r2" },
      },
    );
    expect(
      screen.getByText(
        "Culture Inoculated: Performed at QMRL, lab number QM-1",
      ),
    ).toBeInTheDocument();
    expect(
      screen.getByText("AST Run Created: AST run created · Performed at QMRL"),
    ).toBeInTheDocument();
    expect(
      screen.getByText("AST Run Created: AST run created"),
    ).toBeInTheDocument();
  });

  it("names the laboratory before and after a change of performing laboratory", () => {
    timeline(
      {
        activityType: "PERFORMING_LAB_CHANGED",
        structuredData: {
          isolateId: "i1",
          label: "ISO-1",
          before: here,
          after: qmrl,
        },
      },
      {
        activityType: "PERFORMING_LAB_CHANGED",
        structuredData: {
          cultureId: "c1",
          data: {
            before: qmrl,
            after: {
              performingLabId: "117",
              performingLabName: "Reference",
              referenceLabNumber: null,
            },
          },
        },
      },
    );
    expect(
      screen.getByText(
        "Performing laboratory changed: ISO-1: This laboratory → Performed at QMRL, lab number QM-1",
      ),
    ).toBeInTheDocument();
    expect(
      screen.getByText(
        "Performing laboratory changed: Performed at QMRL, lab number QM-1 → Performed at Reference",
      ),
    ).toBeInTheDocument();
  });
});
