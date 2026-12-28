/**
 * #5346: switching views while a referral fetch or Accept PUT is in flight
 * must keep the table showing only the selected view's referrals.
 */
import React from "react";
import { act, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { createMemoryHistory } from "history";
import { MemoryRouter, Router } from "react-router-dom";
import { beforeEach, describe, expect, it, vi } from "vitest";
import messages from "../../languages/en.json";
import {
  getFromOpenElisServer,
  putToOpenElisServerJsonResponse,
} from "../utils/Utils";
import { NotificationContext } from "../layout/Layout";
import ReferenceLabResults from "./ReferenceLabResults";

vi.mock("../utils/Utils", async (importOriginal) => {
  const actual = await importOriginal();
  return {
    ...actual,
    getFromOpenElisServer: vi.fn(),
    putToOpenElisServerJsonResponse: vi.fn(),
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

const renderPage = (initialView = "outstanding", addNotification = vi.fn()) =>
  render(
    <MemoryRouter
      initialEntries={[
        `/SampleShipment/reference-lab-results?view=${initialView}`,
      ]}
    >
      <NotificationContext.Provider value={{ addNotification }}>
        <IntlProvider locale="en" messages={messages}>
          <ReferenceLabResults />
        </IntlProvider>
      </NotificationContext.Provider>
    </MemoryRouter>,
  );

describe("ReferenceLabResults view switching race conditions", () => {
  beforeEach(() => {
    getFromOpenElisServer.mockReset();
    putToOpenElisServerJsonResponse.mockReset();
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

    // Returned resolves first, then the stale Outstanding callback is simulated
    // because the real getFromOpenElisServer does not call back after abort;
    // this exercises the request-id guard.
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
    putToOpenElisServerJsonResponse.mockImplementation(
      (_url, _body, callback) => {
        finishAccept = callback;
      },
    );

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
    act(() => finishAccept({}));

    const refreshCalls = referralCalls.slice(callsBeforeAcceptCompletes);
    expect(refreshCalls).toEqual([
      "/rest/reference-lab-results/referrals?view=outstanding",
    ]);
    expect(screen.getByText("DEV-OUT-1")).toBeInTheDocument();
    expect(screen.queryByText("DEV-RET-1")).not.toBeInTheDocument();
  });

  it("stays in loading state when a stale Outstanding response arrives before Returned finishes", async () => {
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

    // Resolve the stale Outstanding callback while Returned is still pending.
    act(() => outstandingReq.callback(OUTSTANDING));
    expect(screen.queryByText("DEV-OUT-1")).not.toBeInTheDocument();
    expect(screen.queryByRole("table")).not.toBeInTheDocument();

    // Now resolve Returned and verify only the Returned row is shown.
    act(() => returnedReq.callback(RETURNED));
    expect(screen.getByText("DEV-RET-1")).toBeInTheDocument();
    expect(screen.queryByText("DEV-OUT-1")).not.toBeInTheDocument();
  });

  it("ignores an older metrics response that arrives after a newer one", async () => {
    const pendingMetricsCallbacks = [];
    let initialMetricsResolved = false;

    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url === "/rest/displayList/REFERRAL_ORGANIZATIONS")
        return callback([]);
      if (url === "/rest/reference-lab-results/metrics") {
        if (!initialMetricsResolved) {
          initialMetricsResolved = true;
          return callback({ outstanding: 1, returned: 1 });
        }
        pendingMetricsCallbacks.push(callback);
        return;
      }
      if (url.startsWith("/rest/reference-lab-results/referrals")) {
        return callback(url.includes("view=returned") ? RETURNED : OUTSTANDING);
      }
      return callback([]);
    });

    const acceptCallbacks = [];
    putToOpenElisServerJsonResponse.mockImplementation(
      (_url, _body, callback) => {
        acceptCallbacks.push(callback);
      },
    );

    renderPage("returned");
    await screen.findByText("DEV-RET-1");

    // Trigger two Accept actions so two metrics refetches are in flight.
    const returnedRow = screen.getByText("DEV-RET-1").closest("tr");
    await userEvent.click(returnedRow.querySelector("button"));
    await userEvent.click(
      screen.getByRole("button", {
        name: messages["referral.action.acceptToAnalysis"],
      }),
    );
    await userEvent.click(
      screen.getByRole("button", {
        name: messages["referral.action.acceptToAnalysis"],
      }),
    );
    expect(acceptCallbacks).toHaveLength(2);

    act(() => {
      acceptCallbacks[0]({});
      acceptCallbacks[1]({});
    });
    expect(pendingMetricsCallbacks).toHaveLength(2);

    const [olderMetricsCallback, newerMetricsCallback] =
      pendingMetricsCallbacks;

    // Resolve the newer metrics response first, then the older one.
    act(() => newerMetricsCallback({ outstanding: 9, returned: 4 }));
    const outstandingTile = screen.getByRole("button", {
      name: new RegExp(messages["referral.metric.outstanding"]),
    });
    const returnedTile = screen.getByRole("button", {
      name: new RegExp(messages["referral.metric.returned"]),
    });
    expect(outstandingTile).toHaveTextContent("9");
    expect(returnedTile).toHaveTextContent("4");

    act(() => olderMetricsCallback({ outstanding: 2, returned: 7 }));
    expect(outstandingTile).toHaveTextContent("9");
    expect(returnedTile).toHaveTextContent("4");
  });

  it("clears rows and shows loading when the view changes via router history", () => {
    const pendingByUrl = {};
    getFromOpenElisServer.mockImplementation((url, callback, signal) => {
      if (url === "/rest/displayList/REFERRAL_ORGANIZATIONS")
        return callback([]);
      if (url === "/rest/reference-lab-results/metrics")
        return callback({ outstanding: 1, returned: 1 });
      pendingByUrl[url] = { callback, signal };
    });

    const history = createMemoryHistory({
      initialEntries: [
        "/SampleShipment/reference-lab-results?view=outstanding",
      ],
    });
    const { container } = render(
      <Router history={history}>
        <NotificationContext.Provider value={{ addNotification: vi.fn() }}>
          <IntlProvider locale="en" messages={messages}>
            <ReferenceLabResults />
          </IntlProvider>
        </NotificationContext.Provider>
      </Router>,
    );

    const outstandingReq =
      pendingByUrl["/rest/reference-lab-results/referrals?view=outstanding"];
    expect(outstandingReq).toBeDefined();

    act(() => outstandingReq.callback(OUTSTANDING));
    expect(screen.getByText("DEV-OUT-1")).toBeInTheDocument();
    expect(screen.getByRole("table")).toBeInTheDocument();

    // Navigate via router history (like browser Back/Forward), not via the chip.
    act(() =>
      history.push("/SampleShipment/reference-lab-results?view=returned"),
    );

    expect(screen.queryByText("DEV-OUT-1")).not.toBeInTheDocument();
    expect(screen.queryByRole("table")).not.toBeInTheDocument();
    expect(container.querySelector(".cds--loading")).toBeInTheDocument();

    const returnedReq =
      pendingByUrl["/rest/reference-lab-results/referrals?view=returned"];
    expect(returnedReq).toBeDefined();

    act(() => returnedReq.callback(RETURNED));
    expect(screen.getByText("DEV-RET-1")).toBeInTheDocument();
    expect(screen.queryByText("DEV-OUT-1")).not.toBeInTheDocument();
    expect(container.querySelector(".cds--loading")).not.toBeInTheDocument();
  });
});

describe("ReferenceLabResults Accept refusal", () => {
  beforeEach(() => {
    getFromOpenElisServer.mockReset();
    putToOpenElisServerJsonResponse.mockReset();
  });

  it("names the reference lab's answer when it matches none of the test's answers", async () => {
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url === "/rest/displayList/REFERRAL_ORGANIZATIONS")
        return callback([]);
      if (url === "/rest/reference-lab-results/metrics")
        return callback({ outstanding: 0, returned: 1 });
      if (url.startsWith("/rest/reference-lab-results/referrals"))
        return callback(url.includes("view=returned") ? RETURNED : []);
      return callback([]);
    });
    putToOpenElisServerJsonResponse.mockImplementation(
      (_url, _body, callback) =>
        callback({
          status: 409,
          unmatchedAnswer: "MTB indeterminate (LA11884-6)",
        }),
    );
    const addNotification = vi.fn();

    renderPage("returned", addNotification);
    const returnedRow = (await screen.findByText("DEV-RET-1")).closest("tr");
    await userEvent.click(returnedRow.querySelector("button"));
    await userEvent.click(
      screen.getByRole("button", {
        name: messages["referral.action.acceptToAnalysis"],
      }),
    );

    expect(addNotification).toHaveBeenCalledWith(
      expect.objectContaining({
        kind: "error",
        message: messages["referral.accept.unmatchedAnswer"].replace(
          '"{answer}"',
          '"MTB indeterminate (LA11884-6)"',
        ),
      }),
    );
  });
});
