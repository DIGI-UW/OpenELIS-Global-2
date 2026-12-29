import React, { useState } from "react";
import { render, screen } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import userEvent from "@testing-library/user-event";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { vi } from "vitest";
import messages from "../../languages/en.json";

const { loadOrder } = vi.hoisted(() => ({
  loadOrder: vi.fn(),
}));

vi.mock("./OrderContext", () => ({
  useOrderContext: () => ({ loadOrder, isLoading: false }),
}));

import BarcodeScannerBar from "./BarcodeScannerBar";

/** The order dashboard: a scanned order opens it, which closes the bar. */
const Dashboard = ({ onOpened }) => {
  const [opened, setOpened] = useState(null);
  if (opened) {
    return <p>Opened {opened}</p>;
  }
  return (
    <BarcodeScannerBar
      onOrderLoaded={(order) => {
        onOpened(order);
        setOpened(order.labNumber);
      }}
    />
  );
};

const renderBar = (props = {}) =>
  render(
    <IntlProvider locale="en" messages={messages}>
      {props.dashboard ? (
        <Dashboard onOpened={props.onOpened} />
      ) : (
        <BarcodeScannerBar onOrderLoaded={props.onOpened} />
      )}
    </IntlProvider>,
  );

const scan = async (labNumber) => {
  await userEvent.type(
    screen.getByPlaceholderText("Scan barcode or enter lab number..."),
    `${labNumber}{enter}`,
  );
};

beforeEach(() => {
  loadOrder.mockReset();
});

describe("scanning a lab number", () => {
  it("opens the order and clears the field for the next scan", async () => {
    loadOrder.mockResolvedValue({ labNumber: "DEV0126000001" });
    const onOpened = vi.fn();
    renderBar({ onOpened });

    await scan("DEV0126000001");

    await waitFor(() =>
      expect(onOpened).toHaveBeenCalledWith(
        { labNumber: "DEV0126000001" },
        true,
      ),
    );
    expect(loadOrder).toHaveBeenCalledWith("DEV0126000001", true);
    expect(
      screen.getByPlaceholderText("Scan barcode or enter lab number..."),
    ).toHaveValue("");
    expect(screen.getByText("Order loaded successfully")).toBeInTheDocument();
  });

  it("clears the field before it opens the order, which closes the bar", async () => {
    loadOrder.mockResolvedValue({ labNumber: "DEV0126000002" });
    const fieldWhenOpened = [];
    renderBar({
      dashboard: true,
      onOpened: () =>
        fieldWhenOpened.push(
          screen.getByPlaceholderText("Scan barcode or enter lab number...")
            .value,
        ),
    });

    await scan("DEV0126000002");

    expect(await screen.findByText("Opened DEV0126000002")).toBeInTheDocument();
    expect(fieldWhenOpened).toEqual([""]);
  });

  it("says the order was not found and keeps the lab number", async () => {
    loadOrder.mockRejectedValue(new Error("not found"));
    const onOpened = vi.fn();
    renderBar({ onOpened });

    await scan("NOPE");

    expect(await screen.findByText("Order not found")).toBeInTheDocument();
    expect(onOpened).not.toHaveBeenCalled();
    expect(
      screen.getByPlaceholderText("Scan barcode or enter lab number..."),
    ).toHaveValue("NOPE");
  });
});
