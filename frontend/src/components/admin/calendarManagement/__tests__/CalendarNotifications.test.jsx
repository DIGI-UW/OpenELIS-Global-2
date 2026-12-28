import React, { useState } from "react";
import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import "@testing-library/jest-dom";
import { vi } from "vitest";
import { IntlProvider } from "react-intl";
import messages from "../../../../languages/en.json";
import { NotificationContext } from "../../../layout/contexts";
import { useNotificationList } from "../../../layout/notificationList";
import CalendarManagement from "../CalendarManagement";

vi.mock("../../../common/PageBreadCrumb", () => ({ default: () => null }));

const DUPLICATE_DATE =
  "A holiday already exists for this date (including recurring holidays)";
const FILE_TOO_LARGE = "File too large (max 1MB)";

const HOLIDAY = {
  id: 1,
  date: "2026-05-01",
  name: "Workers Day",
  isRecurring: false,
  isActive: true,
  dayOfWeek: "Fri",
  isWeekendDay: false,
};

// Answers the calendar endpoints with [status, body], so the real request
// helpers run. A test passes the answer it needs, e.g. "POST /holidays".
const serve = (answers) =>
  vi.stubGlobal("fetch", async (url, { method = "GET" } = {}) => {
    const path = url.split("/rest/calendar")[1].split("?")[0];
    const [status, body] = {
      "GET /holidays": [200, { holidays: [HOLIDAY] }],
      "GET /weekends": [200, { weekendDays: [0, 6] }],
      ...answers,
    }[`${method} ${path}`];
    return new Response(body && JSON.stringify(body), {
      status,
      headers: { "Content-Type": "application/json" },
    });
  });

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

const addHoliday = async () => {
  await userEvent.click(screen.getByTestId("add-holiday-button"));
  await userEvent.type(await screen.findByLabelText("Date"), "2026-05-01");
  await userEvent.keyboard("{Enter}");
  await userEvent.type(screen.getByLabelText("Holiday Name"), "May Day");
  await userEvent.click(screen.getByTestId("save-holiday-button"));
};

const editHoliday = async () => {
  await userEvent.click(
    await screen.findByRole("button", { name: "Edit Holiday" }),
  );
  await userEvent.click(screen.getByTestId("save-holiday-button"));
};

describe("CalendarManagement notifications", () => {
  beforeEach(() => {
    vi.stubGlobal("localStorage", { getItem: () => "csrf-token" });
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  test("shows why a holiday on a date already taken was not saved", async () => {
    serve({ "POST /holidays": [409, { error: DUPLICATE_DATE }] });
    renderPage();

    await addHoliday();

    expect(await screen.findByText("Error saving holiday")).toBeInTheDocument();
    expect(screen.getByText(DUPLICATE_DATE)).toBeInTheDocument();
  });

  test("shows why a holiday moved to a date already taken was not saved", async () => {
    serve({ "PUT /holidays/1": [409, { error: DUPLICATE_DATE }] });
    renderPage();

    await editHoliday();

    expect(await screen.findByText("Error saving holiday")).toBeInTheDocument();
    expect(screen.getByText(DUPLICATE_DATE)).toBeInTheDocument();
  });

  test("closes the row without an error when an edited holiday is saved", async () => {
    serve({ "PUT /holidays/1": [200, HOLIDAY] });
    renderPage();

    await editHoliday();

    expect(
      await screen.findByRole("button", { name: "Edit Holiday" }),
    ).toBeEnabled();
    expect(screen.queryByTestId("holiday-inline-row")).not.toBeInTheDocument();
    expect(screen.queryByText("Error saving holiday")).not.toBeInTheDocument();
  });

  // Not every refusal has an "error" field: a holiday someone else deleted is
  // answered with an empty 404, a bad request with a problem detail.
  test.each([
    [
      "a new holiday",
      { "POST /holidays": [400, { title: "Bad Request", status: 400 }] },
      addHoliday,
    ],
    ["an edited holiday", { "PUT /holidays/1": [404] }, editHoliday],
  ])(
    "keeps %s open with an error when it is refused without a reason",
    async (_, answers, save) => {
      serve(answers);
      renderPage();

      await save();

      expect(
        await screen.findByText("Error saving holiday"),
      ).toBeInTheDocument();
      expect(screen.getByTestId("holiday-inline-row")).toBeInTheDocument();
    },
  );

  test("shows an error when the weekend days are not saved", async () => {
    serve({ "PUT /weekends": [500, { error: "Internal Server Error" }] });
    renderPage();

    await userEvent.click(screen.getByLabelText("Mon"));

    expect(await screen.findByText("Error saving holiday")).toBeInTheDocument();
  });

  test("shows why a CSV file was not imported", async () => {
    serve({ "POST /holidays/import": [400, { error: FILE_TOO_LARGE }] });
    renderPage();

    await userEvent.click(screen.getByTestId("import-csv-button"));
    const dialog = screen.getByRole("dialog", { name: "Import Preview" });
    await userEvent.upload(
      dialog.querySelector('input[type="file"]'),
      new File(["date,name,recurring\n2026-06-01,Holiday,false\n"], "h.csv", {
        type: "text/csv",
      }),
    );
    await screen.findByText("1 rows found");
    await userEvent.click(
      within(dialog).getByRole("button", { name: "Import CSV" }),
    );

    expect(await screen.findByText("Error saving holiday")).toBeInTheDocument();
    expect(screen.getByText(FILE_TOO_LARGE)).toBeInTheDocument();
    expect(dialog).toBeInTheDocument();
  });
});
