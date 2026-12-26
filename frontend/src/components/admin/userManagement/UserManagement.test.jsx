import React from "react";
import { act, render, screen } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import userEvent from "@testing-library/user-event";
import { IntlProvider } from "react-intl";
import { MemoryRouter } from "react-router-dom";
import { QueryClientProvider } from "@tanstack/react-query";
import { describe, expect, it, vi, beforeEach, afterEach } from "vitest";
import messages from "../../../languages/en.json";
import {
  getFromOpenElisServer,
  postToOpenElisServerJsonResponse,
} from "../../utils/Utils";
import { createQueryClient } from "../../utils/queryClient";
import { NotificationContext } from "../../layout/Layout";
import UserManagement from "./UserManagement";

vi.mock("../../utils/Utils", async () => {
  const actual = await vi.importActual("../../utils/Utils");
  const getFromOpenElisServer = vi.fn();
  return {
    ...actual,
    getFromOpenElisServer,
    fetchFromOpenElisServer: vi.fn(
      (url) =>
        new Promise((resolve, reject) =>
          getFromOpenElisServer(url, (response) =>
            response === undefined
              ? reject(new Error("read failed"))
              : resolve(response),
          ),
        ),
    ),
    postToOpenElisServerJsonResponse: vi.fn(),
  };
});

const user = (id, first, last, login) => ({
  systemUserId: id,
  combinedUserID: id,
  firstName: first,
  lastName: last,
  loginName: login,
  expDate: "01/01/2035",
  locked: "N",
  disabled: "N",
  active: "Y",
  timeout: "500",
});

const payload = (menuList) => ({
  totalRecordCount: menuList.length,
  fromRecordCount: 1,
  toRecordCount: menuList.length,
  menuList,
  testSections: [{ id: "10", value: "Serology" }],
});

const renderScreen = (client = createQueryClient()) =>
  render(
    <MemoryRouter>
      <IntlProvider locale="en" messages={messages}>
        <QueryClientProvider client={client}>
          <NotificationContext.Provider
            value={{
              notificationVisible: false,
              setNotificationVisible: vi.fn(),
              addNotification: vi.fn(),
            }}
          >
            <UserManagement />
          </NotificationContext.Provider>
        </QueryClientProvider>
      </IntlProvider>
    </MemoryRouter>,
  );

