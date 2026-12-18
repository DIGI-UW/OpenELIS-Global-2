import React from "react";
import { act, fireEvent, render, screen } from "@testing-library/react";
import { IntlProvider } from "react-intl";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import messages from "../../../languages/en.json";

vi.mock("../../utils/Utils", () => ({
  getFromOpenElisServer: vi.fn(),
  postToOpenElisServerJsonResponse: vi.fn(),
}));

// eslint-disable-next-line import/first
import { getFromOpenElisServer } from "../../utils/Utils";
const getMock = getFromOpenElisServer as ReturnType<typeof vi.fn>;

import { ConfigurationContext } from "../../layout/contexts";
import ReagentFallbackPicker, {
  MAX_REAGENT_ENTRIES,
  type ReagentUsageEntryDraft,
} from "./ReagentFallbackPicker";

const wrap = (node: React.ReactElement) =>
  render(
    <IntlProvider locale="en" messages={messages}>
      {node}
    </IntlProvider>,
  );

describe("ReagentFallbackPicker (#3530)", () => {
  beforeEach(() => {
    vi.useFakeTimers();
    getMock.mockReset();
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  it("debounces search 250ms and resolves a direct lot match in one click", () => {
    getMock.mockImplementation((url: string, cb: (body: unknown) => void) => {
      if (url.startsWith("/rest/inventory/reagents/search?q=")) {
        cb([
          {
            matchType: "LOT",
            reagentId: 1,
            reagentName: "Glucose HK Gen.3",
            unit: "mL",
            reorderThreshold: 5,
            lotId: 11,
            lotNumber: "LOT-2026-0892",
            expirationDate: "2027-01-01",
            remainingQuantity: 7,
            expired: false,
            expiringSoon: false,
            selectable: true,
          },
        ]);
      } else if (url.includes("/reagent-consumption-events/analysis/")) {
        cb({ activeEntries: [], events: [] });
      }
    });

    const onChange = vi.fn();
    wrap(
      <ReagentFallbackPicker
        analysisId="28"
        editable
        onEntriesChange={onChange}
      />,
    );

    const input = screen.getByPlaceholderText("Search reagent or lot number");
    fireEvent.change(input, { target: { value: "0892" } });

    expect(getMock).not.toHaveBeenCalledWith(
      expect.stringContaining("/rest/inventory/reagents/search"),
      expect.any(Function),
    );

    act(() => {
      vi.advanceTimersByTime(250);
    });

    expect(getMock).toHaveBeenCalledWith(
      "/rest/inventory/reagents/search?q=0892",
      expect.any(Function),
    );

    fireEvent.click(screen.getByText(/LOT-2026-0892/));

    expect(screen.getByTestId("resolved-chip-0")).toBeInTheDocument();
    expect(screen.getByText("· Glucose HK Gen.3")).toBeInTheDocument();
  });

  it.each([
    ["en-US", /Exp 02\/12\/2027/],
    ["fr-FR", /Exp 12\/02\/2027/],
  ])("dates a lot's expiry in the %s site date format", (locale, expiry) => {
    getMock.mockImplementation((url: string, cb: (body: unknown) => void) => {
      if (url.startsWith("/rest/inventory/reagents/search?q=")) {
        cb([
          {
            matchType: "REAGENT",
            reagentId: 1,
            reagentName: "Glucose HK Gen.3",
            unit: "mL",
            activeLotCount: 1,
          },
        ]);
      } else if (url === "/rest/inventory/reagents/1/lots/fifo") {
        cb([
          {
            lotId: 11,
            lotNumber: "LOT-FIFO-SOON",
            reagentId: 1,
            reagentName: "Glucose HK Gen.3",
            unit: "mL",
            remainingQuantity: 6,
            expirationDate: "2027-02-12T12:00:00Z",
            expired: false,
            expiringSoon: true,
            selectable: true,
            fifoSuggested: true,
          },
        ]);
      } else if (url.includes("/reagent-consumption-events/analysis/")) {
        cb({ activeEntries: [], events: [] });
      }
    });

    render(
      <ConfigurationContext.Provider
        value={
          {
            configurationProperties: { DEFAULT_DATE_LOCALE: locale },
          } as React.ContextType<typeof ConfigurationContext>
        }
      >
        <IntlProvider locale="en" messages={messages}>
          <ReagentFallbackPicker analysisId="28" editable />
        </IntlProvider>
      </ConfigurationContext.Provider>,
    );

    fireEvent.change(
      screen.getByPlaceholderText("Search reagent or lot number"),
      {
        target: { value: "Glucose" },
      },
    );
    act(() => {
      vi.advanceTimersByTime(250);
    });
    fireEvent.click(screen.getByText(/1 lot/));

    expect(screen.getByText(expiry)).toBeInTheDocument();
  });

  it("reagent name match opens FIFO picker with FIFO Suggested, Expiring, and disabled expired lots", () => {
    getMock.mockImplementation((url: string, cb: (body: unknown) => void) => {
      if (url.startsWith("/rest/inventory/reagents/search?q=")) {
        cb([
          {
            matchType: "REAGENT",
            reagentId: 1,
            reagentName: "Glucose HK Gen.3",
            unit: "mL",
            reorderThreshold: 5,
            activeLotCount: 2,
          },
        ]);
      } else if (url === "/rest/inventory/reagents/1/lots/fifo") {
        cb([
          {
            lotId: 10,
            lotNumber: "LOT-OLD-EXP",
            reagentId: 1,
            reagentName: "Glucose HK Gen.3",
            unit: "mL",
            remainingQuantity: 4,
            expired: true,
            expiringSoon: false,
            selectable: false,
            fifoSuggested: false,
          },
          {
            lotId: 11,
            lotNumber: "LOT-FIFO-SOON",
            reagentId: 1,
            reagentName: "Glucose HK Gen.3",
            unit: "mL",
            reorderThreshold: 5,
            remainingQuantity: 6,
            expirationDate: "2027-02-12T12:00:00Z",
            expired: false,
            expiringSoon: true,
            selectable: true,
            fifoSuggested: true,
          },
        ]);
      } else if (url.includes("/reagent-consumption-events/analysis/")) {
        cb({ activeEntries: [], events: [] });
      }
    });

    wrap(<ReagentFallbackPicker analysisId="28" editable />);

    const input = screen.getByPlaceholderText("Search reagent or lot number");
    fireEvent.change(input, { target: { value: "Glucose" } });
    act(() => {
      vi.advanceTimersByTime(250);
    });

    fireEvent.click(screen.getByText(/2 lots/));

    expect(screen.getByTestId("fifo-picker-0")).toBeInTheDocument();
    expect(screen.getByText(/Exp 02\/12\/2027/)).toBeInTheDocument();
    expect(screen.getByText("FIFO Suggested")).toBeInTheDocument();
    expect(screen.getByText("Expiring")).toBeInTheDocument();
    expect(screen.getByTestId("fifo-lot-LOT-OLD-EXP")).toBeDisabled();
    expect(screen.getByTestId("fifo-lot-LOT-OLD-EXP")).toHaveAttribute(
      "title",
      "Cannot select expired lot",
    );

    fireEvent.click(screen.getByTestId("fifo-lot-LOT-FIFO-SOON"));
    expect(screen.getByTestId("resolved-chip-0")).toBeInTheDocument();

    const qtyInput = screen.getByLabelText("Quantity used");
    // Triggers low-stock warning (6 - 2 = 4 < threshold 5), valid
    fireEvent.change(qtyInput, { target: { value: "2" } });
    expect(screen.getByTestId("low-stock-warning-0")).toBeInTheDocument();
    expect(
      screen.getByText(/below reorder threshold \(4 mL remaining\)/),
    ).toBeInTheDocument();

    // Exceeds remaining (8 > 6) -> error message
    fireEvent.change(qtyInput, { target: { value: "8" } });
    expect(
      screen.getByText(
        "Quantity used (8 mL) exceeds remaining lot quantity (6 mL).",
      ),
    ).toBeInTheDocument();
  });

  it("caps entries at 12 and resets last entry to empty on remove", () => {
    const onChange = vi.fn();
    const twelveEntries: ReagentUsageEntryDraft[] = Array.from(
      { length: MAX_REAGENT_ENTRIES },
      (_, idx) => ({
        key: `entry-${idx}`,
        state: "empty",
        quantityUsed: "",
        savedQuantity: 0,
      }),
    );

    const { rerender } = wrap(
      <ReagentFallbackPicker
        editable
        entries={twelveEntries}
        onEntriesChange={onChange}
      />,
    );

    expect(screen.queryByTestId("add-another-reagent")).not.toBeInTheDocument();

    rerender(
      <IntlProvider locale="en" messages={messages}>
        <ReagentFallbackPicker
          editable
          entries={twelveEntries.slice(0, 1)}
          onEntriesChange={onChange}
        />
      </IntlProvider>,
    );

    expect(screen.getByTestId("add-another-reagent")).toBeInTheDocument();
    fireEvent.click(screen.getByTestId("remove-reagent-0"));
    expect(onChange).toHaveBeenCalledWith(
      expect.arrayContaining([expect.objectContaining({ state: "empty" })]),
      null,
      true,
      false,
    );
  });

  it("renders Reconcile notification when server reports constraint failure", () => {
    const assignMock = vi.fn();
    Object.defineProperty(window, "location", {
      writable: true,
      value: { ...window.location, assign: assignMock },
    });

    wrap(
      <ReagentFallbackPicker
        editable
        syncFailures={[
          {
            lotId: 11,
            lotNumber: "LOT-2026-0892",
            code: "INVENTORY_LOT_INSUFFICIENT_QUANTITY",
            message: "Insufficient quantity",
            reconcileUrl: "/inventory?lotId=11&lotNumber=LOT-2026-0892",
          },
        ]}
      />,
    );

    expect(
      screen.getByTestId("reagent-reconcile-notification"),
    ).toBeInTheDocument();
    const button = screen.getByRole("button", { name: "Reconcile" });
    fireEvent.click(button);
    expect(assignMock).toHaveBeenCalledWith(
      "/inventory?lotId=11&lotNumber=LOT-2026-0892",
    );
  });

  it("preserves hasSavedUsage when removing the last hydrated entry", () => {
    (getFromOpenElisServer as ReturnType<typeof vi.fn>).mockImplementation(
      (url: string, cb: (data: unknown) => void) => {
        if (url.includes("/reagent-consumption-events/analysis/28")) {
          cb({
            activeEntries: [
              {
                lotId: 11,
                lotNumber: "LOT-2026-0892",
                reagentId: 1,
                reagentName: "Glucose HK Gen.3",
                quantityUsed: 2,
                unit: "mL",
                remainingQuantity: 3,
                expirationDate: "2027-02-12T12:00:00Z",
              },
            ],
            events: [],
          });
        }
      },
    );

    const onChange = vi.fn();
    wrap(
      <ReagentFallbackPicker
        analysisId="28"
        editable
        onEntriesChange={onChange}
      />,
    );

    expect(screen.getByTestId("resolved-chip-0")).toBeInTheDocument();

    fireEvent.click(screen.getByTestId("remove-reagent-0"));
    expect(onChange).toHaveBeenLastCalledWith(
      expect.arrayContaining([expect.objectContaining({ state: "empty" })]),
      null,
      true,
      true,
    );
  });
});
