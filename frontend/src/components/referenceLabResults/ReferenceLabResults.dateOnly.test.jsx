/**
 * A referral date typed at Results Entry has no time of day: the page shows
 * that day as it was typed, with no invented time, while a box hand-off keeps
 * its time.
 */
import React from "react";
import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { MemoryRouter } from "react-router-dom";
import { beforeEach, describe, expect, it, vi } from "vitest";
import messages from "../../languages/en.json";
import { getFromOpenElisServer } from "../utils/Utils";
import { NotificationContext } from "../layout/Layout";
import ReferenceLabResults from "./ReferenceLabResults";

vi.mock("../utils/Utils", async (importOriginal) => {
  const actual = await importOriginal();
  return { ...actual, getFromOpenElisServer: vi.fn() };
});

vi.mock("../shipment/ShipmentNavigation", () => ({ default: () => null }));

const referral = (id, labNumber, sentDate) => ({
  id,
  labNumber,
  status: "requested",
  referenceLabId: "3",
  referenceLabName: "Queen Mary Reference Lab",
  tests: ["HIV-1 Viral Load"],
  priority: "ROUTINE",
  sentDate,
  daysOutstanding: 0,
});

const HANDOFF = "2026-12-18T14:25:00Z";

const renderPage = () =>
  render(
    <MemoryRouter
      initialEntries={[
        "/SampleShipment/reference-lab-results?view=outstanding",
      ]}
    >
      <NotificationContext.Provider value={{ addNotification: vi.fn() }}>
        <IntlProvider locale="en" messages={messages}>
          <ReferenceLabResults />
        </IntlProvider>
      </NotificationContext.Provider>
    </MemoryRouter>,
  );

const rowOf = (labNumber) => screen.getAllByText(labNumber)[0].closest("tr");

const dispatchedShownFor = async (labNumber) => {
  await userEvent.click(
    within(rowOf(labNumber)).getByRole("button", {
      name: messages["label.results.expandRow"],
    }),
  );
  return screen
    .getByText(messages["referral.expand.detail.dispatched"])
    .closest(".reference-lab-results__detail-row")
    .querySelector(".reference-lab-results__detail-value").textContent;
};

describe("Reference Lab Results dates", () => {
  beforeEach(() => {
    getFromOpenElisServer.mockReset();
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url.startsWith("/rest/reference-lab-results/referrals"))
        return callback([
          referral("78", "DEV01260000000001728", "2026-12-20"),
          referral("51", "DEV01260000000001629", HANDOFF),
        ]);
      return callback([]);
    });
  });

  it("lists a referral date on the day it was typed", async () => {
    renderPage();
    await screen.findByText("DEV01260000000001728");

    expect(
      within(rowOf("DEV01260000000001728")).getByText(
        new Date(2026, 11, 20).toLocaleDateString(),
      ),
    ).toBeInTheDocument();
  });

  it("shows a referral date as dispatched on that day, with no time", async () => {
    renderPage();
    await screen.findByText("DEV01260000000001728");

    expect(await dispatchedShownFor("DEV01260000000001728")).toBe(
      new Date(2026, 11, 20).toLocaleDateString(),
    );
  });

  it("keeps the time of a box hand-off", async () => {
    renderPage();
    await screen.findByText("DEV01260000000001629");

    const handoff = new Date(HANDOFF);
    expect(await dispatchedShownFor("DEV01260000000001629")).toBe(
      `${handoff.toLocaleDateString()} ${handoff.toLocaleTimeString([], {
        hour: "2-digit",
        minute: "2-digit",
      })}`,
    );
  });
});
