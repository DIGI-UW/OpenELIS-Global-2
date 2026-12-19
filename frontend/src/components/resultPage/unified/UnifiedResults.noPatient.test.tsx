import React from "react";
import { cleanup, render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import messages from "../../../languages/en.json";

const { utilsMock, notify } = vi.hoisted(() => ({
  utilsMock: {
    getFromOpenElisServer: vi.fn(),
    postToOpenElisServerJsonResponse: vi.fn(),
    postToOpenElisServerFormData: vi.fn(),
    deleteFromOpenElisServer: vi.fn(),
  },
  notify: { addNotification: vi.fn(), setNotificationVisible: vi.fn() },
}));

vi.mock("../../utils/Utils", () => utilsMock);

vi.mock("../../layout/Layout", () => ({
  NotificationContext: React.createContext({
    notificationVisible: false,
    ...notify,
  }),
  ConfigurationContext: React.createContext({
    configurationProperties: { allowResultRejection: "false" },
  }),
}));

vi.mock("../../common/CustomNotification", () => ({
  AlertDialog: () => <div />,
  NotificationKinds: { success: "success", error: "error", warning: "warning" },
}));

vi.mock("../../common/PageBreadCrumb", () => ({ default: () => <div /> }));

import UnifiedResults from "./UnifiedResults";
import { chooseLabUnit } from "./chooseLabUnit.test-utils";

/**
 * Results Entry marks a result of an order taken without a patient, with the
 * reason, and says its range was not evaluated when every range of the test
 * depends on a patient (OGC-1239).
 */
const worklistRow = (extra: Record<string, unknown> = {}) => ({
  id: null,
  analysisId: "60",
  accessionNumber: "DEV0126000001",
  testName: "Haemoglobin",
  resultType: "N",
  resultValue: "",
  rawResultValue: "",
  significantDigits: 0,
  analysisStatusId: "4",
  analysisLastupdated: "1700000000000",
  normalRange: "",
  unitsOfMeasure: "g/dL",
  sampleType: "Whole Blood",
  patientName: "",
  patientInfo: "",
  ...extra,
});

const renderPage = (row: Record<string, unknown>) => {
  utilsMock.getFromOpenElisServer.mockImplementation(
    (endPoint: string, callback: (data: unknown) => void) => {
      if (endPoint === "/rest/results-entry/lab-units")
        return callback([
          { id: "165", value: "Hematology", domain: "CLINICAL" },
        ]);
      if (endPoint === "/rest/analysis-status-types")
        return callback([{ id: "4", value: "Not started" }]);
      if (endPoint.startsWith("/rest/LogbookResults"))
        return callback({ testResult: [row] });
      return callback([]);
    },
  );
  render(
    <IntlProvider locale="en" messages={messages}>
      <UnifiedResults />
    </IntlProvider>,
  );
  chooseLabUnit("Hematology");
};

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
});

describe("Results Entry: an order taken without a patient (OGC-1239)", () => {
  it("marks the row with the reason recorded for the order", async () => {
    renderPage(
      worklistRow({
        noPatientReasonCode: "MANUAL",
        noPatientReason: "Unconscious, unidentified",
      }),
    );

    expect(await screen.findByTestId("no-patient-tag")).toHaveTextContent(
      "No patient: Unconscious, unidentified",
    );
  });

  it("marks an EQA panel as one", async () => {
    renderPage(
      worklistRow({
        eqaSample: true,
        eqaPriority: "STANDARD",
        noPatientReasonCode: "EQA",
        noPatientReason: "EQA",
      }),
    );

    expect(await screen.findByTestId("no-patient-tag")).toHaveTextContent(
      "No patient (EQA)",
    );
  });

  it("leaves an ordinary row unmarked", async () => {
    renderPage(worklistRow({ patientName: "Doe, Jane" }));

    expect(await screen.findByText("DEV0126000001")).toBeInTheDocument();
    expect(screen.queryByTestId("no-patient-tag")).not.toBeInTheDocument();
  });

  it("says the range was not evaluated, without units, when every range needs a patient", async () => {
    renderPage(
      worklistRow({
        noPatientReasonCode: "MANUAL",
        noPatientReason: "MANUAL",
        rangeNotAppliedReason: "result.rangeNotApplied.noPatient",
      }),
    );

    const cell = await screen.findByText("Not evaluated: no patient");
    expect(cell).toBeInTheDocument();
    expect(cell.textContent).not.toContain("g/dL");
  });
});
