/**
 * Adding, editing and deactivating a dictionary entry used to reload the
 * document, which is how the table stopped showing stale data. Removing the
 * reload without a replacement left the old rows on screen after a
 * successful write.
 */
import React from "react";
import { fireEvent, render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { waitFor } from "@testing-library/dom";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { MemoryRouter } from "react-router-dom";
import { beforeEach, describe, expect, it, vi } from "vitest";
import messages from "../../../languages/en.json";
import {
  getFromOpenElisServer,
  postToOpenElisServer,
  postToOpenElisServerFullResponse,
} from "../../utils/Utils";
import { ConfigurationContext, NotificationContext } from "../../layout/Layout";
import DictionaryManagement from "./DictionaryManagement";

vi.mock("../../utils/Utils", async (importOriginal) => {
  const actual = await importOriginal();
  return {
    ...actual,
    getFromOpenElisServer: vi.fn(),
    postToOpenElisServer: vi.fn(),
    postToOpenElisServerFullResponse: vi.fn(),
  };
});

const entry = (id, dictEntry, isActive = "Y") => ({
  id: String(id),
  dictEntry,
  localAbbreviation: "",
  isActive,
  loincCode: "",
  dictionaryCategory: { categoryName: "General" },
  lastupdated: "2026-01-01",
});

/** What the server would answer the menu's browse read right now. */
let menuList;

const renderScreen = () =>
  render(
    <MemoryRouter>
      <ConfigurationContext.Provider
        value={{ configurationProperties: {}, reloadConfiguration: vi.fn() }}
      >
        <NotificationContext.Provider
          value={{
            notificationVisible: false,
            setNotificationVisible: vi.fn(),
            addNotification: vi.fn(),
          }}
        >
          <IntlProvider locale="en" messages={messages}>
            <DictionaryManagement />
          </IntlProvider>
        </NotificationContext.Provider>
      </ConfigurationContext.Provider>
    </MemoryRouter>,
  );

describe("Dictionary menu refresh", () => {
  beforeEach(() => {
    menuList = { menuList: [entry(1, "Entry A")] };
    getFromOpenElisServer.mockReset();
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url.startsWith("/rest/DictionaryMenu")) return callback(menuList);
      if (url.startsWith("/rest/SearchDictionaryMenu"))
        return callback(menuList);
      if (url === "/rest/dictionary-categories")
        return callback([
          { id: "5", description: "General", categoryName: "General" },
        ]);
      return callback([]);
    });
    postToOpenElisServer.mockReset();
    postToOpenElisServerFullResponse.mockReset();
  });

  it("stops showing a deactivated entry after the write, without a page load", async () => {
    renderScreen();
    await screen.findByText("Entry A");

    fireEvent.click(screen.getByLabelText("Select row"));
    // Only the server knows Entry A is gone now.
    menuList = { menuList: [] };
    postToOpenElisServer.mockImplementation((url, body, callback) =>
      callback("200"),
    );
    fireEvent.click(document.querySelector('[data-cy="deactivateButton"]'));

    await waitFor(() =>
      expect(screen.queryByText("Entry A")).not.toBeInTheDocument(),
    );
    expect(
      document.querySelector('[data-cy="deactivateButton"]'),
    ).toBeDisabled();
    expect(document.querySelector('[data-cy="modifyButton"]')).toBeDisabled();
    fireEvent.click(document.querySelector('[data-cy="deactivateButton"]'));
    expect(postToOpenElisServer).toHaveBeenCalledOnce();
  });

  it("does not bring a deleted search result back when search is cleared", async () => {
    renderScreen();
    await screen.findByText("Entry A");
    fireEvent.change(screen.getByRole("searchbox"), {
      target: { value: "Entry" },
    });
    fireEvent.click(screen.getByLabelText("Select row"));
    menuList = { menuList: [] };
    postToOpenElisServer.mockImplementation((url, body, callback) =>
      callback("200"),
    );
    fireEvent.click(document.querySelector('[data-cy="deactivateButton"]'));
    await waitFor(() =>
      expect(screen.queryByText("Entry A")).not.toBeInTheDocument(),
    );
    fireEvent.change(screen.getByRole("searchbox"), { target: { value: "" } });
    await waitFor(() =>
      expect(screen.queryByText("Entry A")).not.toBeInTheDocument(),
    );
    expect(getFromOpenElisServer.mock.calls.at(-1)[0]).toContain(
      "/rest/DictionaryMenu?",
    );
  });

  it("shows a newly added entry after the save, without a page load", async () => {
    renderScreen();
    await screen.findByText("Entry A");

    fireEvent.click(document.querySelector('[data-cy="addButton"]'));
    const dialog = screen.getByRole("dialog");
    fireEvent.change(document.getElementById("dictEntry"), {
      target: { value: "Entry B" },
    });
    fireEvent.change(document.getElementById("localAbbrev"), {
      target: { value: "EB" },
    });
    await userEvent.type(
      within(dialog).getByRole("combobox", { name: /Dictionary Category/ }),
      "Gen",
    );
    await userEvent.click(screen.getByRole("option", { name: "General" }));
    await userEvent.click(
      within(dialog).getByRole("combobox", { name: /Is Active/ }),
    );
    await userEvent.click(screen.getByRole("option", { name: "Y" }));

    // Only the server knows about Entry B.
    menuList = { menuList: [entry(1, "Entry A"), entry(2, "Entry B")] };
    postToOpenElisServerFullResponse.mockImplementation((url, body, callback) =>
      callback({ status: "201" }),
    );
    fireEvent.click(within(dialog).getByText("Add"));

    await waitFor(() =>
      expect(screen.queryByText("Entry B")).toBeInTheDocument(),
    );
  });

  it("marks the entry and abbreviation required and will not send them blank", async () => {
    renderScreen();
    await screen.findByText("Entry A");

    fireEvent.click(document.querySelector('[data-cy="addButton"]'));
    const dialog = screen.getByRole("dialog");

    expect(document.getElementById("localAbbrev")).toHaveAttribute(
      "aria-required",
      "true",
    );
    expect(
      within(dialog).queryByText("Enter a local abbreviation."),
    ).not.toBeInTheDocument();
    fireEvent.focusOut(document.getElementById("localAbbrev"));
    expect(
      within(dialog).getByText("Enter a local abbreviation."),
    ).toBeInTheDocument();
    expect(within(dialog).getByRole("button", { name: "Add" })).toBeDisabled();
    fireEvent.click(within(dialog).getByRole("button", { name: "Add" }));
    expect(postToOpenElisServerFullResponse).not.toHaveBeenCalled();
  });
});

