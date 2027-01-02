import React from "react";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { MemoryRouter } from "react-router-dom";
import { describe, expect, it, vi } from "vitest";
import messages from "../../../languages/en.json";
import { getFromOpenElisServer } from "../../utils/Utils";
import { ConfigurationContext, NotificationContext } from "../../layout/Layout";
import ShipmentReport from "../ShipmentReport";

vi.mock("../../utils/Utils", async (importOriginal) => {
  const actual = await importOriginal();
  return { ...actual, getFromOpenElisServer: vi.fn() };
});

vi.mock("../ShipmentNavigation", () => ({ default: () => null }));

const STATES = [
  ["IN_TRANSIT", "shipment.state.inTransit"],
  ["PARTIALLY_RECEIVED", "shipment.state.partiallyReceived"],
  ["CANCELLED", "shipment.state.cancelled"],
  ["LOST_IN_TRANSIT", "shipment.state.lostInTransit"],
];

const renderReport = () =>
  render(
    <MemoryRouter>
      <ConfigurationContext.Provider
        value={{ configurationProperties: { DEFAULT_DATE_LOCALE: "fr-FR" } }}
      >
        <NotificationContext.Provider value={{ addNotification: vi.fn() }}>
          <IntlProvider locale="en" messages={messages}>
            <ShipmentReport />
          </IntlProvider>
        </NotificationContext.Provider>
      </ConfigurationContext.Provider>
    </MemoryRouter>,
  );

describe("Shipment report box status", () => {
  it.each(STATES)("shows the label for %s", async (state, messageId) => {
    getFromOpenElisServer.mockImplementation((url, callback) =>
      callback(
        url === "/rest/shipping-box"
          ? [{ id: 1, boxId: "BOX-1", state, sampleCount: 1 }]
          : [],
      ),
    );
    renderReport();

    await userEvent.click(
      screen.getByRole("button", {
        name: messages["shipment.report.generate"],
      }),
    );

    expect(await screen.findByText(messages[messageId])).toBeInTheDocument();
    expect(
      screen.queryByText(messages["shipment.state.draft"]),
    ).not.toBeInTheDocument();
  });
});
