import React, { useState } from "react";
import { act, fireEvent, render, screen, within } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import userEvent from "@testing-library/user-event";
import { IntlProvider } from "react-intl";
import { MemoryRouter, Route } from "react-router-dom";
import { QueryClientProvider } from "@tanstack/react-query";
import { beforeAll, beforeEach, describe, expect, it, vi } from "vitest";
import {
  loadMessagesForLocale,
  resolveMessagesForLocale,
} from "../../../../languages";
import messages from "../../../../languages/en.json";
import {
  getFromOpenElisServer,
  postToOpenElisServerJsonResponse,
} from "../../../utils/Utils";
import { createQueryClient } from "../../../utils/queryClient";
import {
  NotificationContext,
  ConfigurationContext,
} from "../../../layout/Layout";
import { useNotificationList } from "../../../layout/notificationList";
import UserAddModify from "../UserAddModify";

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
    postToOpenElisServerJsonResponse: vi.fn(),
  };
});

const HEMATOLOGY = "36";
const BIOCHEMISTRY = "56";
const VALIDATION = "10";
const RECEPTION = "4";

// Mirrors what GET /rest/UnifiedSystemUser returns for an existing user whose
// only lab unit grant is Validation on Hematology.
const user = (loginName, selectedTestSectionLabUnits = {}) => ({
  systemUser: { id: "5", loginName, firstName: "Ada", lastName: "Lovelace" },
  systemUserId: "5",
  loginUserId: "5",
  userLoginName: loginName,
  userFirstName: "Ada",
  userLastName: "Lovelace",
  userPassword: "@@@@@@@@@",
  confirmPassword: "@@@@@@@@@",
  expirationDate: "01/01/2035",
  timeout: "480",
  accountActive: "Y",
  accountDisabled: "N",
  accountLocked: "N",
  allowCopyUserRoles: "N",
  selectedRoles: [],
  globalRoles: [],
  labUnitRoles: [
    { elementID: "4", roleId: RECEPTION, roleName: "Reception" },
    { elementID: "7", roleId: VALIDATION, roleName: "Validation" },
  ],
  testSections: [
    { id: HEMATOLOGY, value: "Hematology" },
    { id: BIOCHEMISTRY, value: "Biochemistry" },
  ],
  selectedTestSectionLabUnits,
});

const rowSelect = (key) => document.getElementById(`select-${key}`);

const REGIONAL_ENGLISH = ["en", "en-US", "en-GB", "en-PG", "en-LK"];

