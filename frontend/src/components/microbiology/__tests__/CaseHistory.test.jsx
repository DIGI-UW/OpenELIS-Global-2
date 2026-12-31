import React from "react";
import { render, screen } from "@testing-library/react";
import { IntlProvider } from "react-intl";
import CaseHistory from "../CaseHistory";
import messages from "../../../languages/en.json";

it("names a purpose the laboratory added when the culture purpose changes", () => {
  render(
    <IntlProvider locale="en" messages={messages}>
      <CaseHistory
        open
        purposes={[
          {
            code: "DIAGNOSTIC",
            displayKey: "microbiology.case.purpose.DIAGNOSTIC",
          },
          { code: "HOSPITAL_SURVEY", displayName: "Hospital survey" },
        ]}
        activities={[
          {
            id: "a1",
            activityType: "CULTURE_PURPOSE_CHANGED",
            occurredAt: "2026-12-28T10:00:00Z",
            structuredData: JSON.stringify({
              before: "DIAGNOSTIC",
              after: "HOSPITAL_SURVEY",
            }),
          },
        ]}
      />
    </IntlProvider>,
  );

  expect(screen.getByText(/Diagnostic → Hospital survey/)).toBeInTheDocument();
});
