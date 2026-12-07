import React from "react";
import { render, screen } from "@testing-library/react";
import { IntlProvider } from "react-intl";
import { vi } from "vitest";
import messages from "../../../languages/en.json";
import { ConfigurationContext } from "../../layout/Layout";
import { getFromOpenElisServer } from "../../utils/Utils";
import { loadLabClock, resetLabClock } from "../../utils/labClock";
import { useLabTimestamp } from "../MicrobiologyTime";

vi.mock("../../utils/Utils", async (importOriginal) => ({
  ...(await importOriginal()),
  getFromOpenElisServer: vi.fn(),
}));

const Stamp = ({ value }) => <p>{useLabTimestamp()(value)}</p>;

const stamp = (value) =>
  render(
    <ConfigurationContext.Provider
      value={{ configurationProperties: { DEFAULT_DATE_LOCALE: "fr-FR" } }}
    >
      <IntlProvider locale="en" messages={messages}>
        <Stamp value={value} />
      </IntlProvider>
    </ConfigurationContext.Provider>,
  );

beforeEach(async () => {
  getFromOpenElisServer.mockImplementation((url, callback) =>
    callback({ timezone: "Pacific/Kiritimati" }),
  );
  await loadLabClock();
});
afterEach(() => {
  resetLabClock();
  getFromOpenElisServer.mockReset();
});

it("prints an instant on the lab clock in the site date format", () => {
  stamp("2031-03-05T20:00:00Z");
  expect(screen.getByText("06/03/2031 10:00 GMT+14")).toBeInTheDocument();
});

it.each([null, "", "not a date"])("prints Not available for %j", (value) => {
  stamp(value);
  expect(screen.getByText("Not available")).toBeInTheDocument();
});
