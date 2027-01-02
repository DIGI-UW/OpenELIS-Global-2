import React from "react";
import { fireEvent, render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { MemoryRouter } from "react-router-dom";
import messages from "../../../../languages/en.json";
import { NceDashboard } from "../NceDashboard";
import { NotificationContext } from "../../../layout/contexts";
import { useNotificationList } from "../../../layout/notificationList";
import {
  getFromOpenElisServer,
  postToOpenElisServer,
} from "../../../utils/Utils";

vi.mock("../../../utils/Utils", async (importOriginal) => ({
  ...(await importOriginal()),
  getFromOpenElisServer: vi.fn(),
  postToOpenElisServer: vi.fn(),
}));

const event = (status) => ({
  id: "1",
  nceNumber: "NCE-2026-0001",
  title: "Broken tube",
  severity: "CRITICAL",
  status,
  dateOfEvent: "2026-07-01",
});

/** Renders the page with the message queue the app gives it. */
const Page = () => (
  <NotificationContext.Provider value={useNotificationList()}>
    <MemoryRouter>
      <NceDashboard />
    </MemoryRouter>
  </NotificationContext.Provider>
);

const openEvent = (status = "Pending") => {
  getFromOpenElisServer.mockImplementation((url, callback) =>
    callback(
      url.includes("/rest/nce/dashboard") ? { nceList: [event(status)] } : [],
    ),
  );
  render(
    <IntlProvider locale="en" messages={messages}>
      <Page />
    </IntlProvider>,
  );
  fireEvent.click(screen.getByText("NCE-2026-0001"));
};

const serverAnswers = (status) =>
  postToOpenElisServer.mockImplementation((_url, _body, callback) =>
    callback(status),
  );

const press = (name) => fireEvent.click(screen.getByRole("button", { name }));

describe("NceDashboard messages", () => {
  beforeEach(() => vi.clearAllMocks());

  test.each([
    ["Pending", "Acknowledge", "nce.acknowledge"],
    ["Under Investigation", "Start Corrective Action", "nce.correctiveAction"],
    ["Corrective Action", /Close NCE$/, "nce.close"],
  ])("%s: %s says whether it was saved", (status, button, key) => {
    openEvent(status);

    serverAnswers(500);
    press(button);
    expect(screen.getByText(messages[`${key}.error`])).toBeInTheDocument();

    serverAnswers(200);
    press(button);
    expect(screen.getByText(messages[`${key}.success`])).toBeInTheDocument();
  });

  test("an empty note and a missing assignee are pointed out", () => {
    openEvent();

    press("Add Note");
    press("Save");
    expect(screen.getByText(messages["nce.note.empty"])).toBeInTheDocument();

    press("Assign To");
    press("Assign");
    expect(
      screen.getByText(messages["nce.assign.selectUser"]),
    ).toBeInTheDocument();
    expect(postToOpenElisServer).not.toHaveBeenCalled();
  });
});
