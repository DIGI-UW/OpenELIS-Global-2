import React from "react";
import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import messages from "../../../languages/en.json";
import { waitFor } from "@testing-library/dom";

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

const { signed } = vi.hoisted(() => ({ signed: vi.fn() }));

vi.mock("../../esignature/ESignatureButton", () => ({
  __esModule: true,
  default: ({ children, onSign, onBeforeSign, disabled }: any) => (
    <button
      type="button"
      data-testid="save-button"
      disabled={disabled}
      onClick={async () => {
        try {
          await onBeforeSign?.();
        } catch {
          return;
        }
        signed();
        onSign({});
      }}
    >
      {children}
    </button>
  ),
  SignatureMeaning: {
    AUTHORED: "AUTHORED",
    MODIFIED: "MODIFIED",
    VALIDATED_AND_RELEASED: "VALIDATED_AND_RELEASED",
    REJECTED: "REJECTED",
  },
}));

vi.mock("../../common/PageBreadCrumb", () => ({ default: () => <div /> }));

import UnifiedResults from "./UnifiedResults";
import { chooseLabUnit } from "./chooseLabUnit.test-utils";

/**
 * OGC-1015 FR-F2 and FR-F3 on the Results page: the Analyzer field reads each
 * instrument's service status from the server, and a test that records its
 * instrument is not saved, nor signed for, without one.
 */
const worklistRow = (extra: Record<string, unknown> = {}) => ({
  id: null,
  analysisId: "60",
  accessionNumber: "DEV0126000001",
  testName: "Glucose",
  resultType: "N",
  resultValue: "",
  rawResultValue: "",
  significantDigits: 0,
  analysisStatusId: "4",
  analysisLastupdated: "1700000000000",
  normalRange: "",
  sampleType: "Serum",
  ...extra,
});

const ANALYZERS = [
  { id: "11", value: "Cobas c311" },
  { id: "12", value: "Balance B2" },
];

const STATUSES = [
  { analyzerId: "11", status: "IN_SERVICE", reasonCount: 0 },
  {
    analyzerId: "12",
    status: "OUT_OF_SERVICE",
    reasonCount: 1,
    firstReason: {
      code: "manual",
      userName: "Ada Bench",
      date: "2027-01-02",
      note: "Drifting weights",
    },
  },
];

const renderPage = (row: Record<string, unknown>) => {
  utilsMock.getFromOpenElisServer.mockImplementation(
    (endPoint: string, callback: any) => {
      if (endPoint === "/rest/results-entry/lab-units")
        return callback([
          { id: "165", value: "Chemistry", domain: "CLINICAL" },
        ]);
      if (endPoint === "/rest/analysis-status-types")
        return callback([{ id: "4", value: "Not started" }]);
      if (endPoint.startsWith("/rest/LogbookResults"))
        return callback({ testResult: [row] });
      if (endPoint === "/rest/displayList/ANALYZER_LIST")
        return callback(ANALYZERS);
      if (endPoint === "/rest/analyzer/service-status")
        return callback(STATUSES);
      return callback([]);
    },
  );
  render(
    <IntlProvider locale="en" messages={messages}>
      <UnifiedResults />
    </IntlProvider>,
  );
  chooseLabUnit("Chemistry");
  fireEvent.click(screen.getByRole("button", { name: "Expand row" }));
};

/**
 * Results Entry opened from a run row: the row of the run's value, with the
 * run's instrument as the row's analyzer.
 */
const renderRunEntry = (
  row: Record<string, unknown>,
  analyzerId: string | null,
) => {
  utilsMock.getFromOpenElisServer.mockImplementation(
    (endPoint: string, callback: any) => {
      if (endPoint.startsWith("/rest/LogbookResults"))
        return callback({ testResult: [row] });
      if (endPoint === "/rest/displayList/ANALYZER_LIST")
        return callback(ANALYZERS);
      if (endPoint === "/rest/analyzer/service-status")
        return callback(STATUSES);
      return callback([]);
    },
  );
  utilsMock.postToOpenElisServerJsonResponse.mockImplementation(
    (_url: string, _body: string, callback: any) =>
      callback({
        analysisLastupdated: "1700000000999",
        resultValue: "5.4",
        analysisStatusId: "7",
      }),
  );
  render(
    <IntlProvider locale="en" messages={messages}>
      <UnifiedResults
        embedded
        accessionNumber="DEV0126000001"
        runEntry={{
          runId: 7,
          runRowId: "55",
          testId: "5",
          componentId: null,
          value: "5.4",
          units: null,
          analyzerId,
          onAccepted: vi.fn(),
        }}
      />
    </IntlProvider>,
  );
};

