import React from "react";
import { act, fireEvent, render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import messages from "../../languages/en.json";

const { orderContextValue } = vi.hoisted(() => ({
  orderContextValue: {
    loadOrder: vi.fn(),
    isLoading: false,
  },
}));

vi.mock("./OrderContext", () => ({
  useOrderContext: () => orderContextValue,
}));

import BarcodeScannerBar from "./BarcodeScannerBar";

const renderScanner = (props = {}) =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <BarcodeScannerBar {...props} />
    </IntlProvider>,
  );

const getSearchInput = () =>
  screen.getByRole("searchbox", { name: messages["barcode.scan"] });

describe("BarcodeScannerBar", () => {
  beforeEach(() => {
    orderContextValue.loadOrder = vi.fn();
    orderContextValue.isLoading = false;
  });

  afterEach(() => {
    vi.useRealTimers();
    vi.clearAllMocks();
  });

  it("renders the barcode search input with custom className and no feedback", () => {
    const { container } = renderScanner({ className: "custom-scanner" });

    expect(container.firstChild).toHaveClass(
      "barcode-scanner-bar",
      "custom-scanner",
    );
    const input = getSearchInput();
    expect(input).toBeInTheDocument();
    expect(input).toHaveAttribute(
      "placeholder",
      messages["barcode.scan.placeholder"],
    );
    expect(input).toBeEnabled();
    expect(
      screen.queryByText(messages["barcode.scan.success"]),
    ).not.toBeInTheDocument();
    expect(
      screen.queryByText(messages["barcode.scan.error"]),
    ).not.toBeInTheDocument();
  });

  it("disables the search input while an order is loading", () => {
    orderContextValue.isLoading = true;
    renderScanner();

    expect(getSearchInput()).toBeDisabled();
  });

  it("does not call loadOrder on empty or whitespace-only input", () => {
    renderScanner();
    const input = getSearchInput();

    fireEvent.keyDown(input, { key: "Enter" });
    fireEvent.change(input, { target: { value: "   " } });
    fireEvent.keyDown(input, { key: "Enter" });

    expect(orderContextValue.loadOrder).not.toHaveBeenCalled();
  });

  it("does not call loadOrder on non-Enter keypresses", () => {
    renderScanner();
    const input = getSearchInput();

    fireEvent.change(input, { target: { value: "LAB-123" } });
    fireEvent.keyDown(input, { key: "Escape" });
    fireEvent.keyDown(input, { key: "a" });

    expect(orderContextValue.loadOrder).not.toHaveBeenCalled();
  });

  it("prevents default on Enter, trims input, loads order read-only, shows success, calls onOrderLoaded, and clears input", async () => {
    const loadedOrder = { id: "10", labNumber: "LAB-123" };
    const onOrderLoaded = vi.fn();
    orderContextValue.loadOrder.mockResolvedValueOnce(loadedOrder);

    renderScanner({ onOrderLoaded });
    const input = getSearchInput();

    fireEvent.change(input, { target: { value: "  LAB-123  " } });
    const keyEvent = new KeyboardEvent("keydown", {
      key: "Enter",
      bubbles: true,
      cancelable: true,
    });
    await act(async () => {
      input.dispatchEvent(keyEvent);
    });

    expect(keyEvent.defaultPrevented).toBe(true);
    expect(orderContextValue.loadOrder).toHaveBeenCalledWith("LAB-123", true);
    expect(onOrderLoaded).toHaveBeenCalledWith(loadedOrder, true);
    expect(
      screen.getByText(messages["barcode.scan.success"]),
    ).toBeInTheDocument();
    expect(input).toHaveValue("");
  });

  it("succeeds cleanly when onOrderLoaded is not provided", async () => {
    orderContextValue.loadOrder.mockResolvedValueOnce({
      id: "11",
      labNumber: "LAB-456",
    });

    renderScanner();
    const input = getSearchInput();

    fireEvent.change(input, { target: { value: "LAB-456" } });
    await act(async () => {
      fireEvent.keyDown(input, { key: "Enter" });
    });

    expect(orderContextValue.loadOrder).toHaveBeenCalledWith("LAB-456", true);
    expect(
      screen.getByText(messages["barcode.scan.success"]),
    ).toBeInTheDocument();
    expect(input).toHaveValue("");
  });

  it("shows error feedback and preserves input when loadOrder rejects", async () => {
    const onOrderLoaded = vi.fn();
    orderContextValue.loadOrder.mockRejectedValueOnce(new Error("Not found"));

    renderScanner({ onOrderLoaded });
    const input = getSearchInput();

    fireEvent.change(input, { target: { value: "BAD-999" } });
    await act(async () => {
      fireEvent.keyDown(input, { key: "Enter" });
    });

    expect(orderContextValue.loadOrder).toHaveBeenCalledWith("BAD-999", true);
    expect(onOrderLoaded).not.toHaveBeenCalled();
    expect(
      screen.getByText(messages["barcode.scan.error"]),
    ).toBeInTheDocument();
    expect(input).toHaveValue("BAD-999");
  });

  it("auto-clears feedback after 3 seconds", async () => {
    vi.useFakeTimers();
    orderContextValue.loadOrder.mockResolvedValueOnce({
      id: "12",
      labNumber: "LAB-789",
    });

    renderScanner();
    const input = getSearchInput();

    fireEvent.change(input, { target: { value: "LAB-789" } });
    await act(async () => {
      fireEvent.keyDown(input, { key: "Enter" });
    });

    expect(
      screen.getByText(messages["barcode.scan.success"]),
    ).toBeInTheDocument();

    act(() => {
      vi.advanceTimersByTime(2999);
    });
    expect(
      screen.getByText(messages["barcode.scan.success"]),
    ).toBeInTheDocument();

    act(() => {
      vi.advanceTimersByTime(1);
    });
    expect(
      screen.queryByText(messages["barcode.scan.success"]),
    ).not.toBeInTheDocument();
  });

  it("does not invoke onOrderLoaded if unmounted before loadOrder resolves", async () => {
    let resolveLoad;
    orderContextValue.loadOrder.mockImplementationOnce(
      () =>
        new Promise((resolve) => {
          resolveLoad = resolve;
        }),
    );
    const onOrderLoaded = vi.fn();

    const { unmount } = renderScanner({ onOrderLoaded });
    const input = getSearchInput();

    fireEvent.change(input, { target: { value: "LAB-SLOW" } });
    fireEvent.keyDown(input, { key: "Enter" });
    act(() => {
      unmount();
    });

    await act(async () => {
      resolveLoad({ id: "13", labNumber: "LAB-SLOW" });
    });

    expect(onOrderLoaded).not.toHaveBeenCalled();
  });

  it("auto-clears error feedback after 3 seconds", async () => {
    vi.useFakeTimers();
    orderContextValue.loadOrder.mockRejectedValueOnce(new Error("Not found"));

    renderScanner();
    const input = getSearchInput();

    fireEvent.change(input, { target: { value: "BAD-404" } });
    await act(async () => {
      fireEvent.keyDown(input, { key: "Enter" });
    });

    expect(
      screen.getByText(messages["barcode.scan.error"]),
    ).toBeInTheDocument();

    act(() => {
      vi.advanceTimersByTime(3000);
    });
    expect(
      screen.queryByText(messages["barcode.scan.error"]),
    ).not.toBeInTheDocument();
  });
});
