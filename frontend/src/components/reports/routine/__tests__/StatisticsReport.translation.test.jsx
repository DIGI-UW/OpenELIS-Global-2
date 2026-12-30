import React from "react";
import { render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import en from "../../../../languages/en.json";
import fr from "../../../../languages/fr.json";
import StatisticsReport from "../StatisticsReport";
import { getFromOpenElisServer } from "../../../utils/Utils";

vi.mock("../../../utils/Utils", async (importOriginal) => {
  const actual = await importOriginal();
  return {
    ...actual,
    getFromOpenElisServer: vi.fn(),
  };
});

describe("Statistics Report translations", () => {
  beforeEach(() => {
    getFromOpenElisServer.mockImplementation((url, callback) => callback([]));
  });

  afterEach(() => {
    vi.clearAllMocks();
  });

  const renderReport = (locale, messages) =>
    render(
      <IntlProvider locale={locale} messages={messages}>
        <StatisticsReport />
      </IntlProvider>,
    );

  it("translates the select-all checkbox of every group", () => {
    renderReport("fr", { ...en, ...fr });

    expect(screen.getAllByLabelText("Tous")).toHaveLength(3);
    expect(screen.queryByLabelText("All")).not.toBeInTheDocument();
  });

  it("translates the time frames once the locale has them", () => {
    renderReport("fr", {
      ...en,
      ...fr,
      "select.timeFrame.normalHours": "Heures normales",
      "select.timeFrame.outOfHours": "Hors heures normales",
    });

    expect(screen.getByLabelText("Heures normales")).toBeInTheDocument();
    expect(screen.getByLabelText("Hors heures normales")).toBeInTheDocument();
  });

  it("names the time frames in English", () => {
    renderReport("en", en);

    expect(
      screen.getByLabelText("Normal Work hours (reception time 9h-15h30)"),
    ).toBeInTheDocument();
    expect(
      screen.getByLabelText("Out of Normal Work Hours (15h31-8h59)"),
    ).toBeInTheDocument();
  });
});
