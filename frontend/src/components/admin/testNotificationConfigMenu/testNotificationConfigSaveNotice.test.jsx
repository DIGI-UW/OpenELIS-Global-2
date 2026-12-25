/**
 * Saving the test notification list or one test's messages says the change was
 * saved. Both screens used to say "User Information Added Successfully.", a
 * message meant for the user administration screens.
 */
import React from "react";
import { fireEvent, render, screen } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import { IntlProvider } from "react-intl";
import { MemoryRouter, Route } from "react-router-dom";
import { beforeEach, describe, expect, it, vi } from "vitest";
import messages from "../../../languages/en.json";
import {
  getFromOpenElisServer,
  postToOpenElisServerJsonResponse,
} from "../../utils/Utils";
import { NotificationContext } from "../../layout/Layout";
import TestNotificationConfigMenu from "./TestNotificationConfigMenu";
import TestNotificationConfigEdit from "./TestNotificationConfigEdit";

vi.mock("../../utils/Utils", async () => {
  const actual = await vi.importActual("../../utils/Utils");
  return {
    ...actual,
    getFromOpenElisServer: vi.fn(),
    postToOpenElisServerJsonResponse: vi.fn(),
  };
});

const channels = {
  testId: "1",
  patientEmail: { active: false },
  patientSMS: { active: false },
  providerEmail: { active: false },
  providerSMS: { active: false },
};

const addNotification = vi.fn();

const renderAt = (entry, path, Component) =>
  render(
    <MemoryRouter initialEntries={[entry]}>
      <NotificationContext.Provider
        value={{
          notificationVisible: false,
          setNotificationVisible: vi.fn(),
          addNotification,
        }}
      >
        <IntlProvider locale="en" messages={messages}>
          <Route path={path}>
            <Component />
          </Route>
        </IntlProvider>
      </NotificationContext.Provider>
    </MemoryRouter>,
  );

const savedNotice = () => {
  const notice = addNotification.mock.calls.at(-1)[0];
  expect(notice.kind).toBe("success");
  expect(notice.message).toBe(messages["save.success"]);
  expect(notice.message).not.toMatch(/user information/i);
};

describe("test notification screens confirm a save", () => {
  beforeEach(() => {
    addNotification.mockClear();
    postToOpenElisServerJsonResponse.mockReset();
    postToOpenElisServerJsonResponse.mockImplementation((url, body, callback) =>
      callback({}),
    );
    getFromOpenElisServer.mockReset();
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url.startsWith("/rest/TestNotificationConfigMenu")) {
        return callback({ menuList: [channels] });
      }
      if (url.startsWith("/rest/TestNotificationConfig")) {
        return callback({ config: { ...channels } });
      }
      if (url.startsWith("/rest/test-list")) {
        return callback([{ id: "1", value: "Test One" }]);
      }
      return callback([]);
    });
  });

  it("says the list was saved", async () => {
    renderAt(
      "/MasterListsPage/testNotificationConfigMenu",
      "/MasterListsPage/testNotificationConfigMenu",
      TestNotificationConfigMenu,
    );
    fireEvent.click(
      await screen.findByLabelText(
        "Send Patient Email for Test One",
        {},
        { timeout: 10000 },
      ),
    );
    fireEvent.click(screen.getAllByRole("button", { name: "Save" })[0]);

    await waitFor(() => expect(addNotification).toHaveBeenCalled());
    expect(postToOpenElisServerJsonResponse.mock.calls[0][0]).toBe(
      "/rest/TestNotificationConfigMenu",
    );
    savedNotice();
  }, 30000);

  it("says the list was not saved when the server refuses it", async () => {
    postToOpenElisServerJsonResponse.mockImplementation((url, body, callback) =>
      callback({
        status: 500,
        statusCode: 500,
        statusText: "Internal Server Error",
      }),
    );
    renderAt(
      "/MasterListsPage/testNotificationConfigMenu",
      "/MasterListsPage/testNotificationConfigMenu",
      TestNotificationConfigMenu,
    );
    fireEvent.click(
      await screen.findByLabelText(
        "Send Patient Email for Test One",
        {},
        { timeout: 10000 },
      ),
    );
    fireEvent.click(screen.getAllByRole("button", { name: "Save" })[0]);

    await waitFor(() => expect(addNotification).toHaveBeenCalled());
    const notice = addNotification.mock.calls.at(-1)[0];
    expect(notice.kind).toBe("error");
    expect(notice.message).toBe(messages["server.error.msg"]);
  }, 30000);

  it("says one test's messages were saved", async () => {
    renderAt(
      "/MasterListsPage/testNotificationConfig?testId=1",
      "/MasterListsPage/testNotificationConfig",
      TestNotificationConfigEdit,
    );
    const messageFields = await screen.findAllByLabelText(
      "Message",
      {},
      { timeout: 10000 },
    );
    fireEvent.change(messageFields[1], {
      target: { value: "[labName]: please call us." },
    });
    fireEvent.click(screen.getAllByRole("button", { name: "Save" })[0]);

    await waitFor(() => expect(addNotification).toHaveBeenCalled());
    expect(postToOpenElisServerJsonResponse.mock.calls[0][0]).toBe(
      "/rest/TestNotificationConfig",
    );
    savedNotice();
  }, 30000);
});
