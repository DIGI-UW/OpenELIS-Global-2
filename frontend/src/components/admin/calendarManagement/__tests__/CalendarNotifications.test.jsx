import React, { useState } from "react";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import "@testing-library/jest-dom";
import { vi } from "vitest";
import { IntlProvider } from "react-intl";
import messages from "../../../../languages/en.json";
import { NotificationContext } from "../../../layout/contexts";
import { useNotificationList } from "../../../layout/notificationList";
import {
  getFromOpenElisServer,
  postToOpenElisServerJsonResponse,
  putToOpenElisServer,
} from "../../../utils/Utils";
import CalendarManagement from "../CalendarManagement";

vi.mock("../../../common/PageBreadCrumb", () => ({ default: () => null }));

vi.mock("../../../utils/Utils", async (importOriginal) => ({
  ...(await importOriginal()),
  getFromOpenElisServer: vi.fn(),
  postToOpenElisServerJsonResponse: vi.fn(),
  putToOpenElisServer: vi.fn(),
}));

const DUPLICATE_DATE =
  "A holiday already exists for this date (including recurring holidays)";

// Holds the notification queue the way Layout does. It shows no toasts itself:
// each page has to render them.
function NotificationHost({ children }) {
  const [notificationVisible, setNotificationVisible] = useState(false);
  const list = useNotificationList();
  return (
    <NotificationContext.Provider
      value={{ ...list, notificationVisible, setNotificationVisible }}
    >
      {children}
    </NotificationContext.Provider>
  );
}

const renderPage = () =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <NotificationHost>
        <CalendarManagement />
      </NotificationHost>
    </IntlProvider>,
  );

describe("CalendarManagement notifications", () => {
  beforeEach(() => {
    vi.clearAllMocks();
    getFromOpenElisServer.mockImplementation((url, callback) =>
      callback(
        url.includes("/weekends") ? { weekendDays: [0, 6] } : { holidays: [] },
      ),
    );
  });

  test("shows why a holiday on a date already taken was not saved", async () => {
    postToOpenElisServerJsonResponse.mockImplementation((url, body, callback) =>
      callback({ error: DUPLICATE_DATE }),
    );
    renderPage();

    await userEvent.click(screen.getByTestId("add-holiday-button"));
    await userEvent.type(screen.getByLabelText("Date"), "2026-05-01{Enter}");
    await userEvent.type(screen.getByLabelText("Holiday Name"), "Workers Day");
    await userEvent.click(screen.getByTestId("save-holiday-button"));

    expect(await screen.findByText("Error saving holiday")).toBeInTheDocument();
    expect(screen.getByText(DUPLICATE_DATE)).toBeInTheDocument();
  });

  test("shows an error when the weekend days are not saved", async () => {
    putToOpenElisServer.mockImplementation((url, body, callback) =>
      callback(500),
    );
    renderPage();

    await userEvent.click(screen.getByLabelText("Mon"));

    expect(await screen.findByText("Error saving holiday")).toBeInTheDocument();
  });
});
