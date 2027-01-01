import React from "react";
import { render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import userEvent from "@testing-library/user-event";
import { IntlProvider } from "react-intl";
import { vi, describe, it, expect } from "vitest";
import messages from "../../languages/en.json";

vi.mock("../nonconform/common/InlineNceForm", () => ({
  default: ({ accessionNumber, onClose }) => (
    <div>
      <span>NCE form for {accessionNumber}</span>
      <button onClick={onClose}>Close form</button>
    </div>
  ),
}));

import OrderNceAction from "./OrderNceAction";

const renderAction = (labNumber) =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <OrderNceAction labNumber={labNumber} />
    </IntlProvider>,
  );

describe("Report NCE on an order step", () => {
  it("is not offered before the order has a lab number", () => {
    renderAction("");

    expect(screen.queryByRole("button", { name: /Report NCE/ })).toBeNull();
  });

  it("opens the form for the order's lab number under the button", async () => {
    renderAction("DEV01270000000000001");
    const button = screen.getByRole("button", { name: /Report NCE/ });
    expect(screen.queryByText(/NCE form for/)).toBeNull();

    await userEvent.click(button);

    const form = screen.getByText("NCE form for DEV01270000000000001");
    expect(
      button.compareDocumentPosition(form) & Node.DOCUMENT_POSITION_FOLLOWING,
    ).toBeTruthy();
  });

  it("closes the form from the form or from the button", async () => {
    renderAction("DEV01270000000000001");
    const button = screen.getByRole("button", { name: /Report NCE/ });

    await userEvent.click(button);
    await userEvent.click(screen.getByRole("button", { name: "Close form" }));
    expect(screen.queryByText(/NCE form for/)).toBeNull();

    await userEvent.click(button);
    await userEvent.click(button);
    expect(screen.queryByText(/NCE form for/)).toBeNull();
  });
});
