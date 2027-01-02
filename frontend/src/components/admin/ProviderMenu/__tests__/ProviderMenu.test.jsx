import React from "react";
import { render, screen, fireEvent, within } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import userEvent from "@testing-library/user-event";
import { IntlProvider } from "react-intl";
import { MemoryRouter } from "react-router-dom";
import { QueryClientProvider } from "@tanstack/react-query";
import { beforeEach, describe, expect, it, vi } from "vitest";
import messages from "../../../../languages/en.json";
import {
  getFromOpenElisServer,
  postToOpenElisServerFullResponse,
} from "../../../utils/Utils";
import { createQueryClient } from "../../../utils/queryClient";
import {
  NotificationContext,
  ConfigurationContext,
} from "../../../layout/Layout";
import ProviderMenu from "../ProviderMenu";

vi.mock("../../../utils/Utils", async () => {
  const actual = await vi.importActual("../../../utils/Utils");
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
    postToOpenElisServerFullResponse: vi.fn(),
  };
});

const providers = (lastNames) => ({
  providers: lastNames.map((lastName, index) => ({
    id: String(index + 1),
    fhirUuid: `uuid-${index + 1}`,
    active: true,
    deactivated: false,
    person: {
      lastName,
      firstName: "Ada",
      workPhone: "555",
      fax: "",
      email: "",
    },
  })),
  fromRecordCount: "1",
  toRecordCount: String(lastNames.length),
  totalRecordCount: String(lastNames.length),
});

