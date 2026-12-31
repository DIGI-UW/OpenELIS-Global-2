/**
 * OGC-1200 follow-up (S-08 FR-04): the failed field QC of every lab number on
 * the page is listed, each under its own lab number, and the one
 * acknowledgment the validator gives covers all of them, so the release the
 * server would refuse until then goes through.
 */
import React from "react";
import { vi } from "vitest";
import { fireEvent, render, screen } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import messages from "../../languages/en.json";
import Validation from "./Validation";
import { ConfigurationContext, NotificationContext } from "../layout/Layout";

vi.mock("../utils/Utils", async (importOriginal) => {
  const actual = await importOriginal();
  return {
    ...actual,
    postToOpenElisServer: vi.fn(),
    postToOpenElisServerJsonResponse: vi.fn(),
    getFromOpenElisServer: vi.fn(),
  };
});

vi.mock("../esignature/ESignatureButton", () => ({
  default: ({ children, onBeforeSign, onSign, disabled, meaning }) => (
    <button
      type="button"
      data-meaning={meaning}
      disabled={disabled}
      onClick={() =>
        Promise.resolve(onBeforeSign ? onBeforeSign() : undefined).then(
          () => onSign && onSign(null),
          () => undefined,
        )
      }
    >
      {children}
    </button>
  ),
  SignatureMeaning: {
    VALIDATED_AND_RELEASED: "VALIDATED_AND_RELEASED",
    REVIEWED: "REVIEWED",
  },
}));

vi.mock("../esignature/api", () => ({
  isEsigEnabled: vi.fn(() => Promise.resolve({ enabled: false })),
}));

vi.mock("../common/textMacro/TextMacroService", () => ({
  getTextMacros: vi.fn(() => Promise.resolve([])),
}));

import {
  convertAlphaNumLabNumForDisplay,
  postToOpenElisServerJsonResponse,
} from "../utils/Utils";

const BULK_ON = { AccessionFormat: "", ALLOW_BULK_RELEASE_CLEAR: "true" };

const row = (id, accessionNumber) => ({
  id,
  analysisId: String(300 + id),
  accessionNumber,
  testName: `Lead ${id}(Water)`,
  normalRange: "5 - 20",
  normal: true,
  qcStatus: "PASS",
  result: "10.5",
  resultType: "N",
  nceOpen: false,
  modified: false,
  ackPending: false,
  nonconforming: false,
  critical: false,
  clear: true,
});

const ROWS = [
  row(0, "VAL-QCQ-001"),
  row(1, "VAL-QCQ-002"),
  row(2, "VAL-QCQ-003"),
];

const FAILURES = [
  {
    analysisId: "301",
    accessionNumber: "VAL-QCQ-001",
    qcType: "BLANK",
    testName: "Lead",
    resultValue: "0.8",
    qcEvaluationDetail: "Result = 0.8 (threshold 0.5)",
  },
  {
    analysisId: "321",
    accessionNumber: "VAL-QCQ-003",
    qcType: "DUPLICATE",
    testName: "Lead",
    resultValue: "18.0",
    qcEvaluationDetail: "RPD = 40.0% (limit 20%)",
  },
];

const renderValidation = (results, configurationProperties = BULK_ON) =>
  render(
    <ConfigurationContext.Provider value={{ configurationProperties }}>
      <NotificationContext.Provider
        value={{ setNotificationVisible: vi.fn(), addNotification: vi.fn() }}
      >
        <IntlProvider locale="en" messages={messages}>
          <Validation params="?testSectionId=1" results={results} />
        </IntlProvider>
      </NotificationContext.Provider>
    </ConfigurationContext.Provider>,
  );

const acknowledgmentPosts = () =>
  global.fetch.mock.calls.filter(([url]) =>
    String(url).endsWith("/rest/AccessionValidation/qc-acknowledgment"),
  );

