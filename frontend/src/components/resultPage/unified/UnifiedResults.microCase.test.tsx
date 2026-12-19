import React from "react";
import { cleanup, render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import messages from "../../../languages/en.json";

const { utilsMock } = vi.hoisted(() => ({
  utilsMock: {
    getFromOpenElisServer: vi.fn(),
    postToOpenElisServerJsonResponse: vi.fn(),
    postToOpenElisServerFormData: vi.fn(),
    deleteFromOpenElisServer: vi.fn(),
  },
}));

vi.mock("../../utils/Utils", async (importOriginal) => ({
  ...((await importOriginal()) as object),
  ...utilsMock,
}));

vi.mock("../../layout/Layout", () => ({
  NotificationContext: React.createContext({
    notificationVisible: false,
    setNotificationVisible: vi.fn(),
    addNotification: vi.fn(),
  }),
  ConfigurationContext: React.createContext({
    configurationProperties: { allowResultRejection: "false" },
  }),
}));

vi.mock("../../common/CustomNotification", () => ({
  AlertDialog: () => <div />,
  NotificationKinds: { success: "success", error: "error", warning: "warning" },
}));

vi.mock("../../esignature/ESignatureButton", () => ({
  __esModule: true,
  default: ({ children }: any) => <button type="button">{children}</button>,
  SignatureMeaning: { AUTHORED: "AUTHORED", MODIFIED: "MODIFIED" },
}));

vi.mock("../../common/PageBreadCrumb", () => ({ default: () => <div /> }));

import UnifiedResults from "./UnifiedResults";
import { chooseLabUnit } from "./chooseLabUnit.test-utils";

const row = (
  analysisId: string,
  testName: string,
  resultValue: string,
  microbiologyCaseId?: string,
) => ({
  id: `r-${analysisId}`,
  analysisId,
  accessionNumber: "DEV0126000000000700",
  testName,
  resultType: "N",
  resultValue,
  analysisStatusId: "4",
  analysisLastupdated: "1700000000000",
  normalRange: "",
  sampleType: "Urine",
  microbiologyCaseId,
});

const loadWorklist = (testResult: unknown[]) => {
  utilsMock.getFromOpenElisServer.mockImplementation(
    (endPoint: string, callback: any) => {
      if (endPoint === "/rest/results-entry/lab-units")
        return callback([{ id: "40", value: "Micro", domain: "CLINICAL" }]);
      if (endPoint.startsWith("/rest/LogbookResults"))
        return callback({ testResult });
      if (endPoint.startsWith("/rest/result-runs"))
        return callback({ open: 0, held: 0, runs: [] });
      return callback([]);
    },
  );
  render(
    <IntlProvider locale="en" messages={messages}>
      <UnifiedResults />
    </IntlProvider>,
  );
  chooseLabUnit("Micro");
};

describe("a culture test resulted in its microbiology case", () => {
  beforeEach(() => {
    cleanup();
    utilsMock.getFromOpenElisServer.mockReset();
    window.localStorage.clear();
    window.history.replaceState(null, "", "/Results");
  });

  it("offers no result field and links to the case", () => {
    loadWorklist([
      row("71", "Urine culture", "", "77"),
      row("72", "Glucose", ""),
    ]);

    expect(screen.queryByLabelText("Result for Urine culture")).toBeNull();
    expect(screen.getByLabelText("Result for Glucose")).toBeInTheDocument();
    expect(
      screen.getByRole("link", { name: "Resulted in the microbiology case" }),
    ).toHaveAttribute(
      "href",
      expect.stringMatching(/^\/Microbiology\/cases\/77/),
    );
  });

  it("offers no Edit on a value already saved through Results Entry", () => {
    loadWorklist([
      row("71", "Urine culture", "No growth", "77"),
      row("72", "Glucose", "5.2"),
    ]);

    expect(screen.getAllByRole("button", { name: "Edit" })).toHaveLength(1);
  });
});
