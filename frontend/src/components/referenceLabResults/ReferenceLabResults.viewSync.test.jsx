/**
 * Issue #5346: Switching views while referrals or an action (such as Accept)
 * are still in flight must keep the table aligned with the currently selected
 * view rather than letting stale responses overwrite it or refresh the old view.
 */
import React from "react";
import { act, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { MemoryRouter } from "react-router-dom";
import { beforeEach, describe, expect, it, vi } from "vitest";
import messages from "../../languages/en.json";
import { NotificationContext } from "../layout/Layout";
import { getFromOpenElisServer, putToOpenElisServer } from "../utils/Utils";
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

const OUTSTANDING_ROW = {
  id: 101,
  labNumber: "OUT-LAB-101",
  referenceLabId: "9000101",
  referenceLabName: "Laboratoire Régional Nord",
  tests: ["Viral Load"],
  priority: "ROUTINE",
  status: "requested",
  sentDate: "2026-11-01T10:00:00",
  daysOutstanding: 3,
};

const RETURNED_ROW = {
  id: 201,
  labNumber: "RET-LAB-201",
  referenceLabId: "9000102",
  referenceLabName: "CAMES MAN",
  tests: ["CD4 Count"],
  resultSummary: "520 cells/uL",
  returnedDate: "2026-11-04T14:30:00",
  requestor: "Dr. Diallo",
};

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

describe("ReferenceLabResults view synchronization (#5346)", () => {
  let pendingReferralCallbacks;

  beforeEach(() => {
    pendingReferralCallbacks = [];
    getFromOpenElisServer.mockReset();
    putToOpenElisServer.mockReset();

    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url === "/rest/displayList/REFERRAL_ORGANIZATIONS") {
        return callback([]);
      }
      if (url === "/rest/reference-lab-results/metrics") {
        return callback({
          outstanding: 1,
          returned: 1,
          reconciledToday: 0,
          rejectedThisWeek: 0,
          referralStuckThresholdDays: 7,
        });
      }
      if (url.startsWith("/rest/reference-lab-results/referrals?view=")) {
        pendingReferralCallbacks.push({ url, callback });
        return undefined;
      }
      return callback([]);
    });
  });

  it("ignores a late Outstanding response after switching to Returned", async () => {
    renderPage("outstanding");
    expect(pendingReferralCallbacks).toHaveLength(1);
    expect(pendingReferralCallbacks[0].url).toBe(
      "/rest/reference-lab-results/referrals?view=outstanding",
    );

    const returnedChip = screen.getByRole("radio", { name: /Returned/i });
    await userEvent.click(returnedChip);

    expect(returnedChip).toHaveAttribute("aria-checked", "true");
    expect(pendingReferralCallbacks).toHaveLength(2);
    expect(pendingReferralCallbacks[1].url).toBe(
      "/rest/reference-lab-results/referrals?view=returned",
    );

    act(() => {
      pendingReferralCallbacks[1].callback([RETURNED_ROW]);
    });

    expect(screen.getByText("RET-LAB-201")).toBeInTheDocument();

    // Stale Outstanding response arrives after Returned has already rendered
    act(() => {
      pendingReferralCallbacks[0].callback([OUTSTANDING_ROW]);
    });

    expect(returnedChip).toHaveAttribute("aria-checked", "true");
    expect(screen.getByText("RET-LAB-201")).toBeInTheDocument();
    expect(screen.queryByText("OUT-LAB-101")).not.toBeInTheDocument();
  });

  it("stays in loading state when a stale Outstanding response arrives before Returned finishes", async () => {
    renderPage("outstanding");
    await userEvent.click(screen.getByRole("radio", { name: /Returned/i }));

    expect(pendingReferralCallbacks).toHaveLength(2);

    // Earlier Outstanding request finishes first while Returned is still in flight
    act(() => {
      pendingReferralCallbacks[0].callback([OUTSTANDING_ROW]);
    });

    expect(screen.queryByText("OUT-LAB-101")).not.toBeInTheDocument();
    expect(screen.queryByRole("table")).not.toBeInTheDocument();

    // Active Returned request now resolves
    act(() => {
      pendingReferralCallbacks[1].callback([RETURNED_ROW]);
    });

    expect(screen.getByRole("table")).toBeInTheDocument();
    expect(screen.getByText("RET-LAB-201")).toBeInTheDocument();
    expect(screen.queryByText("OUT-LAB-101")).not.toBeInTheDocument();
  });

  it("refreshes the currently selected view when Accept completes after switching views", async () => {
    let acceptCallback;
    putToOpenElisServer.mockImplementation((url, _payload, callback) => {
      acceptCallback = { url, callback };
    });

    renderPage("returned");
    expect(pendingReferralCallbacks).toHaveLength(1);

    act(() => {
      pendingReferralCallbacks[0].callback([RETURNED_ROW]);
    });

    const acceptButton = await screen.findByRole("button", {
      name: messages["referral.action.accept"],
    });
    await userEvent.click(acceptButton);

    expect(acceptCallback.url).toBe(
      "/rest/reference-lab-results/referrals/201/accept",
    );

    // Switch to Outstanding before the Accept PUT completes
    const outstandingChip = screen.getByRole("radio", {
      name: /Outstanding/i,
    });
    await userEvent.click(outstandingChip);
    expect(outstandingChip).toHaveAttribute("aria-checked", "true");
    expect(pendingReferralCallbacks).toHaveLength(2);
    expect(pendingReferralCallbacks[1].url).toBe(
      "/rest/reference-lab-results/referrals?view=outstanding",
    );

    act(() => {
      pendingReferralCallbacks[1].callback([OUTSTANDING_ROW]);
    });
    expect(screen.getByText("OUT-LAB-101")).toBeInTheDocument();

    // Accept finishes now — refresh must target the active Outstanding view, not Returned
    act(() => {
      acceptCallback.callback(204);
    });

    expect(pendingReferralCallbacks).toHaveLength(3);
    expect(pendingReferralCallbacks[2].url).toBe(
      "/rest/reference-lab-results/referrals?view=outstanding",
    );

    const updatedOutstandingRow = {
      ...OUTSTANDING_ROW,
      id: 102,
      labNumber: "OUT-LAB-102",
    };
    act(() => {
      pendingReferralCallbacks[2].callback([
        OUTSTANDING_ROW,
        updatedOutstandingRow,
      ]);
    });

    expect(screen.getByText("OUT-LAB-101")).toBeInTheDocument();
    expect(screen.getByText("OUT-LAB-102")).toBeInTheDocument();
    expect(screen.queryByText("RET-LAB-201")).not.toBeInTheDocument();
  });
});
