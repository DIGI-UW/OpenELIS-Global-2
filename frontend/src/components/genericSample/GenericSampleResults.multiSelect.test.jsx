import React from "react";
import { fireEvent, render, screen, within } from "@testing-library/react";
import "@testing-library/jest-dom";
import userEvent from "@testing-library/user-event";
import { IntlProvider } from "react-intl";
import { MemoryRouter } from "react-router-dom";
import messages from "../../languages/en.json";

/**
 * A multi-select test is answered with its selections on Generic Sample >
 * Enter Results, as on Results: a single dropdown sent no selections, and the
 * save stored nothing.
 */

const { utilsMock, notify } = vi.hoisted(() => ({
  utilsMock: {
    getFromOpenElisServer: vi.fn(),
    postToOpenElisServerJsonResponse: vi.fn(),
  },
  notify: { addNotification: vi.fn(), setNotificationVisible: vi.fn() },
}));

vi.mock("../utils/Utils", async (importOriginal) => ({
  ...(await importOriginal()),
  ...utilsMock,
}));

vi.mock("../layout/contexts", () => ({
  NotificationContext: React.createContext({
    notificationVisible: false,
    ...notify,
  }),
  ConfigurationContext: React.createContext({ configurationProperties: {} }),
}));

vi.mock("../common/CustomNotification", () => ({
  AlertDialog: () => <div />,
  NotificationKinds: { success: "success", error: "error", warning: "warning" },
}));

import GenericSampleResults from "./GenericSampleResults";

const OPTIONS = [
  { id: "542", value: "Positif" },
  { id: "544", value: "Negatif" },
];

const row = (overrides) => ({
  accessionNumber: "DEV0126000000000037",
  sequenceNumber: "1",
  testName: "HBsAg",
  analysisId: "53",
  testId: "36",
  resultType: "M",
  resultValue: "",
  multiSelectResultValues: "{}",
  dictionaryResults: OPTIONS,
  ...overrides,
});

const search = (rows) => {
  utilsMock.getFromOpenElisServer.mockImplementation((url, callback) =>
    callback(
      url.startsWith("/rest/LogbookResults") ? { testResult: rows } : [],
    ),
  );
  utilsMock.postToOpenElisServerJsonResponse.mockImplementation(
    (_url, _body, callback) => callback({}),
  );
  render(
    <IntlProvider locale="en" messages={messages}>
      <MemoryRouter>
        <GenericSampleResults showBreadcrumbs={false} />
      </MemoryRouter>
    </IntlProvider>,
  );
  fireEvent.change(screen.getAllByRole("textbox")[0], {
    target: { value: "DEV0126000000000037" },
  });
  fireEvent.click(screen.getAllByRole("button", { name: /search/i })[0]);
};

const sentRows = () =>
  JSON.parse(utilsMock.postToOpenElisServerJsonResponse.mock.calls[0][1])
    .testResult;

describe("GenericSampleResults multi-select answers", () => {
  beforeEach(() => {
    utilsMock.getFromOpenElisServer.mockReset();
    utilsMock.postToOpenElisServerJsonResponse.mockReset();
    notify.addNotification.mockReset();
  });

  it("saves the selections chosen for a multi-select test", async () => {
    search([row()]);

    const user = userEvent.setup();
    const table = await screen.findByRole("table");
    await user.click(within(table).getByRole("combobox"));
    await user.click(screen.getByRole("option", { name: "Positif" }));
    await user.click(screen.getByRole("option", { name: "Negatif" }));
    fireEvent.click(screen.getByRole("button", { name: "Save" }));

    const [sent] = sentRows();
    expect(JSON.parse(sent.multiSelectResultValues)).toEqual({
      0: "542,544",
    });
    expect(sent.isModified).toBe("true");
  });

  it("opens a stored answer with its selections chosen", async () => {
    search([
      row({
        resultValue: "Positif, Negatif",
        multiSelectResultValues: JSON.stringify({ 0: "542,544" }),
      }),
    ]);

    const user = userEvent.setup();
    const table = await screen.findByRole("table");
    await user.click(within(table).getByRole("combobox"));

    expect(screen.getByRole("option", { name: "Positif" })).toHaveAttribute(
      "aria-selected",
      "true",
    );
    expect(screen.getByRole("option", { name: "Negatif" })).toHaveAttribute(
      "aria-selected",
      "true",
    );
  });
});