describe("ProviderMenu", () => {
  let reload;
  let onServer;
  let addNotification;

  const renderScreen = () =>
    render(
      <MemoryRouter>
        <IntlProvider locale="en" messages={messages}>
          <QueryClientProvider client={createQueryClient()}>
            <ConfigurationContext.Provider
              value={{
                reloadConfiguration: vi.fn(),
                configurationProperties: {},
              }}
            >
              <NotificationContext.Provider
                value={{
                  notificationVisible: false,
                  setNotificationVisible: vi.fn(),
                  addNotification,
                }}
              >
                <ProviderMenu />
              </NotificationContext.Provider>
            </ConfigurationContext.Provider>
          </QueryClientProvider>
        </IntlProvider>
      </MemoryRouter>,
    );

  beforeEach(() => {
    onServer = providers(["Lovelace"]);
    getFromOpenElisServer.mockReset();
    getFromOpenElisServer.mockImplementation((url, callback) =>
      url.startsWith("/rest/ProviderMenu") ||
      url.startsWith("/rest/SearchProviderMenu")
        ? callback(onServer)
        : callback(undefined),
    );
    postToOpenElisServerFullResponse.mockReset();
    addNotification = vi.fn();
    reload = vi.fn();
    Object.defineProperty(window, "location", {
      configurable: true,
      value: { ...window.location, reload, assign: vi.fn() },
    });
  });

  it("shows whether a provider is active as Yes or No, not true or false (OGC-556)", async () => {
    onServer = providers(["Lovelace", "Hopper"]);
    onServer.providers[1].active = false;
    onServer.providers[1].deactivated = true;
    renderScreen();

    const active = await screen.findByText("Lovelace");
    expect(
      within(active.closest("tr")).getByRole("cell", { name: "Yes" }),
    ).toBeInTheDocument();
    expect(
      within(screen.getByText("Hopper").closest("tr")).getByRole("cell", {
        name: "No",
      }),
    ).toBeInTheDocument();
    expect(screen.queryByRole("cell", { name: "true" })).toBeNull();
  });

  it("reads the providers once, and only the browse endpoint", async () => {
    renderScreen();

    await waitFor(() =>
      expect(screen.getByText("Lovelace")).toBeInTheDocument(),
    );
    const reads = getFromOpenElisServer.mock.calls.map(([url]) => url);
    expect(
      reads.filter((u) => u.startsWith("/rest/ProviderMenu")),
    ).toHaveLength(1);
    // Searching is a different endpoint and nothing has been searched for.
    expect(
      reads.filter((u) => u.startsWith("/rest/SearchProviderMenu")),
    ).toEqual([]);
  });

  it("reads the providers again when a write answers, not before", async () => {
    renderScreen();
    await waitFor(() =>
      expect(screen.getByText("Lovelace")).toBeInTheDocument(),
    );

    let answer;
    postToOpenElisServerFullResponse.mockImplementation(
      (url, payload, callback) => {
        answer = () => {
          onServer = providers(["Hopper"]);
          callback({ status: 200 });
        };
      },
    );

    fireEvent.click(screen.getAllByLabelText("Select row")[0]);
    await userEvent.click(screen.getByRole("button", { name: "Deactivate" }));

    // The write is still in flight: the list stands and the page is not thrown
    // away, which is what reloading straight after sending used to do.
    expect(screen.getByText("Lovelace")).toBeInTheDocument();
    expect(reload).not.toHaveBeenCalled();

    answer();
    await waitFor(() => expect(screen.getByText("Hopper")).toBeInTheDocument());
    expect(reload).not.toHaveBeenCalled();
  });

  it("clears the row selection after a deactivation, so Modify has nothing stale to open", async () => {
    renderScreen();
    await waitFor(() =>
      expect(screen.getByText("Lovelace")).toBeInTheDocument(),
    );

    fireEvent.click(screen.getAllByLabelText("Select row")[0]);
    const modifyButton = screen.getByRole("button", { name: "Modify" });
    expect(modifyButton).toBeEnabled();

    // The row is gone from the next read, the way a real deactivation leaves it.
    postToOpenElisServerFullResponse.mockImplementation(
      (url, payload, callback) => {
        onServer = providers([]);
        callback({ status: 200 });
      },
    );
    await userEvent.click(screen.getByRole("button", { name: "Deactivate" }));
    await waitFor(() =>
      expect(screen.queryByText("Lovelace")).not.toBeInTheDocument(),
    );

    // Modify used to stay enabled on the row id that no longer exists, and
    // clicking it crashed the screen looking that row up.
    expect(screen.getByRole("button", { name: "Modify" })).toBeDisabled();
  });

  // Both modals share the title state, so whichever one opens has to set it.
  // An update form that left it alone silently cleared the provider's title on
  // the next save, and an add form that left it alone inherited the last one
  // that was edited (OGC-1223).
  describe("the title on the provider forms", () => {
    const titled = () => {
      const list = providers(["Lovelace"]);
      list.providers[0].person.titleCode = "Prof";
      return list;
    };

    // The control only holds a code it has an option for, so the dictionary
    // has to answer before the form can show the provider's title.
    const serveTitles = () =>
      getFromOpenElisServer.mockImplementation((url, callback) => {
        if (url.startsWith("/rest/dictionary/categories/providerTitle")) {
          return callback([
            { code: "Dr", label: "Doctor" },
            { code: "Prof", label: "Professor" },
          ]);
        }
        return url.startsWith("/rest/ProviderMenu") ||
          url.startsWith("/rest/SearchProviderMenu")
          ? callback(onServer)
          : callback(undefined);
      });

    // Both forms are mounted at once, so each title control needs its own id;
    // they shared one and the label alone could not tell them apart.
    const titleOn = (form) =>
      document.getElementById(
        form === "update" ? "updateProviderTitle" : "providerTitle",
      );

    it("opens the update form on the provider's own title", async () => {
      onServer = titled();
      serveTitles();
      renderScreen();
      await waitFor(() =>
        expect(screen.getByText("Lovelace")).toBeInTheDocument(),
      );

      fireEvent.click(screen.getAllByLabelText("Select row")[0]);
      await userEvent.click(screen.getByRole("button", { name: "Modify" }));

      await waitFor(() => expect(titleOn("update")).toHaveValue("Prof"));
    });

    it("opens the add form with no title, even after one was edited", async () => {
      onServer = titled();
      serveTitles();
      renderScreen();
      await waitFor(() =>
        expect(screen.getByText("Lovelace")).toBeInTheDocument(),
      );

      fireEvent.click(screen.getAllByLabelText("Select row")[0]);
      await userEvent.click(screen.getByRole("button", { name: "Modify" }));
      await waitFor(() => expect(titleOn("update")).toHaveValue("Prof"));
      await userEvent.click(
        within(document.querySelector(".cds--modal.is-visible")).getByRole(
          "button",
          { name: "Cancel" },
        ),
      );

      await userEvent.click(
        screen
          .getAllByRole("button", { name: "Add" })
          .find((button) => !button.closest(".cds--modal")),
      );

      await waitFor(() => expect(titleOn("add")).toHaveValue(""));
    });
  });

  // The filter narrows the list the way a search does, so it has to leave the
  // same things behind: the page the reader was on, and the rows they ticked.
  describe("the title filter", () => {
    const PAGE = 2;
    const everyone = [
      ...Array.from({ length: 3 }, (_, index) => ({
        lastName: `Nurse${index + 1}`,
        titleCode: "RN",
      })),
      { lastName: "Lovelace", titleCode: "Prof" },
    ].map((person, index) => ({
      id: String(index + 1),
      fhirUuid: `uuid-${index + 1}`,
      active: true,
      person: { ...person, firstName: "Ada" },
    }));

    const reads = () =>
      getFromOpenElisServer.mock.calls
        .map(([url]) => url)
        .filter((url) => url.startsWith("/rest/ProviderMenu"));

    // Answers the way the endpoint does: narrow by title, then cut the page
    // that starts at startingRecNo, which is empty past the end of the list.
    beforeEach(() => {
      getFromOpenElisServer.mockImplementation((url, callback) => {
        if (url.startsWith("/rest/dictionary/categories/providerTitle")) {
          return callback([
            { code: "RN", label: "Nurse" },
            { code: "Prof", label: "Professor" },
          ]);
        }
        if (!url.startsWith("/rest/ProviderMenu")) {
          return callback(undefined);
        }
        const params = new URLSearchParams(url.split("?")[1]);
        const from = Number(params.get("startingRecNo"));
        const code = params.get("titleCode");
        const matching = everyone.filter(
          (provider) => !code || provider.person.titleCode === code,
        );
        const rows = matching.slice(from - 1, from - 1 + PAGE);
        return callback({
          providers: rows,
          fromRecordCount: String(from),
          toRecordCount: String(from + rows.length - 1),
          totalRecordCount: String(matching.length),
        });
      });
    });

    const filterBy = (label) =>
      userEvent.selectOptions(
        screen.getByLabelText(messages["provider.title.filter"]),
        label,
      );

    it("goes back to the first page, so the matches are not past the end", async () => {
      renderScreen();
      await screen.findByText("Nurse1");
      await userEvent.click(screen.getByRole("button", { name: "next" }));
      await screen.findByText("Nurse3");

      await filterBy("Professor");

      await waitFor(() =>
        expect(screen.queryByText("Nurse3")).not.toBeInTheDocument(),
      );
      expect(screen.getByText("Lovelace")).toBeInTheDocument();
      expect(reads().at(-1)).toBe(
        "/rest/ProviderMenu?startingRecNo=1&titleCode=Prof",
      );
    });

    it("clears the row selection, so no button acts on a provider out of view", async () => {
      renderScreen();
      await screen.findByText("Nurse1");
      fireEvent.click(screen.getAllByLabelText("Select row")[0]);
      expect(screen.getByRole("button", { name: "Deactivate" })).toBeEnabled();

      await filterBy("Professor");
      await screen.findByText("Lovelace");
      expect(screen.queryByText("Nurse1")).not.toBeInTheDocument();

      expect(screen.getByRole("button", { name: "Modify" })).toBeDisabled();
      expect(screen.getByRole("button", { name: "Deactivate" })).toBeDisabled();
    });
  });

  // Both forms are mounted at once. Fields that shared an id left the page
  // with duplicate ids, and a label in the update form pointed at the input of
  // the add form, so clicking it focused a field in a hidden dialog.
  describe("the ids on the provider forms", () => {
    const forms = () => [...document.querySelectorAll(".cds--modal")];
    const formTitled = (heading) =>
      forms().find((form) =>
        form.textContent.includes(
          messages[`provider.modal.${heading}.heading`],
        ),
      );

    it("gives every control in the add and update forms its own id", async () => {
      renderScreen();
      await screen.findByText("Lovelace");

      const ids = forms().flatMap((form) =>
        [...form.querySelectorAll("[id]")].map((element) => element.id),
      );
      const repeated = ids.filter((id, index) => ids.indexOf(id) !== index);

      expect(forms()).toHaveLength(2);
      expect(ids.length).toBeGreaterThan(10);
      expect(repeated).toEqual([]);
    });

    it.each(["add", "update"])(
      "points each label in the %s form at a control in that form",
      async (heading) => {
        renderScreen();
        await screen.findByText("Lovelace");

        const form = formTitled(heading);
        const labels = [...form.querySelectorAll("label[for]")];

        expect(labels.length).toBeGreaterThan(5);
        labels.forEach((label) => {
          const control = document.getElementById(label.htmlFor);
          expect(form.contains(control)).toBe(true);
        });
      },
    );
  });

  /**
   * OGC-1506 FR-B6: the provider record holds the clinician's alert address,
   * so the form must take real names and must not save a nameless provider.
   */
  describe("provider names", () => {
    const openAdd = async () => {
      renderScreen();
      await waitFor(() =>
        expect(screen.getByText("Lovelace")).toBeInTheDocument(),
      );
      await userEvent.click(
        screen
          .getAllByRole("button", { name: "Add" })
          .find((button) => !button.closest(".cds--modal")),
      );
      return document.querySelector(".cds--modal.is-visible");
    };

    it("keeps names with accents, apostrophes and hyphens as typed", async () => {
      const modal = await openAdd();

      await userEvent.type(
        within(modal).getByLabelText(messages["provider.providerLastName"]),
        "N'Diaye-Kéïta",
      );
      await userEvent.type(
        within(modal).getByLabelText(messages["provider.providerFirstName"]),
        "Hélène",
      );

      expect(
        within(modal).getByLabelText(messages["provider.providerLastName"]),
      ).toHaveValue("N'Diaye-Kéïta");
      expect(
        within(modal).getByLabelText(messages["provider.providerFirstName"]),
      ).toHaveValue("Hélène");
    });

    it("adds a provider only once both names are filled", async () => {
      const modal = await openAdd();
      const add = within(modal).getByRole("button", { name: "Add" });

      expect(add).toBeDisabled();
      await userEvent.type(
        within(modal).getByLabelText(messages["provider.providerFirstName"]),
        "Ada",
      );
      expect(add).toBeDisabled();
      await userEvent.type(
        within(modal).getByLabelText(messages["provider.providerLastName"]),
        "Lovelace",
      );
      expect(add).toBeEnabled();
    });

    it("keeps the form usable when the phone check cannot be reached", async () => {
      const modal = await openAdd();
      const phone = modal.querySelector("#telephone");

      await userEvent.type(phone, "+256 700 000 222");
      await userEvent.tab();

      await waitFor(() =>
        expect(
          getFromOpenElisServer.mock.calls.some(([url]) =>
            url.startsWith("/rest/PhoneNumberValidationProvider"),
          ),
        ).toBe(true),
      );
      expect(
        document.querySelector(".cds--modal.is-visible"),
      ).toBeInTheDocument();
      expect(phone).toHaveValue("+256 700 000 222");
      expect(phone).not.toHaveAttribute("aria-invalid", "true");
    });

    it("opens a provider stored without a first name, phone or fax, and waits for the name", async () => {
      onServer = providers(["Lovelace"]);
      delete onServer.providers[0].person.firstName;
      delete onServer.providers[0].person.workPhone;
      delete onServer.providers[0].person.fax;
      renderScreen();
      await waitFor(() =>
        expect(screen.getByText("Lovelace")).toBeInTheDocument(),
      );

      fireEvent.click(screen.getAllByLabelText("Select row")[0]);
      await userEvent.click(screen.getByRole("button", { name: "Modify" }));

      const modal = document.querySelector(".cds--modal.is-visible");
      expect(modal).toBeInTheDocument();
      expect(modal.querySelector("#updateFirstName")).toHaveValue("");
      expect(modal.querySelector("#updateTelephone")).toHaveValue("");
      expect(
        within(modal).getByRole("button", { name: "Update" }),
      ).toBeDisabled();
    });

    it("treats a provider stored without the active flag as active, and keeps them active on save", async () => {
      onServer = providers(["Lovelace"]);
      onServer.providers[0].active = false;
      onServer.providers[0].deactivated = false;
      postToOpenElisServerFullResponse.mockImplementation(
        (url, body, callback) => callback({ status: 200 }),
      );
      renderScreen();
      const row = (await screen.findByText("Lovelace")).closest("tr");
      expect(
        within(row).getByRole("cell", { name: "Yes" }),
      ).toBeInTheDocument();

      fireEvent.click(screen.getAllByLabelText("Select row")[0]);
      await userEvent.click(screen.getByRole("button", { name: "Modify" }));
      const modal = document.querySelector(".cds--modal.is-visible");
      await userEvent.click(
        within(modal).getByRole("button", { name: "Update" }),
      );

      await waitFor(() =>
        expect(postToOpenElisServerFullResponse).toHaveBeenCalled(),
      );
      const [, body] = postToOpenElisServerFullResponse.mock.calls[0];
      expect(JSON.parse(body).active).toBe(true);
    });

    it("says the save failed when the server cannot be reached", async () => {
      postToOpenElisServerFullResponse.mockImplementation(
        (url, body, callback) => callback(undefined),
      );
      const modal = await openAdd();
      await userEvent.type(
        within(modal).getByLabelText(messages["provider.providerLastName"]),
        "Lovelace",
      );
      await userEvent.type(
        within(modal).getByLabelText(messages["provider.providerFirstName"]),
        "Ada",
      );

      await userEvent.click(within(modal).getByRole("button", { name: "Add" }));

      await waitFor(() =>
        expect(addNotification).toHaveBeenCalledWith(
          expect.objectContaining({
            kind: "error",
            message: messages["server.error.msg"],
          }),
        ),
      );
    });
  });
});
