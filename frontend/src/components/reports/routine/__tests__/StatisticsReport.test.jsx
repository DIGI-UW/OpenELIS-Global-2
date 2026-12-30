import React from "react";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import messages from "../../../../languages/en.json";
import StatisticsReport from "../StatisticsReport";
import { getFromOpenElisServer } from "../../../utils/Utils";

vi.mock("../../../utils/Utils", async (importOriginal) => {
  const actual = await importOriginal();
  return {
    ...actual,
    getFromOpenElisServer: vi.fn(),
  };
});

vi.mock("../../../utils/labClock", async (importOriginal) => {
  const actual = await importOriginal();
  return {
    ...actual,
    labNow: () => new Date(2026, 5, 15),
  };
});

describe("Statistics Report year", () => {
  beforeEach(() => {
    getFromOpenElisServer.mockImplementation((url, callback) => callback([]));
    vi.spyOn(window, "open").mockImplementation(() => ({}));
  });

  afterEach(() => {
    vi.restoreAllMocks();
    vi.clearAllMocks();
  });

  const renderReport = () =>
    render(
      <IntlProvider locale="en" messages={messages}>
        <StatisticsReport />
      </IntlProvider>,
    );

  const printedYear = async () => {
    await userEvent.click(
      screen.getByRole("button", { name: "Generate Printable Version" }),
    );
    const url = window.open.mock.lastCall[0];
    return new URL(url, "https://localhost").searchParams.get("upperYear");
  };

  it("shows the current year it will report on before a year is picked", async () => {
    renderReport();

    expect(screen.getByRole("combobox")).toHaveTextContent("2026");
    expect(await printedYear()).toBe("2026");
  });

  it("shows and reports on the year that is picked", async () => {
    renderReport();

    await userEvent.click(screen.getByRole("combobox"));
    await userEvent.click(screen.getByRole("option", { name: "2024" }));

    expect(screen.getByRole("combobox")).toHaveTextContent("2024");
    expect(await printedYear()).toBe("2024");
  });
});
