import React from "react";
import { fireEvent, render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { MemoryRouter } from "react-router-dom";
import messages from "../../../languages/en.json";
import { ConfigurationContext, NotificationContext } from "../../layout/Layout";
import {
  getFromOpenElisServer,
  postToOpenElisServerJsonResponse,
} from "../../utils/Utils";
import { NCECorrectiveAction } from "./NCECorrectiveAction";

vi.mock("../../utils/Utils", async (importOriginal) => ({
  ...(await importOriginal()),
  getFromOpenElisServer: vi.fn(),
  postToOpenElisServerJsonResponse: vi.fn(),
}));

beforeEach(() => {
  vi.clearAllMocks();
});

it("does not submit the previous event's corrective action when switching events", async () => {
  const events = {
    "NCE-1": { id: "1", discussionDate: "01/02/2026" },
    "NCE-2": { id: "2", discussionDate: "01/03/2026" },
  };
  getFromOpenElisServer.mockImplementation((url, callback) => {
    const nceNumber = new URLSearchParams(url.split("?")[1]).get("nceNumber");
    callback({
      ...events[nceNumber],
      nceNumber,
      cancelAction: true,
      reportDate: "01/01/2026",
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

  const loadEvent = async (nceNumber) => {
    fireEvent.change(screen.getByRole("textbox", { name: "Text Value" }), {
      target: { value: nceNumber },
    });
    fireEvent.click(screen.getByTestId("nce-search-button"));
    expect(await screen.findByTestId("nce-number-result")).toHaveTextContent(
      nceNumber,
    );
  };

  expect(await screen.findByTestId("nce-number-result")).toHaveTextContent(
    "NCE-1",
  );
  fireEvent.change(document.getElementById("text-area-corrective"), {
    target: { value: "Replace the damaged label" },
  });
  fireEvent.change(document.getElementById("text-area-person"), {
    target: { value: "Alex" },
  });
  fireEvent.input(document.getElementById("dateCompleted"), {
    target: { value: "01/04/2026" },
  });
  fireEvent.input(document.getElementById("capa-due-date"), {
    target: { value: "01/05/2026" },
  });
  fireEvent.input(document.getElementById("tdiscussionDate"), {
    target: { value: "01/06/2026" },
  });
  expect(document.getElementById("tdiscussionDate")).toHaveValue("01/06/2026");
  fireEvent.click(screen.getByTestId("nce-action-checkbox"));
  expect(screen.getByTestId("nce-submit-button")).toBeEnabled();

  await loadEvent("NCE-2");
  fireEvent.click(screen.getByRole("radio", { name: "No" }));
  fireEvent.click(screen.getByTestId("nce-submit-button"));

  expect(postToOpenElisServerJsonResponse).toHaveBeenCalledTimes(1);
  const [url, body] = postToOpenElisServerJsonResponse.mock.calls[0];
  expect(url).toBe("/rest/NCECorrectiveAction");
  expect(JSON.parse(body)).toEqual({
    id: "2",
    actionLog: [],
    dateCompleted: "",
    discussionDate: "01/03/2026",
    effective: "No",
  });
  expect(document.getElementById("dateCompleted")).toHaveValue("");
  expect(document.getElementById("capa-due-date")).toHaveValue("");
  expect(screen.getByTestId("nce-action-checkbox")).not.toBeChecked();
  expect(document.getElementById("tdiscussionDate")).toHaveValue("");
});

it("keeps every discussion date added before submitting", async () => {
  getFromOpenElisServer.mockImplementation((url, callback) => {
    callback({
      id: "1",
      nceNumber: "NCE-1",
      discussionDate: "01/02/2026",
      cancelAction: true,
      reportDate: "01/01/2026",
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

  const addButton = screen.getByRole("button", {
    name: messages["nonconform.add.new.date"],
  });

  fireEvent.input(document.getElementById("tdiscussionDate"), {
    target: { value: "01/06/2026" },
  });
  fireEvent.click(addButton);

  fireEvent.input(document.getElementById("tdiscussionDate"), {
    target: { value: "01/07/2026" },
  });
  fireEvent.click(addButton);

  expect(screen.getByText(/01\/02\/2026/)).toBeInTheDocument();
  expect(screen.getByText(/01\/06\/2026/)).toBeInTheDocument();
  expect(screen.getByText(/01\/07\/2026/)).toBeInTheDocument();

  fireEvent.click(screen.getByRole("radio", { name: "No" }));
  fireEvent.click(screen.getByTestId("nce-submit-button"));

  expect(postToOpenElisServerJsonResponse).toHaveBeenCalledTimes(1);
  const [url, body] = postToOpenElisServerJsonResponse.mock.calls[0];
  expect(url).toBe("/rest/NCECorrectiveAction");
  expect(JSON.parse(body).discussionDate).toBe(
    "01/02/2026,01/06/2026,01/07/2026",
  );
});

describe("sends the completion date as yyyy-MM-dd", () => {
  const submitCompletedAction = async ({ locale, reportDate, completed }) => {
    getFromOpenElisServer.mockImplementation((url, callback) => {
      callback({
        id: "1",
        nceNumber: "NCE-1",
        cancelAction: true,
        reportDate,
        actionLog: [],
        severityConsequencesList: [],
        reportingUnits: [],
        labComponentList: [],
      });
    });

    render(
      <IntlProvider locale="en" messages={messages}>
        <ConfigurationContext.Provider
          value={{ configurationProperties: { DEFAULT_DATE_LOCALE: locale } }}
        >
          <NotificationContext.Provider value={{ notificationVisible: false }}>
            <MemoryRouter
              initialEntries={["/NCECorrectiveAction?nceNumber=NCE-1"]}
            >
              <NCECorrectiveAction />
            </MemoryRouter>
          </NotificationContext.Provider>
        </ConfigurationContext.Provider>
      </IntlProvider>,
    );

    expect(await screen.findByTestId("nce-number-result")).toHaveTextContent(
      "NCE-1",
    );
    fireEvent.change(document.getElementById("text-area-corrective"), {
      target: { value: "Replace the damaged label" },
    });
    fireEvent.change(document.getElementById("text-area-person"), {
      target: { value: "Alex" },
    });
    fireEvent.input(document.getElementById("dateCompleted"), {
      target: { value: completed },
    });
    fireEvent.click(screen.getByTestId("nce-action-checkbox"));
    fireEvent.click(screen.getByRole("radio", { name: "No" }));
    fireEvent.click(screen.getByTestId("nce-submit-button"));

    expect(postToOpenElisServerJsonResponse).toHaveBeenCalledTimes(1);
    return JSON.parse(postToOpenElisServerJsonResponse.mock.calls[0][1]);
  };

  it("reads a month-first date under en-US", async () => {
    const body = await submitCompletedAction({
      locale: "en-US",
      reportDate: "12/20/2026",
      completed: "12/25/2026",
    });
    expect(body.dateCompleted).toBe("2026-12-25");
    expect(body.actionLog[0].turnAroundTime).toBe(5);
  });

  it("reads a day-first date under fr-FR", async () => {
    const body = await submitCompletedAction({
      locale: "fr-FR",
      reportDate: "20/12/2026",
      completed: "25/12/2026",
    });
    expect(body.dateCompleted).toBe("2026-12-25");
    expect(body.actionLog[0].turnAroundTime).toBe(5);
  });
});