describe("UserManagement", () => {
  let reload;

  beforeEach(() => {
    getFromOpenElisServer.mockReset();
    postToOpenElisServerJsonResponse.mockReset();
    reload = vi.fn();
    // jsdom makes window.location non-writable, so replace the whole object.
    Object.defineProperty(window, "location", {
      configurable: true,
      value: { ...window.location, reload, assign: vi.fn() },
    });
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  it("shows the users the server returns", async () => {
    getFromOpenElisServer.mockImplementation((url, cb) =>
      cb(payload([user("1", "Open", "ELIS", "admin")])),
    );

    renderScreen();

    expect(await screen.findByText("Open")).toBeInTheDocument();
  });

  it("keeps the active filter mounted and checked while requesting active users", async () => {
    getFromOpenElisServer.mockImplementation((url, cb) =>
      cb(payload([user("1", "Open", "ELIS", "admin")])),
    );
    renderScreen();
    const checkbox = await screen.findByLabelText("Only Active");
    expect(checkbox).not.toBeChecked();
    await userEvent.click(screen.getByText("Only Active"));
    await waitFor(() =>
      expect(getFromOpenElisServer).toHaveBeenCalledWith(
        expect.stringContaining("filter=isActive"),
        expect.any(Function),
      ),
    );
    expect(screen.getByLabelText("Only Active")).toBe(checkbox);
    expect(checkbox).toBeChecked();
  });

  it("reads the list again after a delete, without reloading the document", async () => {
    const before = payload([
      user("1", "Open", "ELIS", "admin"),
      user("2", "Deen", "Dean", "clear"),
    ]);
    const after = payload([user("1", "Open", "ELIS", "admin")]);
    // The server's own state changes on delete, so every read after it sees the
    // shorter list. The screen fires more than one read, so keying on a call
    // count would answer the wrong one.
    let onServer = before;
    getFromOpenElisServer.mockImplementation((url, cb) => cb(onServer));
    postToOpenElisServerJsonResponse.mockImplementation((url, body, cb) => {
      onServer = after;
      cb({ status: 200 });
    });

    renderScreen();
    expect(await screen.findByText("Deen")).toBeInTheDocument();

    // The row itself toggles selection (TableRow onClick), which is how a user
    // picks the record to deactivate.
    await userEvent.click(screen.getByText("Deen").closest("tr"));
    await userEvent.click(screen.getByRole("button", { name: /deactivate/i }));

    // The write has to actually happen, or the refetch assertion below would
    // pass for the wrong reason.
    await waitFor(() =>
      expect(postToOpenElisServerJsonResponse).toHaveBeenCalled(),
    );

    // The list reflects the write because the screen read it again.
    await waitFor(() =>
      expect(screen.queryByText("Deen")).not.toBeInTheDocument(),
    );
    // A document reload would have thrown away every bit of client state.
    expect(reload).not.toHaveBeenCalled();
  });

  it("tells the user once when the list fails to load", async () => {
    getFromOpenElisServer.mockImplementation((url, cb) => cb(undefined));
    const addNotification = vi.fn();

    render(
      <MemoryRouter>
        <IntlProvider locale="en" messages={messages}>
          <QueryClientProvider client={createQueryClient()}>
            <NotificationContext.Provider
              value={{
                notificationVisible: false,
                setNotificationVisible: vi.fn(),
                addNotification,
              }}
            >
              <UserManagement />
            </NotificationContext.Provider>
          </QueryClientProvider>
        </IntlProvider>
      </MemoryRouter>,
    );

    await waitFor(() => expect(addNotification).toHaveBeenCalledTimes(1));
    expect(addNotification.mock.calls[0][0]).toMatchObject({
      kind: "error",
      message: messages["server.error.msg"],
    });
  });

  // A filter changes which users are listed, as a search does, so it has to
  // leave the same things behind: the page and the ticked rows.
  describe("the filters", () => {
    const PAGE = 2;
    const everyone = [
      { ...user("1", "Ada", "Lovelace", "ada"), active: "N" },
      user("2", "Grace", "Hopper", "grace"),
      { ...user("3", "Alan", "Turing", "alan"), active: "N" },
    ];

    const lastRead = () => getFromOpenElisServer.mock.calls.at(-1)[0];

    // Answers the way the endpoint does: narrow the list, then cut the page
    // that starts at startingRecNo, which is empty past the end of the list.
    // Grace is the only active user, the only administrator and the only one
    // with a role in the lab unit.
    let listed;
    beforeEach(() => {
      listed = everyone;
      getFromOpenElisServer.mockImplementation((url, cb) => {
        const params = new URLSearchParams(url.split("?")[1]);
        const from = Number(params.get("startingRecNo"));
        const matching =
          params.get("filter") || params.get("roleFilter")
            ? listed.filter((item) => item.firstName === "Grace")
            : listed;
        const rows = matching.slice(from - 1, from - 1 + PAGE);
        cb({
          ...payload(rows),
          fromRecordCount: from,
          toRecordCount: from + rows.length - 1,
          totalRecordCount: matching.length,
        });
      });
    });

    const FILTERS = [
      ["Only Active", () => userEvent.click(screen.getByText("Only Active"))],
      [
        "Only Administrator",
        () => userEvent.click(document.getElementById("only-administrator")),
      ],
      [
        "lab unit role",
        () => userEvent.selectOptions(document.getElementById("filters"), "10"),
      ],
    ];

    it.each(FILTERS)(
      "%s goes back to the first page, so the matches are not past the end",
      async (_name, applyFilter) => {
        renderScreen();
        await screen.findByText("Ada");
        await userEvent.click(screen.getByRole("button", { name: "next" }));
        await screen.findByText("Alan");

        await applyFilter();

        expect(await screen.findByText("Grace")).toBeInTheDocument();
        expect(screen.queryByText("Alan")).not.toBeInTheDocument();
        expect(lastRead()).toContain("startingRecNo=1&");
      },
    );

    it.each(FILTERS)(
      "%s clears the ticked rows, so a user it hides cannot be acted on",
      async (_name, applyFilter) => {
        renderScreen();
        await userEvent.click((await screen.findByText("Ada")).closest("tr"));
        expect(
          screen.getByRole("button", { name: "Deactivate" }),
        ).toBeEnabled();

        await applyFilter();

        await waitFor(() =>
          expect(screen.queryByText("Ada")).not.toBeInTheDocument(),
        );
        expect(screen.getByText("Grace")).toBeInTheDocument();
        expect(screen.getByRole("button", { name: "Modify" })).toBeDisabled();
        expect(
          screen.getByRole("button", { name: "Deactivate" }),
        ).toBeDisabled();
      },
    );

    it("unticks a user who is gone when the list is read again", async () => {
      const client = createQueryClient();
      renderScreen(client);
      await userEvent.click((await screen.findByText("Ada")).closest("tr"));
      await userEvent.click(screen.getByText("Grace").closest("tr"));

      listed = everyone.filter((item) => item.firstName !== "Ada");
      await act(() => client.invalidateQueries());

      await waitFor(() =>
        expect(screen.queryByText("Ada")).not.toBeInTheDocument(),
      );
      // Grace is still listed and still ticked, now on her own.
      await waitFor(() =>
        expect(screen.getByRole("button", { name: "Modify" })).toBeEnabled(),
      );
      await userEvent.click(screen.getByRole("button", { name: "Deactivate" }));
      expect(postToOpenElisServerJsonResponse.mock.calls[0][0]).toContain(
        "ID=2&",
      );
    });
  });
});
