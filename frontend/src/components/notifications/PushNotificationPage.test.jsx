import React from "react";
import { fireEvent, render, screen } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { MemoryRouter } from "react-router-dom";
import messages from "../../languages/en.json";
import { NotificationContext } from "../layout/Layout";
import PushNotificationPage from "./PushNotificationPage";
import { getFromOpenElisServer, postToOpenElisServer } from "../utils/Utils";

/**
 * Notify User says what happened to the notification: sent, saved but not
 * delivered to the user's device, or not saved.
 */

vi.mock("../utils/Utils", async (importOriginal) => ({
  ...(await importOriginal()),
  getFromOpenElisServer: vi.fn(),
  postToOpenElisServer: vi.fn(),
}));

vi.mock("../common/CustomNotification", () => ({
  AlertDialog: () => <div />,
  NotificationKinds: { success: "success", error: "error", warning: "warning" },
}));

const addNotification = vi.fn();

const renderPage = (status) => {
  getFromOpenElisServer.mockImplementation((_url, callback) =>
    callback([{ id: "7", displayName: "Ada Lab" }]),
  );
  postToOpenElisServer.mockImplementation((_url, _body, callback) =>
    callback(status),
  );
  render(
    <IntlProvider locale="en" messages={messages}>
      <MemoryRouter>
        <NotificationContext.Provider
          value={{
            notificationVisible: false,
            addNotification,
            setNotificationVisible: vi.fn(),
          }}
        >
          <PushNotificationPage />
        </NotificationContext.Provider>
      </MemoryRouter>
    </IntlProvider>,
  );
  fireEvent.change(screen.getByLabelText("Message"), {
    target: { value: "Calibrate the analyzer" },
  });
};

const typeUser = (text) =>
  fireEvent.change(document.getElementById("user"), {
    target: { value: text },
  });

const send = (status) => {
  renderPage(status);
  typeUser("Ada");
  fireEvent.click(screen.getByText("Ada Lab"));
  fireEvent.click(screen.getByRole("button", { name: "Submit" }));
};

describe("Notify User", () => {
  beforeEach(() => {
    addNotification.mockReset();
    postToOpenElisServer.mockReset();
  });

  test("reports a notification delivered to the user's device as sent", async () => {
    send(200);

    expect(postToOpenElisServer.mock.calls[0][0]).toBe("/rest/notification/7");
    expect(addNotification).toHaveBeenCalledWith(
      expect.objectContaining({
        kind: "success",
        message: "Notification sent successfully",
      }),
    );
    await waitFor(() =>
      expect(screen.getByLabelText("Message")).toHaveValue(""),
    );
  });

  test("says a saved notification did not reach the device when the push fails", async () => {
    send(504);

    expect(addNotification).toHaveBeenCalledWith(
      expect.objectContaining({
        kind: "warning",
        message:
          "The notification was saved for the user, but it could not be delivered to their device",
      }),
    );
    await waitFor(() =>
      expect(screen.getByLabelText("Message")).toHaveValue(""),
    );
  });

  test("keeps the message when the notification was not saved", () => {
    send(500);

    expect(addNotification).toHaveBeenCalledWith(
      expect.objectContaining({
        kind: "error",
        message: "The notification was not saved. Try again.",
      }),
    );
    expect(screen.getByLabelText("Message")).toHaveValue(
      "Calibrate the analyzer",
    );
  });

  test("does not send to a user who was typed but not chosen", () => {
    renderPage(200);
    typeUser("12");
    fireEvent.click(screen.getByRole("button", { name: "Submit" }));

    expect(postToOpenElisServer).not.toHaveBeenCalled();
    expect(
      screen.getByText("User and Message are required"),
    ).toBeInTheDocument();
  });

  test("forgets the chosen user when the name is changed", () => {
    renderPage(200);
    typeUser("Ada");
    fireEvent.click(screen.getByText("Ada Lab"));
    typeUser("Ada L");
    fireEvent.click(screen.getByRole("button", { name: "Submit" }));

    expect(postToOpenElisServer).not.toHaveBeenCalled();
  });
});
