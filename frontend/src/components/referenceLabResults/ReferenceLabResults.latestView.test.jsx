import React from "react";
import { act, fireEvent, render, screen } from "@testing-library/react";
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

const referralsUrl = "/rest/reference-lab-results/referrals";
const outstanding = { id: 1, labNumber: "OUTSTANDING-1" };
const returned = { id: 2, labNumber: "RETURNED-2" };

const renderPage = (view) =>
  render(
    <MemoryRouter
      initialEntries={[`/SampleShipment/reference-lab-results?view=${view}`]}
    >
      <NotificationContext.Provider value={{ addNotification: vi.fn() }}>
        <IntlProvider locale="en" messages={messages}>
          <ReferenceLabResults />
        </IntlProvider>
      </NotificationContext.Provider>
    </MemoryRouter>,
  );

const referralCallbacks = (view) =>
  getFromOpenElisServer.mock.calls
    .filter(([url]) => url === `${referralsUrl}?view=${view}`)
    .map(([, callback]) => callback);

describe("Reference Lab Results referral requests", () => {
  beforeEach(() => {
    putToOpenElisServer.mockReset();
    getFromOpenElisServer.mockReset();
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url === "/rest/reference-lab-results/metrics") {
        callback({ outstanding: 1, returned: 1 });
      } else if (!url.startsWith(`${referralsUrl}?view=`)) {
        callback([]);
      }
    });
  });

  it("keeps Returned rows when an earlier Outstanding request finishes last", () => {
    renderPage("outstanding");
    const returnedChip = screen.getByRole("radio", {
      name: (name) => name.startsWith(messages["referral.chip.returned"]),
    });
    fireEvent.click(returnedChip);

    expect(referralCallbacks("outstanding")).toHaveLength(1);
    expect(referralCallbacks("returned")).toHaveLength(1);
    const [answerOutstanding] = referralCallbacks("outstanding");
    const [answerReturned] = referralCallbacks("returned");
    act(() => answerReturned([returned]));
    expect(screen.getByText(returned.labNumber)).toBeInTheDocument();

    act(() => answerOutstanding([outstanding]));
    expect(returnedChip).toBeChecked();
    expect(screen.queryByText(outstanding.labNumber)).not.toBeInTheDocument();
    expect(screen.getByText(returned.labNumber)).toBeInTheDocument();
  });

  it("refreshes the current view when Accept finishes after navigation", () => {
    renderPage("returned");
    const [answerReturned] = referralCallbacks("returned");
    act(() => answerReturned([returned]));
    fireEvent.click(
      screen.getByRole("button", { name: messages["referral.action.accept"] }),
    );
    expect(putToOpenElisServer).toHaveBeenCalledWith(
      `${referralsUrl}/${returned.id}/accept`,
      null,
      expect.any(Function),
    );
    const [, , acceptSucceeded] = putToOpenElisServer.mock.calls[0];

    fireEvent.click(
      screen.getByRole("radio", { name: messages["referral.chip.history"] }),
    );
    expect(referralCallbacks("history")).toHaveLength(1);
    act(() => acceptSucceeded(204));

    expect(referralCallbacks("history")).toHaveLength(2);
    expect(referralCallbacks("returned")).toHaveLength(1);
    const [answerHistory, answerRefresh] = referralCallbacks("history");
    act(() => answerHistory([]));
    expect(screen.queryByRole("table")).not.toBeInTheDocument();

    act(() => answerRefresh([{ ...returned, outcome: "Reconciled" }]));
    expect(screen.getByText(returned.labNumber)).toBeInTheDocument();
    expect(screen.getByText("Reconciled")).toBeInTheDocument();
  });
});
