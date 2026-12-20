/**
 * #5346: switching views while a referral fetch or Accept PUT is in flight
 * must keep the table showing only the selected view's referrals.
 */
import React from "react";
import { act, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { MemoryRouter } from "react-router-dom";
import { beforeEach, describe, expect, it, vi } from "vitest";
import messages from "../../languages/en.json";
import { getFromOpenElisServer, putToOpenElisServer } from "../utils/Utils";
import { NotificationContext } from "../layout/Layout";
import ReferenceLabResults from "./ReferenceLabResults";

vi.mock("../utils/Utils", async (importOriginal) => {
  const actual = await importOriginal();
  return {
    ...actual,
    getFromOpenElisServer: vi.fn(),
    putToOpenElisServer: vi.fn(),
  };
});

vi.mock("../shipment/ShipmentNavigation", () => ({ default: () => null }));

const OUTSTANDING = [
  {
    id: 1,
    labNumber: "DEV-OUT-1",
    referenceLabId: "9000101",
    referenceLabName: "Lab Nord",
    testName: "CBC",
    priority: "ROUTINE",
    sentDate: "2026-11-01T10:00:00",
    daysOutstanding: 3,
  },
];

const RETURNED = [
  {
    id: 2,
    labNumber: "DEV-RET-1",
    referenceLabId: "9000101",
    referenceLabName: "Lab Nord",
    testName: "HIV",
    priority: "ROUTINE",
    sentDate: "2026-11-01T10:00:00",
    returnedDate: "2026-11-02T10:00:00",
    results: [],
  },
];

const renderPage = (initialView = "outstanding") =>
  render(
    <MemoryRouter
      initialEntries={[
        `/SampleShipment/reference-lab-results?view=${initialView}`,
      ]}
    >
      <NotificationContext.Provider value={{ addNotification: vi.fn() }}>
        <IntlProvider locale="en" messages={messages}>
          <ReferenceLabResults />
        </IntlProvider>
      </NotificationContext.Provider>
    </MemoryRouter>,
  );

describe("ReferenceLabResults view switching race conditions", () => {
  beforeEach(() => {
    getFromOpenElisServer.mockReset();
    putToOpenElisServer.mockReset();
  });

  it("ignores a stale Outstanding response that arrives after switching to Returned", async () => {
    const pendingByUrl = {};
    getFromOpenElisServer.mockImplementation((url, callback, signal) => {
      if (url === "/rest/displayList/REFERRAL_ORGANIZATIONS")
        return callback([]);
      if (url === "/rest/reference-lab-results/metrics")
        return callback({ outstanding: 1, returned: 1 });
      pendingByUrl[url] = { callback, signal };
    });

    renderPage("outstanding");
    const outstandingReq =
      pendingByUrl["/rest/reference-lab-results/referrals?view=outstanding"];
    expect(outstandingReq).toBeDefined();

    await userEvent.click(
      screen.getByRole("radio", {
        name: new RegExp(messages["referral.chip.returned"]),
      }),
    );

    const returnedReq =
      pendingByUrl["/rest/reference-lab-results/referrals?view=returned"];
    expect(returnedReq).toBeDefined();
    expect(outstandingReq.signal.aborted).toBe(true);

    // Returned resolves first, then the stale Outstanding response arrives late
    // (simulating a transport/mock that still invokes the callback after abort).
    act(() => returnedReq.callback(RETURNED));
    expect(screen.getByText("DEV-RET-1")).toBeInTheDocument();

    act(() => outstandingReq.callback(OUTSTANDING));
    expect(screen.getByText("DEV-RET-1")).toBeInTheDocument();
    expect(screen.queryByText("DEV-OUT-1")).not.toBeInTheDocument();
  });

  it("refreshes the current view when Accept finishes after switching views", async () => {
    const referralCalls = [];
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url === "/rest/displayList/REFERRAL_ORGANIZATIONS")
        return callback([]);
      if (url === "/rest/reference-lab-results/metrics")
        return callback({ outstanding: 1, returned: 1 });
      if (url.startsWith("/rest/reference-lab-results/referrals")) {
        referralCalls.push(url);
        return callback(url.includes("view=returned") ? RETURNED : OUTSTANDING);
      }
      return callback([]);
    });

    let finishAccept;
    putToOpenElisServer.mockImplementation((_url, _body, callback) => {
      finishAccept = callback;
    });

    renderPage("returned");
    await screen.findByText("DEV-RET-1");

    // Expand the Returned row and click Accept.
    const returnedRow = screen.getByText("DEV-RET-1").closest("tr");
    await userEvent.click(returnedRow.querySelector("button"));
    await userEvent.click(
      screen.getByRole("button", {
        name: messages["referral.action.acceptToAnalysis"],
      }),
    );
    expect(finishAccept).toBeTypeOf("function");

    // Switch to Outstanding before the Accept PUT finishes.
    await userEvent.click(
      screen.getByRole("radio", {
        name: new RegExp(messages["referral.chip.outstanding"]),
      }),
    );
    await screen.findByText("DEV-OUT-1");

    const callsBeforeAcceptCompletes = referralCalls.length;
    act(() => finishAccept(204));

    const refreshCalls = referralCalls.slice(callsBeforeAcceptCompletes);
    expect(refreshCalls).toEqual([
      "/rest/reference-lab-results/referrals?view=outstanding",
    ]);
    expect(screen.getByText("DEV-OUT-1")).toBeInTheDocument();
    expect(screen.queryByText("DEV-RET-1")).not.toBeInTheDocument();
  });
});
