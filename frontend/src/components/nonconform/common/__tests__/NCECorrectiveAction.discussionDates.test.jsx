import React from "react";
import { fireEvent, render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { MemoryRouter } from "react-router-dom";
import messages from "../../../../languages/en.json";
import { NotificationContext } from "../../../layout/Layout";
import {
  getFromOpenElisServer,
  postToOpenElisServerJsonResponse,
} from "../../../utils/Utils";
import { NCECorrectiveAction } from "../NCECorrectiveAction";

vi.mock("../../../utils/Utils", async (importOriginal) => ({
  ...(await importOriginal()),
  getFromOpenElisServer: vi.fn(),
  postToOpenElisServerJsonResponse: vi.fn(),
}));

it("keeps every discussion date added before saving", async () => {
  getFromOpenElisServer.mockImplementation((url, callback) => {
    callback({
      id: "1",
      nceNumber: "NCE-1",
      cancelAction: true,
      reportDate: "01/01/2026",
      discussionDate: "01/02/2026",
      actionLog: [],
      severityConsequencesList: [],
      reportingUnits: [],
      labComponentList: [],
    });
  });

  render(
    <IntlProvider locale="en" messages={messages}>
      <NotificationContext.Provider value={{ notificationVisible: false }}>
        <MemoryRouter initialEntries={["/NCECorrectiveAction?nceNumber=NCE-1"]}>
          <NCECorrectiveAction />
        </MemoryRouter>
      </NotificationContext.Provider>
    </IntlProvider>,
  );
  expect(await screen.findByTestId("nce-number-result")).toHaveTextContent(
    "NCE-1",
  );

  const addDate = (date) => {
    fireEvent.input(document.getElementById("tdiscussionDate"), {
      target: { value: date },
    });
    fireEvent.click(screen.getByRole("button", { name: "Add new date" }));
  };
  addDate("01/03/2026");
  addDate("01/04/2026");

  expect(screen.getByText(/01\/02\/2026/)).toBeInTheDocument();
  expect(screen.getByText(/01\/03\/2026/)).toBeInTheDocument();
  expect(screen.getByText(/01\/04\/2026/)).toBeInTheDocument();

  fireEvent.click(screen.getByRole("radio", { name: "No" }));
  fireEvent.click(screen.getByTestId("nce-submit-button"));
  const [, body] = postToOpenElisServerJsonResponse.mock.calls[0];
  expect(JSON.parse(body).discussionDate).toBe(
    "01/02/2026,01/03/2026,01/04/2026",
  );
});
