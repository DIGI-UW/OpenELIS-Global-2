import React from "react";
import { render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import messages from "../../../../languages/en.json";

/**
 * OGC-1200: a resample rejects the aliquots taken from the sample too, so the
 * dialog says so before the user commits.
 */

vi.mock("../../api/sampleAcceptanceApi", () => ({
  resampleSample: vi.fn(),
}));

vi.mock("../../../layout/Layout", () => ({
  NotificationContext: React.createContext({
    addNotification: vi.fn(),
    setNotificationVisible: vi.fn(),
  }),
}));

vi.mock("../../../common/CustomNotification", () => ({
  NotificationKinds: { success: "success", error: "error" },
}));

import ResampleDialog from "./ResampleDialog";

describe("ResampleDialog", () => {
  test("says the sample's aliquots are rejected with it", () => {
    render(
      <IntlProvider locale="en" messages={messages}>
        <ResampleDialog
          sampleItemId="42"
          labNumber="DEV01260000000003281"
          initialReason="Tube cracked"
          onClose={vi.fn()}
          onSuccess={vi.fn()}
        />
      </IntlProvider>,
    );

    expect(
      screen.getByText(messages["sampleAcceptance.resample.aliquots"], {
        exact: false,
      }),
    ).toBeInTheDocument();
  });
});
