import React from "react";
import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { MemoryRouter } from "react-router-dom";
import { beforeEach, describe, expect, it, vi } from "vitest";
import messages from "../../../languages/en.json";
import { getFromOpenElisServer } from "../../utils/Utils";
import { NotificationContext } from "../../layout/Layout";
import ShipmentReport from "../ShipmentReport";

vi.mock("../../utils/Utils", async (importOriginal) => {
  const actual = await importOriginal();
  return { ...actual, getFromOpenElisServer: vi.fn() };
});

vi.mock("../ShipmentNavigation", () => ({ default: () => null }));

const BOXES = [
  {
    id: 1,
    boxId: "BOX-RECEIVED",
    state: "RECEIVED",
    createdByName: "Sender User",
    receivedByName: "Receiving User",
    sampleCount: 1,
  },
  {
    id: 2,
    boxId: "BOX-RECONCILED",
    state: "RECONCILED",
    createdByName: "Original Sender",
    receivedByName: "Reconciled Receiver",
    sampleCount: 1,
  },
  {
    id: 3,
    boxId: "BOX-SENT",
    state: "SENT",
    createdByName: "Another Sender",
    sampleCount: 1,
  },
];

describe("Shipment report receiving user", () => {
  beforeEach(() => {
    getFromOpenElisServer.mockReset();
    getFromOpenElisServer.mockImplementation((url, callback) =>
      callback(url === "/rest/shipping-box" ? BOXES : []),
    );
  });

  it("shows the receiver instead of the box creator for received boxes", async () => {
    render(
      <MemoryRouter>
        <NotificationContext.Provider value={{ addNotification: vi.fn() }}>
          <IntlProvider locale="en" messages={messages}>
            <ShipmentReport />
          </IntlProvider>
        </NotificationContext.Provider>
      </MemoryRouter>,
    );

    await userEvent.click(
      screen.getByRole("button", {
        name: messages["shipment.report.generate"],
      }),
    );

    const receivedRow = await screen.findByRole("row", {
      name: /BOX-RECEIVED/,
    });
    expect(within(receivedRow).getByText("Sender User")).toBeInTheDocument();
    expect(within(receivedRow).getByText("Receiving User")).toBeInTheDocument();

    const reconciledRow = screen.getByRole("row", {
      name: /BOX-RECONCILED/,
    });
    expect(
      within(reconciledRow).getByText("Reconciled Receiver"),
    ).toBeInTheDocument();

    const sentRow = screen.getByRole("row", { name: /BOX-SENT/ });
    expect(within(sentRow).getByText("Another Sender")).toBeInTheDocument();
    expect(within(sentRow).getAllByRole("cell")[5]).toHaveTextContent("-");
  });
});
