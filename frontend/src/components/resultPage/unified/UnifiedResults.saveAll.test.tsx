import React from "react";
import {
  act,
  cleanup,
  fireEvent,
  render,
  screen,
  within,
} from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import "@testing-library/jest-dom";
import userEvent from "@testing-library/user-event";
import { IntlProvider } from "react-intl";
import { Router } from "react-router-dom";
import { createMemoryHistory, MemoryHistory } from "history";
import messages from "../../../languages/en.json";
import UserSessionDetailsContext from "../../../UserSessionDetailsContext";

/**
 * Save all on the unified Results page: one control saves every
 * row changed on the page, each through the checks and the signature its own
 * Save gives it, and the page warns before changed rows are left unsaved.
 *
 * The server layer and the signature endpoints are mocked; the Save all
 * control and its signature ceremony are the real ones.
 */

const { utilsMock, notify, esig, rowButton } = vi.hoisted(() => ({
  rowButton: {
    runsBeforeSign: false,
    signed: 0,
    grants: null as unknown,
    results: [] as unknown[],
  },
  utilsMock: {
    getFromOpenElisServer: vi.fn(),
    postToOpenElisServerJsonResponse: vi.fn(),
    postToOpenElisServerFormData: vi.fn(),
    deleteFromOpenElisServer: vi.fn(),
    fetchFromOpenElisServer: vi.fn(),
  },
  notify: { addNotification: vi.fn(), setNotificationVisible: vi.fn() },
  esig: {
    isEsigEnabled: vi.fn(),
    isUserCertified: vi.fn(),
    getSessionStatus: vi.fn(),
    executeResultSignatures: vi.fn(),
  },
}));

vi.mock("../../utils/Utils", () => utilsMock);

vi.mock("../../layout/Layout", () => ({
  NotificationContext: React.createContext({
    notificationVisible: false,
    ...notify,
  }),
  ConfigurationContext: React.createContext({
    configurationProperties: {
      allowResultRejection: "false",
      ALERT_FOR_INVALID_RESULTS: "false",
      customCriticalMessage: "",
    },
  }),
}));

vi.mock("../../common/CustomNotification", () => ({
  AlertDialog: () => <div />,
  NotificationKinds: { success: "success", error: "error", warning: "warning" },
}));

vi.mock("../../esignature/api", async (importOriginal) => {
  const actual: Record<string, unknown> = await importOriginal();
  return { ...actual, ...esig };
});

/**
 * A row's Save. With runsBeforeSign set it runs the row's checks first, as the
 * real button does, and counts a signature only when they pass.
 */