describe("Validation: failed field QC across several lab numbers", () => {
  beforeEach(() => {
    global.fetch = vi.fn(() => Promise.resolve({ ok: true, status: 204 }));
    postToOpenElisServerJsonResponse.mockReset();
    postToOpenElisServerJsonResponse.mockImplementation((url, body, cb) =>
      cb({ released: ["300", "301", "302"], skipped: [] }),
    );
  });

  afterEach(() => {
    delete global.fetch;
  });

  it("lists each failure under its own lab number", () => {
    renderValidation({ resultList: ROWS, qcFailureList: FAILURES });

    const failureRows = screen
      .getAllByRole("row")
      .filter((tr) => /BLANK|DUPLICATE/.test(tr.textContent));
    expect(failureRows.map((tr) => tr.cells[0].textContent)).toEqual([
      "VAL-QCQ-001",
      "VAL-QCQ-003",
    ]);
  });

  it("spells a short lab number in the panel the way the queue does", () => {
    const stored = "26CPHL00008";
    const shown = convertAlphaNumLabNumForDisplay(stored);
    expect(shown).not.toBe(stored);
    renderValidation(
      {
        resultList: [row(0, stored)],
        qcFailureList: [{ ...FAILURES[0], accessionNumber: stored }],
      },
      { ...BULK_ON, AccessionFormat: "ALPHANUM" },
    );

    const failureRow = screen
      .getAllByRole("row")
      .find((tr) => /BLANK/.test(tr.textContent));
    expect(failureRow.cells[0].textContent).toBe(shown);
  });

  it("holds the bulk release until the failures are acknowledged, and says why", () => {
    renderValidation({ resultList: ROWS, qcFailureList: FAILURES });

    fireEvent.click(screen.getByTestId("release-all-clear"));

    expect(
      screen.getByTestId("release-all-clear-sign").querySelector("button"),
    ).toBeDisabled();
    expect(screen.getByTestId("release-all-clear-qc-hint")).toHaveTextContent(
      "Acknowledge the failed QC below before releasing.",
    );
  });

  it("acknowledges every lab number on the page before the bulk release", async () => {
    renderValidation({ resultList: ROWS, qcFailureList: FAILURES });

    fireEvent.click(screen.getByTestId("release-all-clear"));
    fireEvent.click(screen.getByLabelText(/I have reviewed the QC failures/));
    fireEvent.change(screen.getByLabelText("Justification"), {
      target: { value: "Blank and duplicate reviewed with the sampler" },
    });
    const sign = screen
      .getByTestId("release-all-clear-sign")
      .querySelector("button");
    expect(sign).toBeEnabled();
    fireEvent.click(sign);

    await waitFor(() =>
      expect(postToOpenElisServerJsonResponse).toHaveBeenCalledTimes(1),
    );
    expect(acknowledgmentPosts()).toHaveLength(1);
    expect(JSON.parse(acknowledgmentPosts()[0][1].body)).toEqual({
      accessionNumbers: ["VAL-QCQ-001", "VAL-QCQ-003"],
      analysisIds: ["301", "321"],
      justification: "Blank and duplicate reviewed with the sampler",
    });
  });

  it("does not hold a bulk release that leaves out the lab number with failed QC", () => {
    renderValidation({
      resultList: [
        { ...row(0, "VAL-QCQ-001"), clear: false, normal: false },
        row(1, "VAL-QCQ-002"),
      ],
      qcFailureList: [FAILURES[0]],
    });

    fireEvent.click(screen.getByTestId("release-all-clear"));

    expect(
      screen.getByTestId("release-all-clear-sign").querySelector("button"),
    ).toBeEnabled();
    expect(screen.queryByTestId("release-all-clear-qc-hint")).toBeNull();
  });

  it("signs an earlier review level without posting an acknowledgment the validator has not given", async () => {
    postToOpenElisServerJsonResponse.mockImplementation((url, body, cb) =>
      cb({ signed: ["300", "301", "302"], skipped: [] }),
    );
    const earlier = {
      sequentialSignOff: true,
      reviewLevels: 2,
      reviewLevel: 1,
    };
    renderValidation({
      resultList: ROWS.map((r) => ({ ...r, ...earlier })),
      qcFailureList: FAILURES,
    });

    fireEvent.click(screen.getByTestId("sign-all-clear"));
    fireEvent.click(
      screen.getByTestId("release-all-clear-sign").querySelector("button"),
    );

    await waitFor(() =>
      expect(postToOpenElisServerJsonResponse).toHaveBeenCalledTimes(1),
    );
    expect(acknowledgmentPosts()).toHaveLength(0);
  });

  it("starts a fresh acknowledgment when the page shows other failures", () => {
    const { rerender } = renderValidation({
      resultList: ROWS,
      qcFailureList: FAILURES,
    });
    fireEvent.click(screen.getByLabelText(/I have reviewed the QC failures/));
    fireEvent.change(screen.getByLabelText("Justification"), {
      target: { value: "Reviewed" },
    });

    rerender(
      <ConfigurationContext.Provider
        value={{ configurationProperties: BULK_ON }}
      >
        <NotificationContext.Provider
          value={{ setNotificationVisible: vi.fn(), addNotification: vi.fn() }}
        >
          <IntlProvider locale="en" messages={messages}>
            <Validation
              params="?testSectionId=1"
              results={{
                resultList: [row(3, "VAL-QCQ-004")],
                qcFailureList: [
                  {
                    ...FAILURES[0],
                    analysisId: "331",
                    accessionNumber: "VAL-QCQ-004",
                  },
                ],
              }}
            />
          </IntlProvider>
        </NotificationContext.Provider>
      </ConfigurationContext.Provider>,
    );

    expect(
      screen.getByLabelText(/I have reviewed the QC failures/),
    ).not.toBeChecked();
    expect(screen.getByLabelText("Justification")).toHaveValue("");
  });
});
