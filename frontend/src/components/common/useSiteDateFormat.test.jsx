import React from "react";
import { render, screen } from "@testing-library/react";
import { afterEach, vi } from "vitest";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import messages from "../../languages/en.json";
import { ConfigurationContext } from "../layout/contexts";
import useSiteDateFormat from "./useSiteDateFormat";
import { getFromOpenElisServer } from "../utils/Utils";
import { loadLabClock, resetLabClock } from "../utils/labClock";

vi.mock("../utils/Utils", async (importOriginal) => ({
  ...(await importOriginal()),
  getFromOpenElisServer: vi.fn(),
}));

function Shown({ value, formatter }) {
  const siteDate = useSiteDateFormat();
  return <output>{siteDate[formatter](value)}</output>;
}

const show = (value, dateLocale, formatter = "formatIsoDate") =>
  render(
    <ConfigurationContext.Provider
      value={{ configurationProperties: { DEFAULT_DATE_LOCALE: dateLocale } }}
    >
      <IntlProvider locale="en" messages={messages}>
        <Shown value={value} formatter={formatter} />
      </IntlProvider>
    </ConfigurationContext.Provider>,
  );

describe("useSiteDateFormat formatIsoDate (OGC-1657)", () => {
  test("shows a stored date day first on a dd/MM/yyyy site", () => {
    show("2026-11-05", "fr-FR");
    expect(screen.getByRole("status")).toHaveTextContent("05/11/2026");
  });

  test("shows a stored date month first on a MM/dd/yyyy site", () => {
    show("2026-11-05", "en-US");
    expect(screen.getByRole("status")).toHaveTextContent("11/05/2026");
  });

  test("shows the day of a stored timestamp", () => {
    show("2026-11-05 00:00:00.0", "fr-FR");
    expect(screen.getByRole("status")).toHaveTextContent(/^05\/11\/2026$/);
  });

  test.each([
    ["2026-02-30", "2026-02-30"],
    ["05/11/2026", "05/11/2026"],
    ["", ""],
    [null, ""],
    [undefined, ""],
  ])("leaves %j that is no stored date as %j", (value, expected) => {
    show(value, "fr-FR");
    expect(screen.getByRole("status").textContent).toBe(expected);
  });
});

describe("useSiteDateFormat formatIsoDateTime (OGC-1657)", () => {
  test.each([
    ["2026-11-05 10:00", "fr-FR", "05/11/2026 10:00"],
    ["2026-11-05T10:00:00", "fr-FR", "05/11/2026 10:00"],
    ["2026-11-05 10:00", "en-US", "11/05/2026 10:00"],
    ["2026-11-05", "fr-FR", "05/11/2026"],
    ["10:00", "fr-FR", "10:00"],
    ["", "fr-FR", ""],
  ])("shows %j on a %s site as %j", (value, dateLocale, expected) => {
    show(value, dateLocale, "formatIsoDateTime");
    expect(screen.getByRole("status").textContent).toBe(expected);
  });
});

describe("useSiteDateFormat formatDay", () => {
  afterEach(() => {
    resetLabClock();
    vi.mocked(getFromOpenElisServer).mockReset();
  });

  const labIn = async (timezone) => {
    vi.mocked(getFromOpenElisServer).mockImplementation((url, callback) =>
      callback({ timezone }),
    );
    await loadLabClock();
  };

  test("dates an epoch-millisecond timestamp on the lab's day", async () => {
    const instant = Date.parse("2031-03-05T20:00:00Z");
    await labIn("Pacific/Kiritimati");
    show(instant, "fr-FR", "formatDay");
    expect(screen.getByRole("status").textContent).toBe("06/03/2031");

    await labIn("Pacific/Pago_Pago");
    show(instant, "fr-FR", "formatDay");
    expect(screen.getAllByRole("status")[1].textContent).toBe("05/03/2031");
  });
});