describe("UserAddModify", () => {
  // Each regional bundle is a separate chunk the app downloads on demand.
  beforeAll(() => Promise.all(REGIONAL_ENGLISH.map(loadMessagesForLocale)));

  let assign;
  let addNotification;
  let configurationProperties;
  let queue;
  let routerHistory;

  const MockNotices = ({ children }) => (
    <NotificationContext.Provider
      value={{
        notificationVisible: false,
        setNotificationVisible: vi.fn(),
        addNotification,
        removeNotification: vi.fn(),
      }}
    >
      {children}
    </NotificationContext.Provider>
  );

  /** The page's own notification queue, for checks on what stays queued. */
  const QueuedNotices = ({ children }) => {
    const list = useNotificationList();
    const [visible, setVisible] = useState(false);
    queue = list;
    return (
      <NotificationContext.Provider
        value={{
          ...list,
          notificationVisible: visible,
          setNotificationVisible: setVisible,
        }}
      >
        {children}
      </NotificationContext.Provider>
    );
  };

  const renderAt = (
    path,
    client = createQueryClient(),
    locale = "en",
    Notices = MockNotices,
  ) =>
    render(
      <MemoryRouter initialEntries={[path]}>
        <IntlProvider
          locale={locale}
          messages={resolveMessagesForLocale(locale).messages}
        >
          <QueryClientProvider client={client}>
            <ConfigurationContext.Provider
              value={{
                reloadConfiguration: vi.fn(),
                configurationProperties,
              }}
            >
              <Notices>
                <Route path="/MasterListsPage/userManagement/:ID?">
                  <UserAddModify />
                </Route>
                <Route path="/MasterListsPage/userEdit">
                  <UserAddModify />
                </Route>
                <Route exact path="/MasterListsPage/userManagement">
                  <div>user list</div>
                </Route>
                <Route
                  render={({ history }) => {
                    routerHistory = history;
                    return null;
                  }}
                />
              </Notices>
            </ConfigurationContext.Provider>
          </QueryClientProvider>
        </IntlProvider>
      </MemoryRouter>,
    );

  const renderExisting = (loginName, grants, Notices = MockNotices) => {
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url.startsWith("/rest/UnifiedSystemUser"))
        return callback(user(loginName, grants));
      if (url.startsWith("/rest/users")) return callback([]);
      return callback(undefined);
    });
    return renderAt(
      "/MasterListsPage/userEdit?ID=5-5&startingRecNo=1",
      createQueryClient(),
      "en",
      Notices,
    );
  };

  beforeEach(() => {
    getFromOpenElisServer.mockReset();
    postToOpenElisServerJsonResponse.mockReset();
    addNotification = vi.fn();
    configurationProperties = {};
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url.startsWith("/rest/UnifiedSystemUser"))
        return callback(user("ada"));
      if (url.startsWith("/rest/users")) return callback([]);
      return callback(undefined);
    });
    assign = vi.fn();
    Object.defineProperty(window, "location", {
      configurable: true,
      value: { ...window.location, reload: vi.fn(), assign },
    });
  });

  it.each(REGIONAL_ENGLISH)(
    "explains unfiltered CSV access in %s without stale administrator-only guidance",
    async (locale) => {
      renderAt("/MasterListsPage/userEdit", createQueryClient(), locale);
      // Expected text comes from the locale's own bundle so Transifex wording
      // changes don't break the test; what matters is that the current key is
      // rendered rather than a stale one. The instructions are sibling text
      // nodes separated by <br>s, so match on content rather than an element.
      const expected =
        resolveMessagesForLocale(locale).messages[
          "systemuserrole.instruction.labUnitRoles"
        ];
      expect(expected).toBeTruthy();
      await waitFor(() =>
        expect(document.body).toHaveTextContent(expected, {
          normalizeWhitespace: true,
        }),
      );
      expect(
        screen.queryByText(
          /CSV export only Availbale for Global Administrators/,
        ),
      ).not.toBeInTheDocument();
    },
  );

  it("goes back to the user list without leaving the app", async () => {
    renderAt("/MasterListsPage/userManagement/5");
    await waitFor(() =>
      expect(screen.getByRole("button", { name: "Exit" })).toBeInTheDocument(),
    );

    await userEvent.click(screen.getByRole("button", { name: "Exit" }));

    expect(await screen.findByText("user list")).toBeInTheDocument();
    // Leaving used to download the whole app again to reach a route the router
    // already serves.
    expect(assign).not.toHaveBeenCalled();
  });

  describe("lab unit rows", () => {
    it("shows the stored lab unit, not the first option", async () => {
      renderExisting("qa_heme", { [HEMATOLOGY]: [VALIDATION] });

      await waitFor(() => expect(rowSelect(HEMATOLOGY)).not.toBeNull());

      // The row's <select> used to be uncontrolled and stranded on option 0
      // ("All Lab Units") because its options arrive after first mount.
      await waitFor(() =>
        expect(rowSelect(HEMATOLOGY)).toHaveValue(HEMATOLOGY),
      );
      expect(
        within(rowSelect(HEMATOLOGY)).getByRole("option", {
          name: "Hematology",
        }).selected,
      ).toBe(true);
    });

    it("keeps the role checkboxes of rows copied with Apply controlled", async () => {
      let grants = {};
      getFromOpenElisServer.mockImplementation((url, callback) => {
        if (url.startsWith("/rest/UnifiedSystemUser"))
          return callback(user("qa_target", grants));
        if (url.startsWith("/rest/users"))
          return callback([{ id: "9", value: "Source,Grace" }]);
        return callback(undefined);
      });
      postToOpenElisServerJsonResponse.mockImplementation((url, body, cb) => {
        grants = { [HEMATOLOGY]: [VALIDATION] };
        cb({ forward: "redirect:/UnifiedSystemUser" });
      });
      const consoleError = vi
        .spyOn(console, "error")
        .mockImplementation(() => {});
      try {
        renderAt("/MasterListsPage/userEdit?ID=5-5&startingRecNo=1");
        await waitFor(() =>
          expect(document.getElementById("login-name")).toHaveValue(
            "qa_target",
          ),
        );

        await userEvent.type(
          document.getElementById("copy-permissions"),
          "Source",
        );
        await userEvent.click(await screen.findByText("Source,Grace"));
        await userEvent.click(screen.getByRole("button", { name: "Apply" }));

        await waitFor(() =>
          expect(rowSelect(HEMATOLOGY)).toHaveValue(HEMATOLOGY),
        );
        expect(document.getElementById(`7-${HEMATOLOGY}`)).toBeChecked();
        expect(document.getElementById(`4-${HEMATOLOGY}`)).not.toBeChecked();
        // The re-read lists the copied rows one render before their grants;
        // a checkbox given `checked={undefined}` there turns uncontrolled,
        // then controlled.
        expect(
          consoleError.mock.calls.filter(([message]) =>
            String(message).includes("uncontrolled input to be controlled"),
          ),
        ).toEqual([]);
      } finally {
        consoleError.mockRestore();
      }
    });

    it("never adds an All Lab Units row from Add New Permission", async () => {
      renderExisting("qa_heme", { [HEMATOLOGY]: [VALIDATION] });
      await waitFor(() =>
        expect(rowSelect(HEMATOLOGY)).toHaveValue(HEMATOLOGY),
      );

      await userEvent.click(
        screen.getByRole("button", { name: "Add New Permission" }),
      );

      await waitFor(() => expect(rowSelect(BIOCHEMISTRY)).not.toBeNull());
      expect(rowSelect(BIOCHEMISTRY)).toHaveValue(BIOCHEMISTRY);
      expect(rowSelect("AllLabUnits")).toBeNull();
    });

    it("asks before All Lab Units replaces scoped grants, and cancel keeps them", async () => {
      renderExisting("qa_heme", {
        [HEMATOLOGY]: [VALIDATION],
        [BIOCHEMISTRY]: [],
      });
      await waitFor(() =>
        expect(rowSelect(HEMATOLOGY)).toHaveValue(HEMATOLOGY),
      );

      await userEvent.selectOptions(rowSelect(BIOCHEMISTRY), "AllLabUnits");

      const dialog = await screen.findByRole("dialog", {
        name: /Replace lab unit permissions\?/,
      });
      expect(within(dialog).getByText("Hematology: Validation")).toBeVisible();
      expect(rowSelect(HEMATOLOGY)).toHaveValue(HEMATOLOGY);
      expect(rowSelect(BIOCHEMISTRY)).toHaveValue(BIOCHEMISTRY);

      await userEvent.click(
        within(dialog).getByRole("button", { name: /Cancel/ }),
      );

      await waitFor(() =>
        expect(
          screen.queryByText("Hematology: Validation"),
        ).not.toBeInTheDocument(),
      );
      expect(rowSelect(HEMATOLOGY)).toHaveValue(HEMATOLOGY);
      expect(rowSelect(BIOCHEMISTRY)).toHaveValue(BIOCHEMISTRY);
      expect(rowSelect("AllLabUnits")).toBeNull();
    });

    it("collapses to a single All Lab Units row once confirmed", async () => {
      renderExisting("qa_heme", {
        [HEMATOLOGY]: [VALIDATION],
        [BIOCHEMISTRY]: [],
      });
      await waitFor(() =>
        expect(rowSelect(HEMATOLOGY)).toHaveValue(HEMATOLOGY),
      );

      await userEvent.selectOptions(rowSelect(BIOCHEMISTRY), "AllLabUnits");
      const dialog = await screen.findByRole("dialog", {
        name: /Replace lab unit permissions\?/,
      });
      await userEvent.click(
        within(dialog).getByRole("button", { name: /Replace permissions/ }),
      );

      await waitFor(() => expect(rowSelect("AllLabUnits")).not.toBeNull());
      expect(rowSelect("AllLabUnits")).toHaveValue("AllLabUnits");
      expect(rowSelect(HEMATOLOGY)).toBeNull();
      expect(rowSelect(BIOCHEMISTRY)).toBeNull();
      expect(
        screen.getByRole("button", { name: "Add New Permission" }),
      ).toBeDisabled();
    });

    it("switches to All Lab Units directly when nothing scoped would be lost", async () => {
      renderExisting("qa_heme", { [HEMATOLOGY]: [VALIDATION] });
      await waitFor(() =>
        expect(rowSelect(HEMATOLOGY)).toHaveValue(HEMATOLOGY),
      );

      await userEvent.selectOptions(rowSelect(HEMATOLOGY), "AllLabUnits");

      await waitFor(() => expect(rowSelect("AllLabUnits")).not.toBeNull());
      // Carbon keeps a closed Modal in the DOM; visibility is the signal.
      expect(document.querySelector(".cds--modal.is-visible")).toBeNull();
      expect(rowSelect(HEMATOLOGY)).toBeNull();
    });

    describe("All Permissions", () => {
      // The lab unit offers a role outside the four ids the checkbox used to
      // hardcode, and is not offered two of them.
      const DATA_MANAGER = "12";
      const offered = [
        { elementID: "4", roleId: RECEPTION, roleName: "Reception" },
        { elementID: "7", roleId: VALIDATION, roleName: "Validation" },
        { elementID: "12", roleId: DATA_MANAGER, roleName: "Data Manager" },
      ];
      const allPermissions = () =>
        document.getElementById(`all-permissions-${HEMATOLOGY}`);
      const roleBox = (elementID) =>
        document.getElementById(`${elementID}-${HEMATOLOGY}`);
      const offeredBoxes = () => offered.map((role) => roleBox(role.elementID));

      const renderOffering = async (grants, labUnitRoles = offered) => {
        getFromOpenElisServer.mockImplementation((url, callback) => {
          if (url.startsWith("/rest/UnifiedSystemUser"))
            return callback({ ...user("qa_heme", grants), labUnitRoles });
          if (url.startsWith("/rest/users")) return callback([]);
          return callback(undefined);
        });
        renderAt("/MasterListsPage/userEdit?ID=5-5&startingRecNo=1");
        await waitFor(() => expect(allPermissions()).not.toBeNull());
      };

      it("selects every role the lab unit offers", async () => {
        await renderOffering({ [HEMATOLOGY]: [] });

        await userEvent.click(allPermissions());

        offeredBoxes().forEach((box) => expect(box).toBeChecked());
        expect(allPermissions()).toBeChecked();
      });

      it("keeps the roles already selected while adding the missing ones", async () => {
        await renderOffering({ [HEMATOLOGY]: [DATA_MANAGER] });

        await userEvent.click(allPermissions());

        offeredBoxes().forEach((box) => expect(box).toBeChecked());
      });

      it("stays unticked while any offered role is unselected", async () => {
        await renderOffering({ [HEMATOLOGY]: ["4", "5", "7", "10"] });

        expect(roleBox("4")).toBeChecked();
        expect(roleBox("12")).not.toBeChecked();
        expect(allPermissions()).not.toBeChecked();
      });

      it("clears every offered role when it is unticked", async () => {
        await renderOffering({
          [HEMATOLOGY]: offered.map((role) => role.roleId),
        });
        await waitFor(() => expect(allPermissions()).toBeChecked());

        await userEvent.click(allPermissions());

        offeredBoxes().forEach((box) => expect(box).not.toBeChecked());
        expect(allPermissions()).not.toBeChecked();
      });

      it("stays unticked when the lab unit offers no roles", async () => {
        await renderOffering({ [HEMATOLOGY]: [] }, []);

        expect(allPermissions()).not.toBeChecked();
      });
    });
  });

  it("says the user could not be found instead of showing an empty form", async () => {
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url.startsWith("/rest/UnifiedSystemUser")) return callback(undefined);
      if (url.startsWith("/rest/users")) return callback([]);
      return callback(undefined);
    });
    renderAt("/MasterListsPage/userEdit?ID=999-888&startingRecNo=1");

    expect(
      await screen.findByTestId("user-not-found", {}, { timeout: 10000 }),
    ).toHaveTextContent("This user could not be found.");
    expect(document.getElementById("login-name")).toBeNull();
  });

  describe("login name", () => {
    it("accepts a stored login name with an underscore", async () => {
      renderExisting("qa_recept", {});

      await waitFor(() =>
        expect(document.getElementById("login-name")).toHaveValue("qa_recept"),
      );

      expect(document.getElementById("login-name")).not.toHaveAttribute(
        "aria-invalid",
        "true",
      );
    });

    it("explains why a login name is invalid", async () => {
      renderExisting("qa_recept", {});
      await waitFor(() =>
        expect(document.getElementById("login-name")).toHaveValue("qa_recept"),
      );

      await userEvent.type(document.getElementById("login-name"), "1");

      expect(document.getElementById("login-name")).toHaveAttribute(
        "aria-invalid",
        "true",
      );
      expect(
        screen.getByText(
          "Login name may only contain: a-z àâçéèêëîïôûùüÿñæœ . _ @ - and spaces.",
        ),
      ).toBeVisible();
    });

    /**
     * OGC-1786: the box changed what the admin typed (a space vanished as it
     * was typed, a long paste was cut to 30 characters) and never said what a
     * login may hold, so the login handed to the user could differ from the
     * one saved.
     */
    const loginName = () => document.getElementById("login-name");
    const openWithLogin = async () => {
      renderExisting("qa_heme", { [HEMATOLOGY]: [VALIDATION] });
      await waitFor(() =>
        expect(rowSelect(HEMATOLOGY)).toHaveValue(HEMATOLOGY),
      );
      await userEvent.clear(loginName());
    };

    it("keeps a space typed inside the login name (OGC-1786)", async () => {
      await openWithLogin();

      await userEvent.type(loginName(), "Amina Kato");

      expect(loginName()).toHaveValue("Amina Kato");
      expect(loginName()).not.toHaveAttribute("aria-invalid", "true");
    });

    it("saves the login exactly as shown, trimmed only when the admin leaves the box (OGC-1786)", async () => {
      postToOpenElisServerJsonResponse.mockImplementation((url, body, cb) =>
        cb({ forward: "redirect:/UnifiedSystemUser" }),
      );
      await openWithLogin();

      await userEvent.type(loginName(), " Amina Kato ");
      await userEvent.tab();

      expect(loginName()).toHaveValue("Amina Kato");
      await userEvent.click(screen.getByRole("button", { name: "Save" }));
      const body = JSON.parse(
        postToOpenElisServerJsonResponse.mock.calls[0][1],
      );
      expect(body.userLoginName).toBe("Amina Kato");
    });

    it("refuses a login longer than 30 characters instead of cutting it (OGC-1786)", async () => {
      await openWithLogin();
      const tooLong = "amina.kato.laboratory.reception";

      await userEvent.type(loginName(), tooLong);

      expect(loginName()).toHaveValue(tooLong);
      expect(loginName()).toHaveAttribute("aria-invalid", "true");
      expect(
        screen.getByText(
          "Login name can be at most 30 characters; this one has 31.",
        ),
      ).toBeVisible();
      expect(screen.getByRole("button", { name: "Save" })).toBeDisabled();
    });

    const helper = (count, allowed) =>
      `${count}/30 characters. Allowed: ${allowed}. Case-sensitive: the user signs in with exactly these capitals.`;
    const SHIPPED_ALLOWED = "a-z àâçéèêëîïôûùüÿñæœ . _ @ - and spaces";

    it("says what a login may hold and that it is case-sensitive (OGC-1786)", async () => {
      await openWithLogin();

      expect(screen.getByText(helper(0, SHIPPED_ALLOWED))).toBeVisible();
    });

    it("counts the characters of the login that will be saved (OGC-1786)", async () => {
      await openWithLogin();

      await userEvent.type(loginName(), " Amina Kato ");

      expect(screen.getByText(helper(10, SHIPPED_ALLOWED))).toBeVisible();
    });

    it("takes the allowed characters from the site setting (OGC-1786)", async () => {
      configurationProperties = { USER_NAME_CHARSET: "a-z0-9._" };
      await openWithLogin();

      expect(screen.getByText(helper(0, "a-z 0-9 . _"))).toBeVisible();
      await userEvent.type(loginName(), "lab1.user");
      expect(loginName()).not.toHaveAttribute("aria-invalid", "true");

      await userEvent.clear(loginName());
      await userEvent.type(loginName(), "lab user");
      expect(loginName()).toHaveAttribute("aria-invalid", "true");
      expect(
        screen.getByText("Login name may only contain: a-z 0-9 . _."),
      ).toBeVisible();
    });

    /**
     * OGC-1786 review: Java reads an escaped character such as \_ in the
     * site setting; the browser's unicode mode refuses it, and the form used
     * to apply and name the shipped characters instead of the site's.
     */
    it("applies a site setting with an escaped character as the server does (OGC-1786)", async () => {
      configurationProperties = { USER_NAME_CHARSET: "a-z0-9 .\\_@-" };
      await openWithLogin();

      expect(
        screen.getByText(helper(0, "a-z 0-9 . _ @ - and spaces")),
      ).toBeVisible();
      await userEvent.type(loginName(), "lab_user1");
      expect(loginName()).not.toHaveAttribute("aria-invalid", "true");

      await userEvent.clear(loginName());
      await userEvent.type(loginName(), "lab#user");
      expect(loginName()).toHaveAttribute("aria-invalid", "true");
    });

    it("leaves a site setting the browser cannot read to the server (OGC-1786)", async () => {
      configurationProperties = { USER_NAME_CHARSET: "z-a" };
      await openWithLogin();

      expect(screen.getByText(helper(0, "z-a"))).toBeVisible();
      await userEvent.type(loginName(), "Amina Kato");
      expect(loginName()).not.toHaveAttribute("aria-invalid", "true");
    });

    it("names the saved login in the saved notice (OGC-1786)", async () => {
      postToOpenElisServerJsonResponse.mockImplementation((url, body, cb) =>
        cb({ forward: "redirect:/UnifiedSystemUser" }),
      );
      await openWithLogin();

      await userEvent.type(loginName(), " Amina Kato ");
      await userEvent.click(screen.getByRole("button", { name: "Save" }));

      await waitFor(() =>
        expect(addNotification).toHaveBeenCalledWith(
          expect.objectContaining({
            kind: "success",
            message: "User updated. Login name: Amina Kato",
            timeout: 0,
          }),
        ),
      );
    });
  });

  describe("password", () => {
    it("marks a password the server would refuse as invalid (OGC-1545 walk)", async () => {
      renderExisting("qa_heme", { [HEMATOLOGY]: [VALIDATION] });
      await waitFor(() =>
        expect(document.getElementById("login-password")).not.toBeNull(),
      );
      const password = document.getElementById("login-password");

      await userEvent.clear(password);
      await userEvent.type(password, "abc-def*1");
      expect(password).toHaveAttribute("data-invalid", "true");

      await userEvent.clear(password);
      await userEvent.type(password, "abc_def*1");
      expect(password).not.toHaveAttribute("data-invalid");
    });
  });

  describe("save", () => {
    const savedNotices = () =>
      queue.notifications.filter((notice) => notice.kind === "success");

    /**
     * OGC-1786 review: the saved notice stays until it is closed, so it stayed
     * queued after the dialog hid; a second save showed both, and they
     * followed the admin to the user list.
     */
    it("does not copy the permissions of a user whose name was cleared", async () => {
      getFromOpenElisServer.mockImplementation((url, callback) => {
        if (url.startsWith("/rest/UnifiedSystemUser"))
          return callback(user("qa_target", { [HEMATOLOGY]: [VALIDATION] }));
        if (url.startsWith("/rest/users"))
          return callback([{ id: "9", value: "Source,Grace" }]);
        return callback(undefined);
      });
      renderAt("/MasterListsPage/userEdit?ID=5-5&startingRecNo=1");
      await waitFor(() =>
        expect(document.getElementById("login-name")).toHaveValue("qa_target"),
      );
      const source = document.getElementById("copy-permissions");
      await userEvent.type(source, "Source");
      await userEvent.click(await screen.findByText("Source,Grace"));
      expect(screen.getByRole("button", { name: "Apply" })).toBeEnabled();
      await userEvent.clear(source);

      expect(screen.getByRole("button", { name: "Apply" })).toBeDisabled();
      await userEvent.click(screen.getByRole("button", { name: "Save" }));
      const [, body] = postToOpenElisServerJsonResponse.mock.calls[0];
      expect(JSON.parse(body)).toMatchObject({
        allowCopyUserRoles: "N",
        systemUserIdToCopy: "",
        selectedTestSectionLabUnits: { [HEMATOLOGY]: [VALIDATION] },
      });
    });

    it("keeps one saved notice when the admin saves twice (OGC-1786)", async () => {
      postToOpenElisServerJsonResponse.mockImplementation((url, body, cb) =>
        cb({ forward: "redirect:/UnifiedSystemUser" }),
      );
      renderExisting("qa_heme", { [HEMATOLOGY]: [VALIDATION] }, QueuedNotices);
      await waitFor(() =>
        expect(rowSelect(HEMATOLOGY)).toHaveValue(HEMATOLOGY),
      );

      await userEvent.click(screen.getByRole("button", { name: "Save" }));
      await waitFor(() => expect(savedNotices()).toHaveLength(1));
      await userEvent.click(screen.getByRole("button", { name: "Save" }));
      await waitFor(() =>
        expect(postToOpenElisServerJsonResponse).toHaveBeenCalledTimes(2),
      );

      expect(savedNotices()).toHaveLength(1);
    });

    /**
     * OGC-1786 review round 2: the saved notice follows the admin out of the
     * form, so the next form's save must take it back too. Kept by one form,
     * it could not: leaving and saving from a new form showed both.
     */
    it("keeps one saved notice when a new form saves after an earlier one (OGC-1786)", async () => {
      postToOpenElisServerJsonResponse.mockImplementation((url, body, cb) =>
        cb({ forward: "redirect:/UnifiedSystemUser" }),
      );
      renderExisting("qa_heme", { [HEMATOLOGY]: [VALIDATION] }, QueuedNotices);
      await waitFor(() =>
        expect(rowSelect(HEMATOLOGY)).toHaveValue(HEMATOLOGY),
      );
      await userEvent.click(screen.getByRole("button", { name: "Save" }));
      await waitFor(() => expect(savedNotices()).toHaveLength(1));

      act(() => routerHistory.push("/MasterListsPage/elsewhere"));
      expect(document.getElementById("login-name")).toBeNull();
      act(() =>
        routerHistory.push("/MasterListsPage/userEdit?ID=5-5&startingRecNo=1"),
      );
      await waitFor(() =>
        expect(rowSelect(HEMATOLOGY)).toHaveValue(HEMATOLOGY),
      );
      await userEvent.click(screen.getByRole("button", { name: "Save" }));
      await waitFor(() =>
        expect(postToOpenElisServerJsonResponse).toHaveBeenCalledTimes(2),
      );

      expect(savedNotices()).toHaveLength(1);
    });

    it("takes the saved notice back when the form hides the notices (OGC-1786)", async () => {
      postToOpenElisServerJsonResponse.mockImplementation((url, body, cb) =>
        cb({ forward: "redirect:/UnifiedSystemUser" }),
      );
      renderExisting("qa_heme", { [HEMATOLOGY]: [VALIDATION] }, QueuedNotices);
      await waitFor(() =>
        expect(rowSelect(HEMATOLOGY)).toHaveValue(HEMATOLOGY),
      );
      await userEvent.click(screen.getByRole("button", { name: "Save" }));
      await waitFor(() => expect(savedNotices()).toHaveLength(1));

      await userEvent.type(document.getElementById("login-name"), "x");

      expect(savedNotices()).toHaveLength(0);
    });

    const save = async () => {
      await userEvent.click(screen.getByRole("button", { name: "Save" }));
      await waitFor(() => expect(addNotification).toHaveBeenCalled());
      return addNotification.mock.calls[0][0];
    };

    it("says the user was updated, not added, after modifying", async () => {
      postToOpenElisServerJsonResponse.mockImplementation((url, body, cb) =>
        cb({ forward: "redirect:/UnifiedSystemUser" }),
      );
      renderExisting("qa_heme", { [HEMATOLOGY]: [VALIDATION] });
      await waitFor(() =>
        expect(rowSelect(HEMATOLOGY)).toHaveValue(HEMATOLOGY),
      );

      const notification = await save();

      expect(notification.kind).toBe("success");
      expect(notification.message).toBe("User updated. Login name: qa_heme");
    });

    it("does not report success when the server answers with the form instead of the redirect", async () => {
      postToOpenElisServerJsonResponse.mockImplementation((url, body, cb) =>
        cb({ forward: "unifiedSystemUserDefinition" }),
      );
      renderExisting("qa_heme", { [HEMATOLOGY]: [VALIDATION] });
      await waitFor(() =>
        expect(rowSelect(HEMATOLOGY)).toHaveValue(HEMATOLOGY),
      );

      const notification = await save();

      expect(notification.kind).toBe("error");
      expect(notification.message).toBe(messages["server.error.msg"]);
    });

    it("names why the server refused the save (OGC-1545)", async () => {
      postToOpenElisServerJsonResponse.mockImplementation((url, body, cb) =>
        cb({
          forward: "unifiedSystemUserDefinition",
          errorKey: "errors.loginName.duplicated",
          error:
            "Login name, qa_heme, is already in use.  Please select another.",
          statusCode: 400,
        }),
      );
      renderExisting("qa_heme", { [HEMATOLOGY]: [VALIDATION] });
      await waitFor(() =>
        expect(rowSelect(HEMATOLOGY)).toHaveValue(HEMATOLOGY),
      );

      const notification = await save();

      expect(notification.kind).toBe("error");
      expect(notification.message).toBe(
        "Login name, qa_heme, is already in use.  Please select another.",
      );
    });

    it("shows the server's charset refusal under Login Name until the login changes (OGC-1593)", async () => {
      const refusal = "Login name may only contain these characters: a-z ._@-";
      postToOpenElisServerJsonResponse.mockImplementation((url, body, cb) =>
        cb({
          forward: "unifiedSystemUserDefinition",
          errorKey: "errors.loginName.charset",
          error: refusal,
          statusCode: 400,
        }),
      );
      renderExisting("qa_heme", { [HEMATOLOGY]: [VALIDATION] });
      await waitFor(() =>
        expect(rowSelect(HEMATOLOGY)).toHaveValue(HEMATOLOGY),
      );

      const notification = await save();

      expect(notification.message).toBe(refusal);
      const login = document.getElementById("login-name");
      expect(login).toHaveAttribute("data-invalid", "true");
      expect(screen.getByText(refusal)).toBeInTheDocument();

      await userEvent.type(login, "x");
      expect(screen.queryByText(refusal)).not.toBeInTheDocument();
    });

    it("sends one save for a double click while the first is in flight (OGC-1545 review)", async () => {
      let answer;
      postToOpenElisServerJsonResponse.mockImplementation((url, body, cb) => {
        answer = cb;
      });
      renderExisting("qa_heme", { [HEMATOLOGY]: [VALIDATION] });
      await waitFor(() =>
        expect(rowSelect(HEMATOLOGY)).toHaveValue(HEMATOLOGY),
      );

      const saveButton = screen.getByRole("button", { name: "Save" });
      fireEvent.click(saveButton);
      fireEvent.click(saveButton);

      expect(postToOpenElisServerJsonResponse).toHaveBeenCalledTimes(1);
      act(() => answer({ forward: "redirect:/UnifiedSystemUser" }));
    });

    it("does not report success when the server refuses the save", async () => {
      postToOpenElisServerJsonResponse.mockImplementation((url, body, cb) =>
        cb({ error: "labUnitRoles.allLabUnitsExclusive", statusCode: 400 }),
      );
      renderExisting("qa_heme", { [HEMATOLOGY]: [VALIDATION] });
      await waitFor(() =>
        expect(rowSelect(HEMATOLOGY)).toHaveValue(HEMATOLOGY),
      );

      const notification = await save();

      expect(notification.kind).toBe("error");
      expect(notification.message).toBe(
        messages["systemuserrole.allLabUnits.exclusive.error"],
      );
    });
  });

  describe("add form", () => {
    // GET /rest/UnifiedSystemUser?ID=0 stamps systemUserLastupdated with the
    // current time, so no two reads of the blank form are equal.
    const blankUser = (stamp) => ({
      ...user(""),
      systemUserId: "",
      loginUserId: "",
      userFirstName: "",
      userLastName: "",
      userPassword: "",
      confirmPassword: "",
      systemUserLastupdated: stamp,
      selectedTestSectionLabUnits: {},
    });
    const loginNameInput = () => document.getElementById("login-name");

    it("keeps what was typed when the blank form is read again", async () => {
      let reads = 0;
      getFromOpenElisServer.mockImplementation((url, callback) => {
        if (url.startsWith("/rest/UnifiedSystemUser"))
          return callback(blankUser(++reads));
        if (url.startsWith("/rest/users")) return callback([]);
        return callback(undefined);
      });
      const client = createQueryClient();
      renderAt(
        "/MasterListsPage/userEdit?ID=0&startingRecNo=1&roleFilter=",
        client,
      );
      await waitFor(() => expect(loginNameInput()).not.toBeNull());
      await waitFor(() => expect(reads).toBe(1));

      await userEvent.type(loginNameInput(), "wil");
      expect(loginNameInput()).toHaveValue("wil");

      // Opening the form from the list serves the cached payload and reads it
      // again; that second read used to land mid-typing and replace every field.
      await act(async () => {
        await client.refetchQueries();
        await new Promise((resolve) => setTimeout(resolve, 0));
      });

      expect(reads).toBe(2);
      expect(loginNameInput()).toHaveValue("wil");
    });
  });

  describe("reopening and reactivating", () => {
    const firstNameInput = () => document.getElementById("first-name");
    const saveButton = () => screen.getByRole("button", { name: "Save" });

    it("seeds a reopened user from a fresh read and keeps Save enabled", async () => {
      let firstName = "Ada";
      getFromOpenElisServer.mockImplementation((url, callback) => {
        if (url.startsWith("/rest/UnifiedSystemUser"))
          return callback({ ...user("ada"), userFirstName: firstName });
        if (url.startsWith("/rest/users")) return callback([]);
        return callback(undefined);
      });
      const client = createQueryClient();
      const firstVisit = renderAt(
        "/MasterListsPage/userEdit?ID=5-5&startingRecNo=1",
        client,
      );
      await waitFor(() => expect(firstNameInput()).toHaveValue("Ada"));
      expect(saveButton()).toBeEnabled();
      firstVisit.unmount();

      // Another session renames the user; the list's Modify mounts the form
      // again on the same cache.
      firstName = "Grace";
      renderAt("/MasterListsPage/userEdit?ID=5-5&startingRecNo=1", client);

      await waitFor(() => expect(firstNameInput()).toHaveValue("Grace"));
      expect(saveButton()).toBeEnabled();
    });

    it("lets a deactivated user be reactivated without retyping the names", async () => {
      // Deactivation deletes the login row, so the payload carries the names
      // but no login id, login name or password.
      getFromOpenElisServer.mockImplementation((url, callback) => {
        if (url.startsWith("/rest/UnifiedSystemUser"))
          return callback({
            ...user("ada"),
            loginUserId: "",
            userLoginName: "",
            userPassword: "",
            confirmPassword: "",
            accountActive: "N",
          });
        if (url.startsWith("/rest/users")) return callback([]);
        return callback(undefined);
      });
      renderAt("/MasterListsPage/userEdit?ID=5-0&startingRecNo=1");
      await waitFor(() => expect(firstNameInput()).toHaveValue("Ada"));
      expect(saveButton()).toBeDisabled();

      await userEvent.type(document.getElementById("login-name"), "ada");
      await userEvent.type(
        document.getElementById("login-password"),
        "Password**",
      );
      await userEvent.type(
        document.getElementById("login-repeat-password"),
        "Password**",
      );

      await waitFor(() => expect(saveButton()).toBeEnabled());
    });
  });
});