const analyzerSelect = () =>
  document.querySelector('select[id^="analyzer-"]') as HTMLSelectElement;

const typeAndSave = (value: string) => {
  fireEvent.change(
    document.querySelector('input[id^="unifiedResultValue-"]') as Element,
    { target: { value } },
  );
  fireEvent.click(screen.getAllByTestId("save-button")[0]);
};

const saveCall = () =>
  utilsMock.postToOpenElisServerJsonResponse.mock.calls.find((c: any[]) =>
    String(c[0]).startsWith("/rest/results-entry/analysis/60/result"),
  );

describe("Instrument field on the Results page (OGC-1015)", () => {
  beforeEach(() => {
    cleanup();
    utilsMock.getFromOpenElisServer.mockReset();
    utilsMock.postToOpenElisServerJsonResponse.mockReset();
    notify.addNotification.mockReset();
    signed.mockReset();
    window.localStorage.clear();
  });

  it("names each instrument's service status from the server and warns when the one chosen is out of service", () => {
    renderPage(worklistRow());

    const options = Array.from(analyzerSelect().options).map((o) => o.text);
    expect(options).toContain("Cobas c311 (In service)");
    expect(options).toContain("Balance B2 (Out of service)");

    fireEvent.change(analyzerSelect(), { target: { value: "12" } });
    const warning = screen
      .getByText(messages["analyzer.picker.outOfService"])
      .closest(".cds--inline-notification") as HTMLElement;
    expect(warning).toHaveTextContent(
      "Taken out of service by Ada Bench on 2027-01-02: Drifting weights",
    );
  });

  it("refuses a result with no instrument before anything is signed or sent when the test records its instrument", async () => {
    renderPage(worklistRow({ instrumentRequired: true }));

    typeAndSave("5.4");

    await waitFor(() =>
      expect(notify.addNotification).toHaveBeenCalledWith(
        expect.objectContaining({
          kind: "error",
          message: messages["analyzer.picker.instrumentRequired"],
        }),
      ),
    );
    expect(signed).not.toHaveBeenCalled();
    expect(saveCall()).toBeUndefined();
  });

  it("saves the result with the instrument chosen, even one that is out of service", async () => {
    renderPage(worklistRow({ instrumentRequired: true }));

    fireEvent.change(analyzerSelect(), { target: { value: "12" } });
    typeAndSave("5.4");

    await waitFor(() => expect(saveCall()).toBeDefined());
    expect(JSON.parse(saveCall()[1]).testResult.analyzerId).toBe("12");
    expect(signed).toHaveBeenCalled();
  });

  it("saves a result with no instrument when the test does not record it", async () => {
    renderPage(worklistRow());

    typeAndSave("5.4");

    await waitFor(() => expect(saveCall()).toBeDefined());
    expect(notify.addNotification).not.toHaveBeenCalledWith(
      expect.objectContaining({
        message: messages["analyzer.picker.instrumentRequired"],
      }),
    );
  });

  it("accepts a run's value of a test that records its instrument, because the run names it", async () => {
    renderRunEntry(
      worklistRow({ testId: "5", instrumentRequired: true }),
      "11",
    );

    fireEvent.click(screen.getAllByTestId("save-button")[0]);

    await waitFor(() => expect(saveCall()).toBeDefined());
    const sent = JSON.parse(saveCall()[1]);
    expect(sent.runRowId).toBe("55");
    expect(sent.testResult.analyzerId).toBe("11");
  });

  it("asks for the instrument of a run's value when the run names none and the test records it", async () => {
    renderRunEntry(
      worklistRow({ testId: "5", instrumentRequired: true }),
      null,
    );

    fireEvent.click(screen.getAllByTestId("save-button")[0]);

    await waitFor(() =>
      expect(notify.addNotification).toHaveBeenCalledWith(
        expect.objectContaining({
          message: messages["analyzer.picker.instrumentRequired"],
        }),
      ),
    );
    expect(signed).not.toHaveBeenCalled();
    expect(saveCall()).toBeUndefined();
  });
});