describe("Dictionary menu deactivate gate", () => {
  const deactivateButton = () =>
    document.querySelector('[data-cy="deactivateButton"]');
  const selectRowOf = (name) =>
    fireEvent.click(
      within(screen.getByText(name).closest("tr")).getByLabelText("Select row"),
    );

  beforeEach(() => {
    menuList = {
      menuList: [entry(1, "Entry A"), entry(2, "Entry Retired", "N")],
    };
    getFromOpenElisServer.mockReset();
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url.startsWith("/rest/DictionaryMenu")) return callback(menuList);
      if (url.startsWith("/rest/SearchDictionaryMenu"))
        return callback(menuList);
      return callback([]);
    });
    postToOpenElisServer.mockReset();
    postToOpenElisServer.mockImplementation((url, body, callback) =>
      callback("200"),
    );
  });

  it("keeps Deactivate disabled when only an inactive row is selected", async () => {
    renderScreen();
    await screen.findByText("Entry Retired");

    selectRowOf("Entry Retired");

    expect(deactivateButton()).toBeDisabled();
    fireEvent.click(deactivateButton());
    expect(postToOpenElisServer).not.toHaveBeenCalled();
  });

  it("enables Deactivate when an active row is selected", async () => {
    renderScreen();
    await screen.findByText("Entry A");

    selectRowOf("Entry A");

    expect(deactivateButton()).toBeEnabled();
  });

  it("sends only the active ids when active and inactive rows are selected", async () => {
    renderScreen();
    await screen.findByText("Entry A");

    selectRowOf("Entry A");
    selectRowOf("Entry Retired");
    fireEvent.click(deactivateButton());

    expect(postToOpenElisServer).toHaveBeenCalledOnce();
    expect(postToOpenElisServer.mock.calls[0][0]).toBe(
      "/rest/DeleteDictionary?ID=1",
    );
  });

  it("keeps Deactivate disabled on a search result deactivated a moment ago", async () => {
    renderScreen();
    await screen.findByText("Entry A");
    fireEvent.change(screen.getByRole("searchbox"), {
      target: { value: "Entry" },
    });
    selectRowOf("Entry A");
    // The search reread knows Entry A is inactive; the browse copy does not.
    menuList = { menuList: [entry(1, "Entry A", "N")] };
    fireEvent.click(deactivateButton());
    await waitFor(() => expect(deactivateButton()).toBeDisabled());

    selectRowOf("Entry A");

    expect(deactivateButton()).toBeDisabled();
    fireEvent.click(deactivateButton());
    expect(postToOpenElisServer).toHaveBeenCalledOnce();
  });

  it("clears the selection when the search query changes so Modify cannot open a hidden row", async () => {
    const modifyButton = () =>
      document.querySelector('[data-cy="modifyButton"]');
    menuList = { menuList: [entry(1, "Entry A"), entry(2, "Entry B")] };
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url.startsWith("/rest/DictionaryMenu")) return callback(menuList);
      if (url.startsWith("/rest/SearchDictionaryMenu")) {
        const searchString = new URL(url, "http://localhost").searchParams.get(
          "searchString",
        );
        return callback({
          menuList:
            searchString === "Entry B"
              ? [entry(2, "Entry B")]
              : menuList.menuList,
        });
      }
      if (url === "/rest/dictionary-categories") return callback([]);
      return callback([]);
    });

    renderScreen();
    await screen.findByText("Entry A");

    selectRowOf("Entry A");
    expect(modifyButton()).toBeEnabled();
    expect(deactivateButton()).toBeEnabled();

    fireEvent.change(screen.getByRole("searchbox"), {
      target: { value: "Entry B" },
    });
    await waitFor(() =>
      expect(screen.queryByText("Entry A")).not.toBeInTheDocument(),
    );
    expect(screen.getByText("Entry B")).toBeInTheDocument();
    expect(modifyButton()).toBeDisabled();
    expect(deactivateButton()).toBeDisabled();

    fireEvent.click(modifyButton());
    expect(
      getFromOpenElisServer.mock.calls.some(([url]) =>
        url.startsWith("/rest/Dictionary?"),
      ),
    ).toBe(false);

    // Selecting a visible row after searching must not carry over the old row.
    selectRowOf("Entry B");
    fireEvent.click(deactivateButton());
    expect(postToOpenElisServer).toHaveBeenCalledOnce();
    expect(postToOpenElisServer.mock.calls[0][0]).toBe(
      "/rest/DeleteDictionary?ID=2",
    );
  });
});