vi.mock("../../esignature/ESignatureButton", () => ({
  __esModule: true,
  default: ({
    children,
    onSign,
    onBeforeSign,
    results,
    disabled,
  }: {
    children?: React.ReactNode;
    onSign: (signed: unknown) => void;
    onBeforeSign?: () => Promise<void>;
    results?: unknown;
    disabled?: boolean;
  }) => (
    <button
      type="button"
      data-testid="save-button"
      disabled={disabled}
      onClick={async () => {
        if (rowButton.runsBeforeSign) {
          try {
            await onBeforeSign?.();
          } catch {
            return;
          }
          rowButton.signed++;
        }
        rowButton.results.push(results);
        onSign(rowButton.grants ?? {});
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

vi.mock("../../nonconform/common/InlineNceForm", () => ({
  default: ({ onSubmitSuccess }: { onSubmitSuccess: () => void }) => (
    <button type="button" data-testid="nce-filed" onClick={onSubmitSuccess}>
      File NCE
    </button>
  ),
}));

import UnifiedResults, { RunEntry } from "./UnifiedResults";
import { chooseLabUnit } from "./chooseLabUnit.test-utils";
import { clearMethodChoices } from "./methodChoices";

const row = (overrides: Record<string, unknown>) => ({
  id: null,
  resultType: "N",
  resultValue: "",
  rawResultValue: "",
  reportingDecimalPlaces: 0,
  analysisStatusId: "4",
  sampleType: "Serum",
  ...overrides,
});

/** Glucose: critical below 10 or above 90. */
const GLUCOSE = row({
  analysisId: "801",
  testId: "31",
  accessionNumber: "DEV01",
  testName: "Glucose",
  analysisLastupdated: "1700000000001",
  resultLimitId: "77",
  lowerNormalRange: 20,
  upperNormalRange: 80,
  lowerAbnormalRange: 0,
  upperAbnormalRange: 100,
  lowerCritical: 10,
  higherCritical: 90,
});
const GLUCOSE_2 = { ...GLUCOSE, analysisId: "805", accessionNumber: "DEV05" };
const UREA = row({
  analysisId: "802",
  testId: "32",
  accessionNumber: "DEV02",
  testName: "Urea",
  analysisLastupdated: "1700000000002",
});
const CREATININE = row({
  analysisId: "803",
  testId: "33",
  accessionNumber: "DEV03",
  testName: "Creatinine",
  resultValue: "50",
  rawResultValue: "50",
  resultId: "9",
  analysisStatusId: "15",
  analysisLastupdated: "1700000000003",
});
const VL_LOG = row({
  analysisId: "804",
  testId: "34",
  testResultComponentId: "c1",
  accessionNumber: "DEV04",
  testName: "HIV-1 VL log",
  analysisLastupdated: "1700000000004",
});
const VL_CT = row({
  analysisId: "804",
  testId: "34",
  testResultComponentId: "c2",
  accessionNumber: "DEV04",
  testName: "HIV-1 VL Ct",
  analysisLastupdated: "1700000000004",
});

/** A culture resulted in its microbiology case (OGC-1528): read-only here. */
const CULTURE = row({
  analysisId: "806",
  testId: "35",
  accessionNumber: "DEV06",
  testName: "Urine culture",
  resultType: "A",
  analysisLastupdated: "1700000000006",
  microbiologyCaseId: "77",
});

/** An EQA sample whose scheme records the analyst who ran it. */
const EQA = row({
  analysisId: "807",
  testId: "36",
  accessionNumber: "DEV07",
  testName: "HIV rapid",
  analysisLastupdated: "1700000000007",
  eqaPerAnalyst: true,
  eqaSchemeId: "7",
});

const LAB_UNITS = [
  { id: "165", value: "Biochemistry", domain: "CLINICAL" },
  { id: "166", value: "Haematology", domain: "CLINICAL" },
];
const STATUSES = [
  { id: "4", value: "Not started" },
  { id: "15", value: "Accepted by technician" },
];

let history: MemoryHistory;

const renderPage = (
  rows: unknown[] = [GLUCOSE, UREA, CREATININE],
  runEntry?: RunEntry,
) => {
  utilsMock.getFromOpenElisServer.mockImplementation(
    (endPoint: string, callback: (data: unknown) => void) => {
      if (endPoint === "/rest/results-entry/lab-units")
        return callback(LAB_UNITS);
      if (endPoint === "/rest/analysis-status-types") return callback(STATUSES);
      if (endPoint.startsWith("/rest/LogbookResults"))
        return callback({ testResult: rows });
      return callback([]);
    },
  );
  history = createMemoryHistory({
    getUserConfirmation: (message, callback) =>
      callback(window.confirm(message)),
  });
  render(
    <Router history={history}>
      <UserSessionDetailsContext.Provider
        value={{ userSessionDetails: { loginName: "admin", userId: "1" } }}
      >
        <IntlProvider locale="en" messages={messages}>
          {runEntry ? (
            <UnifiedResults
              embedded
              accessionNumber="DEV01"
              runEntry={runEntry}
            />
          ) : (
            <UnifiedResults />
          )}
        </IntlProvider>
      </UserSessionDetailsContext.Provider>
    </Router>,
  );
  if (!runEntry) {
    chooseLabUnit("Biochemistry");
  }
  expect(document.querySelector("tbody tr")).not.toBeNull();
};

const field = (key: string) =>
  document.getElementById(`unifiedResultValue-${key}`) as HTMLInputElement;

const type = (key: string, value: string) =>
  fireEvent.change(field(key), { target: { value } });

const saveAll = () => screen.getByTestId("save-all");

const savesTo = (analysisId: string) =>
  utilsMock.postToOpenElisServerJsonResponse.mock.calls.filter(
    (call: unknown[]) =>
      String(call[0]).startsWith(`/rest/results-entry/analysis/${analysisId}/`),
  );

const payload = (analysisId: string, index = 0) =>
  JSON.parse(savesTo(analysisId)[index][1]);

const answerSaves = (byAnalysis: Record<string, unknown> = {}) =>
  utilsMock.postToOpenElisServerJsonResponse.mockImplementation(
    (url: string, _body: string, callback: (data: unknown) => void) => {
      const analysisId = String(url).split("/")[4];
      return callback(
        byAnalysis[analysisId] ?? {
          resultId: `r${analysisId}`,
          analysisStatusId: "15",
        },
      );
    },
  );

/** Saves answer as answerSaves does; a disposition call gets the given answer. */
const answerSavesAndDisposition = (disposition: unknown) =>
  utilsMock.postToOpenElisServerJsonResponse.mockImplementation(
    (url: string, _body: string, callback: (data: unknown) => void) =>
      callback(
        String(url).startsWith("/rest/sample-management/")
          ? disposition
          : {
              resultId: `r${String(url).split("/")[4]}`,
              analysisStatusId: "15",
            },
      ),
  );

const dispositionCalls = () =>
  utilsMock.postToOpenElisServerJsonResponse.mock.calls
    .map(([url]: [string]) => url)
    .filter((url: string) => url.startsWith("/rest/sample-management/"));

const worklistLoads = () =>
  utilsMock.getFromOpenElisServer.mock.calls.filter(([url]: [string]) =>
    url.startsWith("/rest/LogbookResults"),
  ).length;

const notices = () =>
  notify.addNotification.mock.calls.map(
    ([notification]: unknown[]) =>
      notification as { kind: string; message: string },
  );

const summary = () =>
  notify.addNotification.mock.calls
    .map(([notification]: unknown[]) => notification as { message: string })
    .filter((notification) =>
      String(notification.message).startsWith("Save all:"),
    );

/** Carbon keeps its modal out of the accessibility tree in jsdom. */
const modalButton = (name: string) =>
  screen.getByText(name, { selector: "button" });

describe("OGC-1766: Save all on the unified Results page", () => {
  beforeEach(() => {
    cleanup();
    utilsMock.getFromOpenElisServer.mockReset();
    utilsMock.postToOpenElisServerJsonResponse.mockReset();
    notify.addNotification.mockReset();
    esig.isEsigEnabled.mockReset().mockResolvedValue({ enabled: false });
    esig.isUserCertified.mockReset().mockResolvedValue({ certified: true });
    esig.getSessionStatus
      .mockReset()
      .mockResolvedValue({ sessionActive: true, signingCount: 3 });
    esig.executeResultSignatures.mockReset();
    rowButton.runsBeforeSign = false;
    rowButton.signed = 0;
    rowButton.grants = null;
    rowButton.results = [];
    window.localStorage.clear();
    window.history.replaceState(null, "", "/");
    if (vi.isMockFunction(window.confirm)) {
      vi.mocked(window.confirm).mockRestore();
    }
  });

  it("counts the rows changed and not yet saved, and is disabled at none", () => {
    renderPage();

    expect(saveAll()).toHaveTextContent("Save all (0)");
    expect(saveAll()).toBeDisabled();

    type("801-primary", "50");
    expect(saveAll()).toHaveTextContent("Save all (1)");
    expect(saveAll()).toBeEnabled();

    type("802-primary", "7");
    expect(saveAll()).toHaveTextContent("Save all (2)");
  });

  it("a value typed and cleared again leaves the row with nothing to save", () => {
    renderPage();
    const confirm = vi.spyOn(window, "confirm").mockReturnValue(false);

    type("801-primary", "50");
    expect(saveAll()).toHaveTextContent("Save all (1)");
    expect(screen.getAllByTestId("save-button")).toHaveLength(1);

    type("801-primary", "");
    expect(saveAll()).toHaveTextContent("Save all (0)");
    expect(saveAll()).toBeDisabled();
    expect(screen.queryAllByTestId("save-button")).toHaveLength(0);

    act(() => {
      history.push("/elsewhere");
    });
    expect(confirm).not.toHaveBeenCalled();
    confirm.mockRestore();
  });

  it("a row with something else changed keeps its Save when its value is cleared", () => {
    renderPage();

    type("801-primary", "50");
    fireEvent.click(screen.getAllByRole("button", { name: /Expand row/i })[0]);
    fireEvent.click(screen.getByText("Interpretation"));
    fireEvent.change(screen.getByLabelText("Interpretation (free text)"), {
      target: { value: "Haemolysed sample." },
    });
    type("801-primary", "");

    expect(saveAll()).toHaveTextContent("Save all (1)");
    expect(screen.queryAllByTestId("save-button").length).toBeGreaterThan(0);
  });

  it("a row whose method was set keeps its Save when its value is cleared", () => {
    renderPage();

    type("801-primary", "50");
    fireEvent.click(screen.getAllByRole("button", { name: /Expand row/i })[0]);
    fireEvent.change(
      document.getElementById("method-801-primary") as HTMLSelectElement,
      { target: { value: "" } },
    );
    type("801-primary", "");

    expect(saveAll()).toHaveTextContent("Save all (1)");
  });

  it("saves only the rows changed on this page, each once, and says how many saved", async () => {
    renderPage();
    answerSaves();

    type("801-primary", "50");
    type("802-primary", "7");
    fireEvent.click(saveAll());

    await waitFor(() => expect(summary()).toHaveLength(1));
    expect(savesTo("801")).toHaveLength(1);
    expect(savesTo("802")).toHaveLength(1);
    expect(savesTo("803")).toHaveLength(0);
    expect(payload("801").testResult.resultValue).toBe("50");
    expect(payload("802").testResult.resultValue).toBe("7");
    expect(summary()[0]).toMatchObject({
      message: "Save all: 2 saved, 0 need attention.",
      kind: "success",
    });
    expect(notify.addNotification).toHaveBeenCalledTimes(1);
    expect(saveAll()).toHaveTextContent("Save all (0)");
    expect(saveAll()).toBeDisabled();
  });

  it("leaves a culture resulted in its microbiology case out of Save all", async () => {
    renderPage([GLUCOSE, CULTURE]);
    answerSaves();

    expect(field("806-primary")).toBeNull();
    expect(saveAll()).toHaveTextContent("Save all (0)");
    type("801-primary", "50");
    expect(saveAll()).toHaveTextContent("Save all (1)");
    fireEvent.click(saveAll());

    await waitFor(() => expect(summary()).toHaveLength(1));
    expect(savesTo("801")).toHaveLength(1);
    expect(savesTo("806")).toHaveLength(0);
    expect(summary()[0]).toMatchObject({
      message: "Save all: 1 saved, 0 need attention.",
    });
  });

  it("leaves a row the server refuses unsaved with its message on the row, and saves the rest", async () => {
    renderPage();
    answerSaves({
      "802": { status: 400, message: "Urea needs its required components." },
    });

    type("801-primary", "50");
    type("802-primary", "7");
    fireEvent.click(saveAll());

    await waitFor(() => expect(summary()).toHaveLength(1));
    expect(summary()[0]).toMatchObject({
      message: "Save all: 1 saved, 1 need attention.",
      kind: "warning",
    });
    expect(screen.getByTestId("save-all-issue-802-primary")).toHaveTextContent(
      "Urea needs its required components.",
    );
    expect(screen.queryByTestId("save-all-issue-801-primary")).toBeNull();
    expect(field("802-primary").value).toBe("7");
    expect(saveAll()).toHaveTextContent("Save all (1)");
  });

  it("asks a critical value's question first; a value sent back for correction stays unsaved and the rest save", async () => {
    renderPage();
    answerSaves();

    type("801-primary", "95");
    type("802-primary", "7");
    fireEvent.click(saveAll());

    await waitFor(() =>
      expect(screen.getByTestId("result-alert-item")).toHaveTextContent(
        "Glucose: 95",
      ),
    );
    expect(savesTo("801")).toHaveLength(0);
    expect(savesTo("802")).toHaveLength(0);

    fireEvent.click(modalButton("Correct the value"));

    await waitFor(() => expect(summary()).toHaveLength(1));
    expect(savesTo("801")).toHaveLength(0);
    expect(savesTo("802")).toHaveLength(1);
    expect(screen.getByTestId("save-all-issue-801-primary")).toHaveTextContent(
      "Not saved: correct this value, then save it.",
    );
    expect(summary()[0].message).toBe("Save all: 1 saved, 1 need attention.");
  });

  it("opens the next critical question on Correct, not on Acknowledge, after a value is sent back", async () => {
    renderPage([GLUCOSE, GLUCOSE_2]);
    answerSaves();

    type("801-primary", "95");
    type("805-primary", "5");
    fireEvent.click(saveAll());
    await waitFor(() =>
      expect(screen.getByTestId("result-alert-item")).toHaveTextContent(
        "Glucose: 95",
      ),
    );
    await new Promise((resolve) => setTimeout(resolve, 20));
    expect(document.activeElement).toBe(modalButton("Correct the value"));

    fireEvent.click(modalButton("Correct the value"));
    await waitFor(() =>
      expect(screen.getByTestId("result-alert-item")).toHaveTextContent(
        "Glucose: 5",
      ),
    );
    await new Promise((resolve) => setTimeout(resolve, 20));

    expect(document.activeElement).toBe(modalButton("Correct the value"));
    expect(document.activeElement).not.toBe(field("801-primary"));
  });

  it("a row's own Save still puts the cursor back in the value sent back for correction", async () => {
    renderPage([GLUCOSE]);
    utilsMock.postToOpenElisServerJsonResponse.mockImplementation(
      (_url: string, _body: string, callback: (data: unknown) => void) =>
        callback({
          status: 422,
          code: "ACKNOWLEDGEMENT_REQUIRED",
          acknowledgementRequired: [
            { kind: "CRITICAL", value: "95", testName: "Glucose" },
          ],
        }),
    );

    type("801-primary", "95");
    fireEvent.click(screen.getByTestId("save-button"));
    await waitFor(() =>
      expect(screen.getByTestId("result-alert-item")).toBeInTheDocument(),
    );
    fireEvent.click(modalButton("Correct the value"));
    await new Promise((resolve) => setTimeout(resolve, 20));

    expect(screen.queryByTestId("result-alert-item")).toBeNull();
    expect(document.activeElement).toBe(field("801-primary"));
    expect(savesTo("801")).toHaveLength(1);
  });

  it("saves an acknowledged critical value with its acknowledgement", async () => {
    renderPage();
    answerSaves();

    type("801-primary", "95");
    fireEvent.click(saveAll());
    await waitFor(() =>
      expect(screen.getByTestId("result-alert-item")).toBeInTheDocument(),
    );
    fireEvent.click(modalButton("Acknowledge and save"));

    await waitFor(() => expect(summary()).toHaveLength(1));
    expect(payload("801").testResult.criticalAcknowledged).toBe(true);
    expect(summary()[0].message).toBe("Save all: 1 saved, 0 need attention.");
  });

  it("signs every row in one ceremony and saves each with its own signing grant", async () => {
    esig.isEsigEnabled.mockResolvedValue({ enabled: true });
    esig.executeResultSignatures.mockResolvedValue([
      { analysisId: 801, meaning: "AUTHORED", signingGrant: "grant-801" },
      { analysisId: 803, meaning: "MODIFIED", signingGrant: "grant-803" },
    ]);
    renderPage();
    answerSaves();

    type("801-primary", "50");
    fireEvent.click(screen.getByRole("button", { name: /Edit/i }));
    type("803-primary", "51");
    fireEvent.click(saveAll());

    const listed = await screen.findByTestId("esig-results");
    expect(listed).toHaveTextContent("DEV01 - Glucose: Authored");
    expect(listed).toHaveTextContent("DEV03 - Creatinine: Modified");
    expect(savesTo("801")).toHaveLength(0);

    fireEvent.change(screen.getByLabelText("Password"), {
      target: { value: "adminADMIN!" },
    });
    fireEvent.click(modalButton("Sign"));

    await waitFor(() => expect(summary()).toHaveLength(1));
    expect(esig.executeResultSignatures).toHaveBeenCalledTimes(1);
    expect(esig.executeResultSignatures).toHaveBeenCalledWith({
      username: "admin",
      password: "adminADMIN!",
      results: [
        { analysisId: 801, meaning: "AUTHORED" },
        { analysisId: 803, meaning: "MODIFIED" },
      ],
    });
    expect(payload("801").signingGrant).toBe("grant-801");
    expect(payload("803").signingGrant).toBe("grant-803");
    expect(payload("801")).not.toHaveProperty("signatureId");
  });

  it("saves nothing when the ceremony is cancelled", async () => {
    esig.isEsigEnabled.mockResolvedValue({ enabled: true });
    renderPage();
    answerSaves();

    type("801-primary", "50");
    fireEvent.click(saveAll());
    await screen.findByTestId("esig-results");
    fireEvent.click(modalButton("Cancel"));

    await waitFor(() => expect(saveAll()).toBeEnabled());
    expect(savesTo("801")).toHaveLength(0);
    expect(esig.executeResultSignatures).not.toHaveBeenCalled();
    expect(saveAll()).toHaveTextContent("Save all (1)");
  });

  it("keeps a row whose referral is incomplete out of the ceremony, and signs and saves the rest", async () => {
    esig.isEsigEnabled.mockResolvedValue({ enabled: true });
    esig.executeResultSignatures.mockResolvedValue([
      { analysisId: 802, meaning: "AUTHORED", signingGrant: "grant-802" },
    ]);
    renderPage();
    answerSaves();

    type("801-primary", "50");
    type("802-primary", "7");
    fireEvent.click(screen.getAllByRole("button", { name: /Expand row/i })[0]);
    fireEvent.click(screen.getByText("Refer this test"));
    fireEvent.click(saveAll());

    const listed = await screen.findByTestId("esig-results");
    expect(listed).toHaveTextContent("DEV02 - Urea: Authored");
    expect(listed).not.toHaveTextContent("DEV01");
    fireEvent.change(screen.getByLabelText("Password"), {
      target: { value: "adminADMIN!" },
    });
    fireEvent.click(modalButton("Sign"));

    await waitFor(() => expect(summary()).toHaveLength(1));
    expect(esig.executeResultSignatures).toHaveBeenCalledWith({
      username: "admin",
      password: "adminADMIN!",
      results: [{ analysisId: 802, meaning: "AUTHORED" }],
    });
    expect(savesTo("801")).toHaveLength(0);
    expect(payload("802").signingGrant).toBe("grant-802");
    expect(screen.getByTestId("save-all-issue-801-primary")).toHaveTextContent(
      "Choose the reference laboratory and the referral reason, or discard the referral, before saving this row.",
    );
    expect(summary()[0].message).toBe("Save all: 1 saved, 1 need attention.");
  });

  it("a row's own Save asks for its one result to be signed and sends the grant given for it", async () => {
    rowButton.grants = [
      { analysisId: 801, meaning: "AUTHORED", signingGrant: "grant-row" },
    ];
    renderPage();
    answerSaves();

    type("801-primary", "50");
    fireEvent.click(screen.getAllByTestId("save-button")[0]);

    await waitFor(() => expect(savesTo("801")).toHaveLength(1));
    expect(rowButton.results).toEqual([
      [
        {
          analysisId: 801,
          meaning: "AUTHORED",
          label: "DEV01 - Glucose",
        },
      ],
    ]);
    expect(payload("801").signingGrant).toBe("grant-row");
    expect(payload("801")).not.toHaveProperty("signatureId");
  });

  it("skips a row changed while an earlier row was saving, keeping its change, and says so", async () => {
    renderPage();
    let answerFirst: () => void = () => undefined;
    utilsMock.postToOpenElisServerJsonResponse.mockImplementation(
      (url: string, _body: string, callback: (data: unknown) => void) => {
        const analysisId = String(url).split("/")[4];
        const answer = () =>
          callback({ resultId: `r${analysisId}`, analysisStatusId: "15" });
        if (analysisId === "801") {
          answerFirst = answer;
          return;
        }
        answer();
      },
    );

    type("801-primary", "50");
    type("802-primary", "7");
    fireEvent.click(saveAll());
    await waitFor(() => expect(savesTo("801")).toHaveLength(1));

    type("802-primary", "8");
    act(() => answerFirst());

    await waitFor(() => expect(summary()).toHaveLength(1));
    expect(savesTo("802")).toHaveLength(0);
    expect(field("802-primary").value).toBe("8");
    expect(screen.getByTestId("save-all-issue-802-primary")).toHaveTextContent(
      messages["label.results.saveAll.changed"],
    );
    expect(summary()[0].message).toBe("Save all: 1 saved, 1 need attention.");
  });

  it("skips a row whose interpretation changed while an earlier row was saving, and keeps the new one", async () => {
    renderPage();
    let answerFirst: () => void = () => undefined;
    utilsMock.postToOpenElisServerJsonResponse.mockImplementation(
      (url: string, _body: string, callback: (data: unknown) => void) => {
        const analysisId = String(url).split("/")[4];
        const answer = () =>
          callback({ resultId: `r${analysisId}`, analysisStatusId: "15" });
        if (analysisId === "801") {
          answerFirst = answer;
          return;
        }
        answer();
      },
    );

    type("801-primary", "50");
    type("802-primary", "7");
    fireEvent.click(screen.getAllByRole("button", { name: /Expand row/i })[1]);
    fireEvent.click(screen.getByText("Interpretation"));
    const interpretation = () =>
      screen.getByLabelText("Interpretation (free text)") as HTMLInputElement;
    fireEvent.change(interpretation(), { target: { value: "Before." } });
    fireEvent.click(saveAll());
    await waitFor(() => expect(savesTo("801")).toHaveLength(1));

    fireEvent.change(interpretation(), { target: { value: "After." } });
    act(() => answerFirst());

    await waitFor(() => expect(summary()).toHaveLength(1));
    expect(savesTo("802")).toHaveLength(0);
    expect(interpretation().value).toBe("After.");
    expect(summary()[0].message).toBe("Save all: 1 saved, 1 need attention.");
  });

  it("keeps an interpretation changed while its row's save was on its way", async () => {
    renderPage();
    let answerFirst: () => void = () => undefined;
    utilsMock.postToOpenElisServerJsonResponse.mockImplementation(
      (url: string, _body: string, callback: (data: unknown) => void) => {
        const analysisId = String(url).split("/")[4];
        answerFirst = () =>
          callback({ resultId: `r${analysisId}`, analysisStatusId: "15" });
      },
    );

    type("801-primary", "50");
    fireEvent.click(screen.getAllByRole("button", { name: /Expand row/i })[0]);
    fireEvent.click(screen.getByText("Interpretation"));
    const interpretation = () =>
      screen.getByLabelText("Interpretation (free text)") as HTMLInputElement;
    fireEvent.change(interpretation(), { target: { value: "Before." } });
    fireEvent.click(screen.getAllByTestId("save-button")[0]);
    await waitFor(() => expect(savesTo("801")).toHaveLength(1));
    expect(payload("801").testResult.interpretation).toBe("Before.");

    fireEvent.change(interpretation(), { target: { value: "After." } });
    act(() => answerFirst());

    await waitFor(() =>
      expect(notify.addNotification).toHaveBeenCalledWith(
        expect.objectContaining({ kind: "success" }),
      ),
    );
    expect(interpretation().value).toBe("After.");
  });

  it("keeps offering Save for a row whose interpretation changed while its save was on its way", async () => {
    renderPage();
    const answers: Array<() => void> = [];
    utilsMock.postToOpenElisServerJsonResponse.mockImplementation(
      (url: string, _body: string, callback: (data: unknown) => void) => {
        if (!String(url).startsWith("/rest/results-entry/analysis/")) {
          return;
        }
        const analysisId = String(url).split("/")[4];
        answers.push(() =>
          callback({ resultId: `r${analysisId}`, analysisStatusId: "15" }),
        );
      },
    );

    type("801-primary", "50");
    fireEvent.click(screen.getAllByRole("button", { name: /Expand row/i })[0]);
    fireEvent.click(screen.getByText("Interpretation"));
    const interpretation = () =>
      screen.getByLabelText("Interpretation (free text)") as HTMLInputElement;
    fireEvent.change(interpretation(), { target: { value: "Before." } });
    fireEvent.click(screen.getAllByTestId("save-button")[0]);
    await waitFor(() => expect(savesTo("801")).toHaveLength(1));

    fireEvent.change(interpretation(), { target: { value: "After." } });
    act(() => answers[0]());

    await waitFor(() =>
      expect(notify.addNotification).toHaveBeenCalledWith(
        expect.objectContaining({ kind: "success" }),
      ),
    );
    expect(saveAll()).toHaveTextContent("Save all (1)");
    fireEvent.click(screen.getAllByTestId("save-button")[0]);
    await waitFor(() => expect(savesTo("801")).toHaveLength(2));
    expect(payload("801", 1).testResult.interpretation).toBe("After.");
    expect(payload("801", 1).testResult.resultValue).toBe("50");
  });

  it("keeps a value changed while its row's save was on its way, and offers Save for it", async () => {
    renderPage();
    const answers: Array<() => void> = [];
    utilsMock.postToOpenElisServerJsonResponse.mockImplementation(
      (url: string, _body: string, callback: (data: unknown) => void) => {
        if (!String(url).startsWith("/rest/results-entry/analysis/")) {
          return;
        }
        const analysisId = String(url).split("/")[4];
        answers.push(() =>
          callback({
            resultId: `r${analysisId}`,
            analysisStatusId: "15",
            resultValue: "50.0",
            rawResultValue: "50",
          }),
        );
      },
    );

    type("801-primary", "50");
    fireEvent.click(screen.getAllByTestId("save-button")[0]);
    await waitFor(() => expect(savesTo("801")).toHaveLength(1));

    type("801-primary", "55");
    act(() => answers[0]());

    await waitFor(() =>
      expect(notify.addNotification).toHaveBeenCalledWith(
        expect.objectContaining({ kind: "success" }),
      ),
    );
    expect(field("801-primary").value).toBe("55");
    expect(saveAll()).toHaveTextContent("Save all (1)");
  });

  it("keeps a value changed while its save was on its way when the save's reflex reloads the rows", async () => {
    renderPage();
    const loads = () =>
      utilsMock.getFromOpenElisServer.mock.calls.filter(([url]: [string]) =>
        url.startsWith("/rest/LogbookResults"),
      ).length;
    const answers: Array<() => void> = [];
    utilsMock.postToOpenElisServerJsonResponse.mockImplementation(
      (url: string, _body: string, callback: (data: unknown) => void) => {
        if (!String(url).startsWith("/rest/results-entry/analysis/")) {
          return;
        }
        const analysisId = String(url).split("/")[4];
        answers.push(() =>
          callback({
            resultId: `r${analysisId}`,
            analysisStatusId: "15",
            reflex: ["Urea"],
          }),
        );
      },
    );

    type("801-primary", "50");
    fireEvent.click(screen.getAllByTestId("save-button")[0]);
    await waitFor(() => expect(savesTo("801")).toHaveLength(1));
    const loadedBefore = loads();
    const reloads: Array<() => void> = [];
    const answerLists = utilsMock.getFromOpenElisServer.getMockImplementation();
    utilsMock.getFromOpenElisServer.mockImplementation(
      (endPoint: string, callback: (data: unknown) => void) => {
        if (!endPoint.startsWith("/rest/LogbookResults")) {
          return answerLists(endPoint, callback);
        }
        reloads.push(() =>
          callback({
            testResult: [{ ...GLUCOSE, resultValue: "50" }, UREA, CREATININE],
          }),
        );
      },
    );

    type("801-primary", "55");
    act(() => answers[0]());
    await waitFor(() => expect(loads()).toBe(loadedBefore + 1));
    act(() => reloads[0]());

    expect(field("801-primary").value).toBe("55");
    expect(saveAll()).toHaveTextContent("Save all (1)");
  });

  it("counts the rows not yet sent as needing attention when the page is left mid-run", async () => {
    renderPage();
    let answerFirst: () => void = () => undefined;
    utilsMock.postToOpenElisServerJsonResponse.mockImplementation(
      (url: string, _body: string, callback: (data: unknown) => void) => {
        const analysisId = String(url).split("/")[4];
        const answer = () =>
          callback({ resultId: `r${analysisId}`, analysisStatusId: "15" });
        if (analysisId === "801") {
          answerFirst = answer;
          return;
        }
        answer();
      },
    );

    type("801-primary", "50");
    type("802-primary", "7");
    fireEvent.click(saveAll());
    await waitFor(() => expect(savesTo("801")).toHaveLength(1));

    cleanup();
    answerFirst();

    await waitFor(() => expect(summary()).toHaveLength(1));
    expect(savesTo("802")).toHaveLength(0);
    expect(summary()[0]).toMatchObject({
      message: "Save all: 1 saved, 1 need attention.",
      kind: "warning",
    });
  });

  it("refuses a row's own Save with an incomplete referral before anything is signed", async () => {
    rowButton.runsBeforeSign = true;
    renderPage();
    answerSaves();

    type("801-primary", "50");
    fireEvent.click(screen.getAllByRole("button", { name: /Expand row/i })[0]);
    fireEvent.click(screen.getByText("Refer this test"));
    fireEvent.click(screen.getAllByTestId("save-button")[0]);

    await waitFor(() =>
      expect(notify.addNotification).toHaveBeenCalledWith(
        expect.objectContaining({
          kind: "error",
          message:
            "Choose the reference laboratory and the referral reason, or discard the referral, before saving this row.",
        }),
      ),
    );
    expect(rowButton.signed).toBe(0);
    expect(savesTo("801")).toHaveLength(0);
  });

  it("leaves an EQA result with no analyst unsaved and says why, and saves the rest", async () => {
    renderPage([GLUCOSE, EQA]);
    answerSaves();

    type("801-primary", "50");
    type("807-primary", "12");
    fireEvent.click(saveAll());

    await waitFor(() => expect(summary()).toHaveLength(1));
    expect(savesTo("801")).toHaveLength(1);
    expect(savesTo("807")).toHaveLength(0);
    expect(screen.getByTestId("save-all-issue-807-primary")).toHaveTextContent(
      "This EQA scheme records who ran each sample. Choose an analyst before saving.",
    );
    expect(summary()[0].message).toBe("Save all: 1 saved, 1 need attention.");
    expect(field("807-primary").value).toBe("12");
  });

  it("asks before a new list replaces changed rows, and keeps them when told not to", async () => {
    const confirm = vi.spyOn(window, "confirm").mockReturnValue(false);
    renderPage();
    const loads = () =>
      utilsMock.getFromOpenElisServer.mock.calls.filter(([url]: [string]) =>
        url.startsWith("/rest/LogbookResults"),
      ).length;
    const searchBox = document.getElementById(
      "unifiedResultsSearch",
    ) as HTMLInputElement;
    const labUnit = () =>
      screen.getByRole("combobox", { name: /Lab Unit/i }) as HTMLInputElement;

    fireEvent.click(screen.getByRole("button", { name: "Load results" }));
    expect(confirm).not.toHaveBeenCalled();
    const loaded = loads();

    type("801-primary", "50");
    fireEvent.change(searchBox, { target: { value: "DEV02" } });
    fireEvent.keyDown(searchBox, { key: "Enter" });
    fireEvent.click(screen.getByRole("button", { name: "Load results" }));
    chooseLabUnit("Haematology");

    expect(confirm).toHaveBeenCalledTimes(3);
    expect(confirm).toHaveBeenLastCalledWith(
      "Results you changed on this page are not saved (1). Continue without saving them?",
    );
    expect(loads()).toBe(loaded);
    expect(field("801-primary").value).toBe("50");
    expect(saveAll()).toHaveTextContent("Save all (1)");
    await waitFor(() => expect(labUnit().value).toBe("Biochemistry"));

    confirm.mockReturnValue(true);
    fireEvent.click(screen.getByRole("button", { name: "Load results" }));

    expect(loads()).toBe(loaded + 1);
    expect(field("801-primary").value).toBe("");
    expect(saveAll()).toHaveTextContent("Save all (0)");
    expect(labUnit().value).toBe("Biochemistry");
    confirm.mockRestore();
  });

  it("asks before a stale row's Refresh drops the other rows' changes, not about the stale row itself", () => {
    const confirm = vi.spyOn(window, "confirm").mockReturnValue(false);
    renderPage();
    answerSaves({
      "801": {
        status: 409,
        error: "error.results.staleSave",
        modifiedBy: "ELIS,Open",
        modifiedAt: "2026-08-13 02:11:16",
      },
    });
    const loads = () =>
      utilsMock.getFromOpenElisServer.mock.calls.filter(([url]: [string]) =>
        url.startsWith("/rest/LogbookResults"),
      ).length;

    type("801-primary", "50");
    type("802-primary", "7");
    fireEvent.click(screen.getAllByTestId("save-button")[0]);
    const notice = document.querySelector(
      ".cds--actionable-notification",
    ) as HTMLElement;
    const loaded = loads();
    fireEvent.click(within(notice).getByRole("button", { name: /Refresh/i }));

    expect(confirm).toHaveBeenCalledTimes(1);
    expect(confirm).toHaveBeenCalledWith(
      "Results you changed on this page are not saved (1). Continue without saving them?",
    );
    expect(loads()).toBe(loaded);
    expect(field("802-primary").value).toBe("7");
  });

  it("keeps the other rows' changes when an NCE cancels a test and the rows reload", () => {
    const withItem = { ...GLUCOSE, sampleItemId: "41" };
    renderPage([withItem, UREA]);
    answerSavesAndDisposition({ success: true, analysisId: "801" });

    type("802-primary", "7");
    fireEvent.click(screen.getAllByRole("button", { name: /Expand row/i })[0]);
    fireEvent.click(screen.getByTestId("nce-toggle-801-primary"));
    fireEvent.click(screen.getByTestId("disposition-CANCEL"));
    fireEvent.click(screen.getByTestId("nce-filed"));

    expect(
      utilsMock.postToOpenElisServerJsonResponse.mock.calls
        .map(([url]: [string]) => url)
        .filter((url: string) => url.startsWith("/rest/sample-management/")),
    ).toEqual(["/rest/sample-management/cancel-test"]);
    expect(
      utilsMock.getFromOpenElisServer.mock.calls.filter(([url]: [string]) =>
        url.startsWith("/rest/LogbookResults"),
      ),
    ).toHaveLength(2);
    expect(field("802-primary").value).toBe("7");
    expect(saveAll()).toHaveTextContent("Save all (1)");
  });

  it("orders a retest in one call and reloads the rows", () => {
    renderPage([{ ...GLUCOSE, sampleItemId: "41" }, UREA]);
    answerSavesAndDisposition({ success: true, analysisId: "901" });
    const loaded = worklistLoads();

    fireEvent.click(screen.getAllByRole("button", { name: /Expand row/i })[0]);
    fireEvent.click(screen.getByTestId("nce-toggle-801-primary"));
    fireEvent.click(screen.getByTestId("disposition-RETEST"));
    fireEvent.click(screen.getByTestId("nce-filed"));

    expect(dispositionCalls()).toEqual(["/rest/sample-management/retest-test"]);
    expect(
      JSON.parse(
        utilsMock.postToOpenElisServerJsonResponse.mock.calls.find(
          ([url]: [string]) => url === "/rest/sample-management/retest-test",
        )[1],
      ),
    ).toEqual({ analysisId: "801", sampleItemId: "41" });
    expect(notices()).toContainEqual(
      expect.objectContaining({ kind: "success", message: "Retest ordered." }),
    );
    expect(worklistLoads()).toBe(loaded + 1);
  });

  it("says why a refused retest was not ordered and does not claim it was", () => {
    renderPage([{ ...GLUCOSE, sampleItemId: "41" }, UREA]);
    answerSavesAndDisposition({
      status: 400,
      error: "Invalid State",
      message: "Cannot retest on sample item 41: all volume has been dispensed",
    });
    const loaded = worklistLoads();

    fireEvent.click(screen.getAllByRole("button", { name: /Expand row/i })[0]);
    fireEvent.click(screen.getByTestId("nce-toggle-801-primary"));
    fireEvent.click(screen.getByTestId("disposition-RETEST"));
    fireEvent.click(screen.getByTestId("nce-filed"));

    expect(notices()).toContainEqual({
      kind: "error",
      title: expect.any(String),
      message:
        "The result disposition was not applied. Cannot retest on sample item 41: all volume has been dispensed",
    });
    expect(notices().map((notice) => notice.message)).not.toContain(
      "Retest ordered.",
    );
    expect(worklistLoads()).toBe(loaded);
  });

  it("saves two parts of one analysis in turn, the second under the version the first save returned", async () => {
    renderPage([VL_LOG, VL_CT]);
    answerSaves({
      "804": { analysisLastupdated: "1700000000999", analysisStatusId: "15" },
    });

    type("804-c1", "2.16");
    type("804-c2", "31");
    fireEvent.click(saveAll());

    await waitFor(() => expect(summary()).toHaveLength(1));
    expect(savesTo("804")).toHaveLength(2);
    expect(payload("804", 0).testResult.analysisLastupdated).toBe(
      "1700000000004",
    );
    expect(payload("804", 1).testResult.analysisLastupdated).toBe(
      "1700000000999",
    );
    expect(summary()[0].message).toBe("Save all: 2 saved, 0 need attention.");
  });

  it("warns once on leaving with changed rows unsaved, and not once they are saved", async () => {
    const confirm = vi.spyOn(window, "confirm").mockReturnValue(false);
    renderPage();
    answerSaves();

    type("801-primary", "50");
    act(() => history.push("/elsewhere"));

    expect(confirm).toHaveBeenCalledTimes(1);
    expect(confirm).toHaveBeenCalledWith(
      "Results you changed on this page are not saved (1). Leave without saving them?",
    );
    expect(history.location.pathname).toBe("/");
    const unload = new Event("beforeunload", { cancelable: true });
    window.dispatchEvent(unload);
    expect(unload.defaultPrevented).toBe(true);

    fireEvent.click(saveAll());
    await waitFor(() => expect(summary()).toHaveLength(1));
    confirm.mockClear();
    act(() => history.push("/elsewhere"));

    expect(confirm).not.toHaveBeenCalled();
    expect(history.location.pathname).toBe("/elsewhere");
    const later = new Event("beforeunload", { cancelable: true });
    window.dispatchEvent(later);
    expect(later.defaultPrevented).toBe(false);
    confirm.mockRestore();
  });

  it("reads Accept all in run entry, where leaving loses nothing and does not warn", async () => {
    renderPage([GLUCOSE], {
      runId: 5,
      runRowId: "9",
      testId: "31",
      componentId: null,
      value: "55",
    });

    await waitFor(() => expect(saveAll()).toHaveTextContent("Accept all (1)"));
    const unload = new Event("beforeunload", { cancelable: true });
    window.dispatchEvent(unload);
    expect(unload.defaultPrevented).toBe(false);
  });

  it("a row's Save and Save all wait while a code typed in its note waits for the phrases (OGC-1684)", async () => {
    let arrive: () => void = () => undefined;
    utilsMock.fetchFromOpenElisServer.mockReset().mockImplementation(
      () =>
        new Promise((resolve) => {
          arrive = () =>
            resolve([
              {
                id: "rpt",
                code: ".rpt",
                expansionText: "Repeated and confirmed.",
                category: "RESULT_NOTES",
              },
            ]);
        }),
    );
    renderPage();
    answerSaves();
    const user = userEvent.setup();

    type("801-primary", "50");
    fireEvent.click(screen.getAllByRole("button", { name: /Expand row/i })[0]);
    const note = screen.getByLabelText("Notes");
    await user.click(note);
    await user.type(note, ".rpt ");

    expect(saveAll()).toBeDisabled();
    const saves = screen.getAllByTestId("save-button");
    expect(saves.length).toBeGreaterThan(0);
    saves.forEach((save) => expect(save).toBeDisabled());

    await act(async () => arrive());

    expect(note).toHaveValue("Repeated and confirmed. ");
    expect(saveAll()).toBeEnabled();
    fireEvent.click(screen.getAllByTestId("save-button")[0]);
    await waitFor(() => expect(savesTo("801")).toHaveLength(1));
    expect(payload("801").testResult.note).toBe("Repeated and confirmed.");
  });

  it("a row closed by opening another while its note's code waits still saves the phrase (OGC-1684)", async () => {
    let arrive: () => void = () => undefined;
    utilsMock.fetchFromOpenElisServer.mockReset().mockImplementation(
      () =>
        new Promise((resolve) => {
          arrive = () =>
            resolve([
              {
                id: "rpt",
                code: ".rpt",
                expansionText: "Repeated and confirmed.",
                category: "RESULT_NOTES",
              },
            ]);
        }),
    );
    renderPage();
    answerSaves();
    const user = userEvent.setup();

    type("801-primary", "50");
    fireEvent.click(screen.getAllByRole("button", { name: "Expand row" })[0]);
    const note = screen.getByLabelText("Notes");
    await user.click(note);
    await user.type(note, ".rpt ");
    fireEvent.click(screen.getAllByRole("button", { name: "Expand row" })[0]);
    expect(note).not.toBeInTheDocument();
    expect(saveAll()).toBeDisabled();

    await act(async () => arrive());

    expect(saveAll()).toBeEnabled();
    fireEvent.click(saveAll());
    await waitFor(() => expect(savesTo("801")).toHaveLength(1));
    expect(payload("801").testResult.note).toBe("Repeated and confirmed.");
  });
});

describe("#2891: the test's default method on a saved result", () => {
  /** Glucose links EIA and PCR; PCR is its default. */
  const answerGlucoseMethods = () => {
    const page = utilsMock.getFromOpenElisServer.getMockImplementation()!;
    utilsMock.getFromOpenElisServer.mockImplementation(
      (endPoint: string, callback: (data: unknown) => void) =>
        endPoint === "/rest/methods-for-test/31"
          ? callback({
              methods: [
                { id: "39", value: "EIA" },
                { id: "40", value: "PCR" },
              ],
              defaultMethodId: "40",
            })
          : page(endPoint, callback),
    );
  };

  const method = () =>
    document.getElementById("method-801-primary") as HTMLSelectElement;

  const expandGlucose = () =>
    fireEvent.click(screen.getAllByRole("button", { name: "Expand row" })[0]);

  beforeEach(() => {
    cleanup();
    clearMethodChoices();
    utilsMock.getFromOpenElisServer.mockReset();
    utilsMock.postToOpenElisServerJsonResponse.mockReset();
    notify.addNotification.mockReset();
    esig.isEsigEnabled.mockReset().mockResolvedValue({ enabled: false });
    esig.isUserCertified.mockReset().mockResolvedValue({ certified: true });
    rowButton.runsBeforeSign = false;
    rowButton.grants = null;
    rowButton.results = [];
    window.localStorage.clear();
  });

  it("saves the default the row showed when the user left Method alone", async () => {
    renderPage([{ ...GLUCOSE, testMethod: "" }]);
    answerGlucoseMethods();
    answerSaves();

    expandGlucose();
    await waitFor(() => expect(method()).toHaveValue("40"));
    expect(saveAll()).toHaveTextContent("Save all (0)");
    type("801-primary", "50");
    fireEvent.click(screen.getAllByTestId("save-button")[0]);

    await waitFor(() => expect(savesTo("801")).toHaveLength(1));
    expect(payload("801").testResult.testMethod).toBe("40");
  });

  it("saves no method when the user cleared it, and does not offer the default again", async () => {
    renderPage([{ ...GLUCOSE, testMethod: "" }]);
    answerGlucoseMethods();
    answerSaves();

    expandGlucose();
    await waitFor(() => expect(method()).toHaveValue("40"));
    fireEvent.change(method(), { target: { value: "" } });
    fireEvent.click(screen.getByRole("button", { name: "Collapse row" }));
    expect(method()).toBeNull();
    expandGlucose();
    await waitFor(() => expect(method()).toBeInTheDocument());
    expect(method()).toHaveValue("");
    type("801-primary", "50");
    fireEvent.click(screen.getAllByTestId("save-button")[0]);

    await waitFor(() => expect(savesTo("801")).toHaveLength(1));
    expect(payload("801").testResult.testMethod).toBe("");
  });

  it("saves the method the user picked over the default", async () => {
    renderPage([{ ...GLUCOSE, testMethod: "" }]);
    answerGlucoseMethods();
    answerSaves();

    expandGlucose();
    await waitFor(() => expect(method()).toHaveValue("40"));
    fireEvent.change(method(), { target: { value: "39" } });
    type("801-primary", "50");
    fireEvent.click(screen.getAllByTestId("save-button")[0]);

    await waitFor(() => expect(savesTo("801")).toHaveLength(1));
    expect(payload("801").testResult.testMethod).toBe("39");
  });
});
