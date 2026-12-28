import React from "react";
import { vi } from "vitest";
import { render, screen, fireEvent } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import messages from "../../languages/en.json";
import HistoricalTrends from "./HistoricalTrends";
import { fetchHistoricalReadings } from "./api";

vi.mock("./api", () => ({ fetchHistoricalReadings: vi.fn() }));

vi.mock("@carbon/charts-react", () => ({
  LineChart: () => <div data-testid="line-chart" />,
}));

const DEVICES = [{ id: 1, unitName: "Freezer 1, Room A" }];

const readBlob = (blob) =>
  new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () => resolve(reader.result);
    reader.onerror = reject;
    reader.readAsText(blob);
  });

describe("HistoricalTrends CSV export", () => {
  const { createObjectURL } = URL;

  beforeEach(() => {
    URL.createObjectURL = vi.fn(() => "blob:csv");
    vi.spyOn(HTMLAnchorElement.prototype, "click").mockImplementation(() => {});
    fetchHistoricalReadings.mockResolvedValue([
      { recordedAt: "2026-12-28T12:00:00Z", temperatureCelsius: -21 },
    ]);
  });

  afterEach(() => {
    URL.createObjectURL = createObjectURL;
    vi.restoreAllMocks();
  });

  it("keeps a date or freezer name that contains a comma in one column", async () => {
    render(
      <IntlProvider locale="en" messages={messages}>
        <HistoricalTrends devices={DEVICES} />
      </IntlProvider>,
    );

    await screen.findByTestId("line-chart");
    fireEvent.click(screen.getByRole("button", { name: "Export CSV" }));

    const csv = await readBlob(URL.createObjectURL.mock.calls[0][0]);
    const [header, row] = csv.split("\n");
    expect(header).toBe('"Freezer","Timestamp","Temperature (°C)"');
    expect(row).toMatch(/^"Freezer 1, Room A","Dec 28, [^"]+","-21"$/);
  });
});
