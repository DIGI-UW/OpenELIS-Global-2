import React from "react";
import { vi } from "vitest";
import { fireEvent, render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import messages from "../../languages/en.json";
import UserSessionDetailsContext from "../../UserSessionDetailsContext";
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

vi.mock("../esignature/api", async (importOriginal) => {
  const actual = await importOriginal();
  return {
    ...actual,
    isEsigEnabled: vi.fn(() => Promise.reject(new Error("network"))),
    isUserCertified: vi.fn(() => Promise.reject(new Error("network"))),
    getSessionStatus: vi.fn(() => Promise.reject(new Error("network"))),
  };
});

import { postToOpenElisServerJsonResponse } from "../utils/Utils";
import { isUserCertified } from "../esignature/api";

const clearRow = {
  id: 0,
  analysisId: "100",
  accessionNumber: "ACC0",
  testName: "Test 0(Serum)",
  normalRange: "10 - 20",
  normal: true,
  qcStatus: "PASS",
  result: "15",
  resultType: "N",
  nceOpen: false,
  modified: false,
  ackPending: false,
  nonconforming: false,
  critical: false,
  clear: true,
};

it("a bulk release whose signatures-enabled check fails releases nothing and opens no signature dialog", async () => {
  render(
    <UserSessionDetailsContext.Provider
      value={{ userSessionDetails: { loginName: "admin", userId: "1" } }}
    >
      <ConfigurationContext.Provider
        value={{
          configurationProperties: {
            AccessionFormat: "",
            ALLOW_BULK_RELEASE_CLEAR: "true",
          },
        }}
      >
        <NotificationContext.Provider
          value={{ setNotificationVisible: vi.fn(), addNotification: vi.fn() }}
        >
          <IntlProvider locale="en" messages={messages}>
            <Validation
              params="?type=order&accessionNumber=ACC0"
              results={{ resultList: [clearRow], qcFailureList: [] }}
            />
          </IntlProvider>
        </NotificationContext.Provider>
      </ConfigurationContext.Provider>
    </UserSessionDetailsContext.Provider>,
  );

  fireEvent.click(screen.getByTestId("release-all-clear"));
  fireEvent.click(
    screen.getByTestId("release-all-clear-sign").querySelector("button"),
  );

  expect(
    await screen.findByText(
      "Could not check whether electronic signatures are required. Try again.",
    ),
  ).toBeInTheDocument();
  await new Promise((resolve) => setTimeout(resolve, 100));
  expect(isUserCertified).not.toHaveBeenCalled();
  expect(postToOpenElisServerJsonResponse).not.toHaveBeenCalledWith(
    "/rest/AccessionValidation/release-clear",
    expect.anything(),
    expect.anything(),
  );
});
