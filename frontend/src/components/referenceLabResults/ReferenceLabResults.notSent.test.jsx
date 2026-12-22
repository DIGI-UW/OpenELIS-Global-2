/**
 * A referral saved while the FHIR store could not be reached never reached the
 * reference laboratory, so it is listed as not sent rather than as sent and
 * awaiting acceptance, and it can be sent again from its row (OGC-1802).
 */
import React from "react";
import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { MemoryRouter } from "react-router-dom";
import { beforeEach, describe, expect, it, vi } from "vitest";
import messages from "../../languages/en.json";
import {
  getFromOpenElisServer,
  postToOpenElisServerJsonResponse,
} from "../utils/Utils";
import { NotificationContext } from "../layout/Layout";
import ReferenceLabResults from "./ReferenceLabResults";

vi.mock("../utils/Utils", async (importOriginal) => {
  const actual = await importOriginal();
  return {
    ...actual,
    getFromOpenElisServer: vi.fn(),
    postToOpenElisServerJsonResponse: vi.fn(),
  };
});

vi.mock("../shipment/ShipmentNavigation", () => ({ default: () => null }));

const referral = (id, labNumber, notSent) => ({
  id,
  labNumber,
  status: "requested",
  notSent,
  referenceLabId: "3",
  referenceLabName: "Queen Mary Reference Lab",
  tests: ["HIV-1 Viral Load"],
  priority: "ROUTINE",
  sentDate: "2026-12-20T00:00:00",
  daysOutstanding: 0,
});

let referrals;
let addNotification;

const renderPage = () =>
  render(
    <MemoryRouter
      initialEntries={[
        "/SampleShipment/reference-lab-results?view=outstanding",
      ]}
    >
      <NotificationContext.Provider value={{ addNotification }}>
        <IntlProvider locale="en" messages={messages}>
          <ReferenceLabResults />
        </IntlProvider>
      </NotificationContext.Provider>
    </MemoryRouter>,
  );

// The first match is the referral's row; an expanded row repeats the lab number.
const rowOf = (labNumber) => screen.getAllByText(labNumber)[0].closest("tr");

const expand = async (labNumber) => {
  await userEvent.click(
    within(rowOf(labNumber)).getByRole("button", {
      name: messages["label.results.expandRow"],
    }),
  );
};

const referralLoads = () =>
  getFromOpenElisServer.mock.calls.filter(([url]) =>
    url.startsWith("/rest/reference-lab-results/referrals"),
  ).length;

