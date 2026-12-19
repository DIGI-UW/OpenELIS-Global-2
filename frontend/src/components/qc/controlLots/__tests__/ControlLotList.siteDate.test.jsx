import React from "react";
import { render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { BrowserRouter } from "react-router-dom";
import { vi } from "vitest";
import messages from "../../../../languages/en.json";
import ControlLotList from "../ControlLotList";
import { ConfigurationContext } from "../../../layout/contexts";
import { getFromOpenElisServer } from "../../../utils/Utils";

vi.mock("../../../utils/Utils", () => ({
  getFromOpenElisServer: vi.fn(),
}));

test("dates a control lot's expiry in the site's date format", async () => {
  getFromOpenElisServer.mockImplementation((url, callback) => {
    if (url === "/rest/qc/control-lots") {
      callback([
        {
          id: 1,
          lotNumber: "CL-1",
          productName: "Bench control",
          status: "ACTIVE",
          expirationDate: Date.UTC(2027, 11, 31, 12),
        },
      ]);
    }
  });
  render(
    <ConfigurationContext.Provider
      value={{ configurationProperties: { DEFAULT_DATE_LOCALE: "fr-FR" } }}
    >
      <BrowserRouter>
        <IntlProvider locale="en" messages={messages}>
          <ControlLotList />
        </IntlProvider>
      </BrowserRouter>
    </ConfigurationContext.Provider>,
  );

  await screen.findByText("CL-1");
  expect(screen.getByText("31/12/2027")).toBeInTheDocument();
});