describe("A referral that did not reach the reference laboratory", () => {
  beforeEach(() => {
    referrals = [
      referral("78", "DEV01260000000001738", true),
      referral("51", "DEV01260000000001629", false),
    ];
    addNotification = vi.fn();
    getFromOpenElisServer.mockReset();
    postToOpenElisServerJsonResponse.mockReset();
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url.startsWith("/rest/reference-lab-results/referrals"))
        return callback(referrals);
      if (url === "/rest/reference-lab-results/metrics")
        return callback({ outstanding: referrals.length });
      return callback([]);
    });
  });

  it("is listed as not sent, and a sent one as awaiting acceptance", async () => {
    renderPage();
    await screen.findByText("DEV01260000000001738");

    expect(
      within(rowOf("DEV01260000000001738")).getByText(
        messages["referral.status.notSent"],
      ),
    ).toBeInTheDocument();
    expect(
      within(rowOf("DEV01260000000001738")).queryByText(
        messages["referral.status.requested"],
      ),
    ).not.toBeInTheDocument();
    expect(
      within(rowOf("DEV01260000000001629")).getByText(
        messages["referral.status.requested"],
      ),
    ).toBeInTheDocument();
    expect(
      screen.getByText(messages["referral.banner.notSentTitle"]),
    ).toBeInTheDocument();
  });

  it("can be shown alone, and the filters clear back to every referral", async () => {
    renderPage();
    await screen.findByText("DEV01260000000001738");

    await userEvent.click(
      screen.getByRole("button", {
        name: messages["referral.banner.filterToNotSent"],
      }),
    );

    expect(screen.getByText("DEV01260000000001738")).toBeInTheDocument();
    expect(screen.queryByText("DEV01260000000001629")).not.toBeInTheDocument();

    await userEvent.click(
      screen.getByRole("button", {
        name: messages["referral.action.clearFilters"],
      }),
    );

    expect(screen.getByText("DEV01260000000001629")).toBeInTheDocument();
  });

  it("shows the not sent filter as a ticked box that unticks back to every referral", async () => {
    renderPage();
    await screen.findByText("DEV01260000000001738");
    expect(
      screen.getByLabelText(messages["referral.filter.notSentOnly"]),
    ).not.toBeChecked();

    await userEvent.click(
      screen.getByRole("button", {
        name: messages["referral.banner.filterToNotSent"],
      }),
    );

    const notSentOnly = screen.getByLabelText(
      messages["referral.filter.notSentOnly"],
    );
    expect(notSentOnly).toBeChecked();
    expect(screen.queryByText("DEV01260000000001629")).not.toBeInTheDocument();

    await userEvent.click(notSentOnly);

    expect(notSentOnly).not.toBeChecked();
    expect(screen.getByText("DEV01260000000001629")).toBeInTheDocument();
  });

  it("lets go of the not sent filter once nothing is left unsent", async () => {
    postToOpenElisServerJsonResponse.mockImplementation((url, body, cb) => {
      referrals = [
        referral("78", "DEV01260000000001738", false),
        referral("51", "DEV01260000000001629", false),
      ];
      cb({ sent: true });
    });
    renderPage();
    await screen.findByText("DEV01260000000001738");
    await userEvent.click(
      screen.getByRole("button", {
        name: messages["referral.banner.filterToNotSent"],
      }),
    );
    await expand("DEV01260000000001738");

    await userEvent.click(
      screen.getByRole("button", {
        name: messages["referral.action.sendAgain"],
      }),
    );

    expect(await screen.findByText("DEV01260000000001629")).toBeInTheDocument();
    expect(screen.getAllByText("DEV01260000000001738")[0]).toBeInTheDocument();
    expect(
      screen.queryByText(messages["referral.emptyState"]),
    ).not.toBeInTheDocument();
    expect(
      screen.queryByText(messages["referral.banner.notSentTitle"]),
    ).not.toBeInTheDocument();
    expect(
      screen.queryByLabelText(messages["referral.filter.notSentOnly"]),
    ).not.toBeInTheDocument();
  });

  it("is offered Send again, which a sent referral is not", async () => {
    renderPage();
    await screen.findByText("DEV01260000000001629");

    await expand("DEV01260000000001629");
    expect(
      screen.queryByRole("button", {
        name: messages["referral.action.sendAgain"],
      }),
    ).not.toBeInTheDocument();

    await expand("DEV01260000000001738");
    expect(
      screen.getByText(messages["referral.expand.notSentHint"]),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("button", {
        name: messages["referral.action.sendAgain"],
      }),
    ).toBeInTheDocument();
  });

  it("is sent again, said so, and listed again from the server", async () => {
    postToOpenElisServerJsonResponse.mockImplementation((url, body, cb) => {
      referrals = [referral("78", "DEV01260000000001738", false)];
      cb({ sent: true });
    });
    renderPage();
    await screen.findByText("DEV01260000000001738");
    await expand("DEV01260000000001738");
    const loadsBefore = referralLoads();

    await userEvent.click(
      screen.getByRole("button", {
        name: messages["referral.action.sendAgain"],
      }),
    );

    expect(postToOpenElisServerJsonResponse).toHaveBeenCalledWith(
      "/rest/reference-lab-results/referrals/78/resend",
      null,
      expect.any(Function),
    );
    expect(addNotification).toHaveBeenCalledWith(
      expect.objectContaining({
        kind: "success",
        message: messages["referral.sendAgain.sent"],
      }),
    );
    expect(referralLoads()).toBeGreaterThan(loadsBefore);
    expect(
      within(rowOf("DEV01260000000001738")).getByText(
        messages["referral.status.requested"],
      ),
    ).toBeInTheDocument();
  });

  it("says when the store still cannot be reached and keeps it as not sent", async () => {
    postToOpenElisServerJsonResponse.mockImplementation((url, body, cb) =>
      cb({ sent: false }),
    );
    renderPage();
    await screen.findByText("DEV01260000000001738");
    await expand("DEV01260000000001738");

    await userEvent.click(
      screen.getByRole("button", {
        name: messages["referral.action.sendAgain"],
      }),
    );

    expect(addNotification).toHaveBeenCalledWith(
      expect.objectContaining({
        kind: "error",
        message: messages["referral.sendAgain.stillNotSent"],
      }),
    );
    expect(
      within(rowOf("DEV01260000000001738")).getByText(
        messages["referral.status.notSent"],
      ),
    ).toBeInTheDocument();
  });

  it("says who may send it again when the user may not", async () => {
    postToOpenElisServerJsonResponse.mockImplementation((url, body, cb) =>
      cb({ status: 403, statusCode: 403, error: "Forbidden" }),
    );
    renderPage();
    await screen.findByText("DEV01260000000001738");
    await expand("DEV01260000000001738");

    await userEvent.click(
      screen.getByRole("button", {
        name: messages["referral.action.sendAgain"],
      }),
    );

    expect(addNotification).toHaveBeenCalledWith(
      expect.objectContaining({
        kind: "error",
        message: messages["referral.sendAgain.notAllowed"],
      }),
    );
  });

  it("says when it is no longer waiting to be sent", async () => {
    postToOpenElisServerJsonResponse.mockImplementation((url, body, cb) =>
      cb({ status: 409, statusCode: 409 }),
    );
    renderPage();
    await screen.findByText("DEV01260000000001738");
    await expand("DEV01260000000001738");

    await userEvent.click(
      screen.getByRole("button", {
        name: messages["referral.action.sendAgain"],
      }),
    );

    expect(addNotification).toHaveBeenCalledWith(
      expect.objectContaining({
        kind: "info",
        message: messages["referral.sendAgain.notWaiting"],
      }),
    );
  });
});
