import React from "react";
import { render, screen } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import "@testing-library/jest-dom";
import userEvent from "@testing-library/user-event";
import { IntlProvider } from "react-intl";
import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import messages from "../languages/en.json";
import UserSessionDetailsContext from "../UserSessionDetailsContext";
import { ConfigurationContext, NotificationContext } from "./layout/contexts";
import ChangePassword from "./ChangePassword";

const OLD_PASSWORD = "oldPASS1!";

const renderForm = (configurationProperties = {}) =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <UserSessionDetailsContext.Provider
        value={{
          userSessionDetails: { authenticated: false },
          logout: vi.fn(),
        }}
      >
        <NotificationContext.Provider
          value={{
            notificationVisible: false,
            setNotificationVisible: vi.fn(),
            addNotification: vi.fn(),
          }}
        >
          <ConfigurationContext.Provider value={{ configurationProperties }}>
            <ChangePassword />
          </ConfigurationContext.Provider>
        </NotificationContext.Provider>
      </UserSessionDetailsContext.Provider>
    </IntlProvider>,
  );

const fillForm = async (user, newPassword, repeatedPassword) => {
  await user.type(screen.getByLabelText("Username"), "admin");
  await user.type(
    screen.getByLabelText(messages["login.login.current.password"]),
    OLD_PASSWORD,
  );
  await user.type(
    screen.getByLabelText(messages["login.login.new.password"]),
    newPassword,
  );
  const repeated = screen.getByLabelText(
    messages["login.login.repeat.password"],
  );
  await user.click(repeated);
  if (repeatedPassword) {
    await user.type(repeated, repeatedPassword);
  }
  await user.tab();
};

const errorOf = (inputId) =>
  document.getElementById(`${inputId}-error-msg`)?.textContent;

const submitButton = () =>
  screen.getByRole("button", { name: /submit/i, hidden: true });

describe("ChangePassword validation", () => {
  beforeEach(() => {
    vi.stubGlobal(
      "fetch",
      vi.fn(() => new Promise(() => {})),
    );
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  test.each([
    ["too short", "ab1!", "validation.password.minLength"],
    [
      "without a special character",
      "abcdefg",
      "validation.password.specialChar",
    ],
    [
      "with a character the server refuses",
      "abc-def1!",
      "validation.password.specialChar",
    ],
    [
      "same as the current one",
      OLD_PASSWORD,
      "validation.password.notSameAsOld",
    ],
  ])(
    "a new password %s is reported once, on the new password field",
    async (_, password, messageId) => {
      const user = userEvent.setup();
      renderForm();

      await fillForm(user, password, password);

      await waitFor(() =>
        expect(errorOf("new-password")).toBe(messages[messageId]),
      );
      expect(errorOf("repeat-new-password")).toBeUndefined();
      expect(submitButton()).toBeDisabled();
    },
  );

  test("a repeated password that differs shows the match error", async () => {
    const user = userEvent.setup();
    renderForm();

    await fillForm(user, "newPASS1!", "newPASS2!");

    await waitFor(() =>
      expect(errorOf("repeat-new-password")).toBe(
        messages["validation.password.match"],
      ),
    );
    expect(errorOf("new-password")).toBeUndefined();
    expect(submitButton()).toBeDisabled();
  });

  test("an empty repeated password shows the required error", async () => {
    const user = userEvent.setup();
    renderForm();

    await fillForm(user, "newPASS1!", "");

    await waitFor(() =>
      expect(errorOf("repeat-new-password")).toBe(
        messages["validation.field.required"],
      ),
    );
    expect(submitButton()).toBeDisabled();
  });

  test("a new password with an underscore is accepted and sent, as on the server", async () => {
    const user = userEvent.setup();
    renderForm();

    await fillForm(user, "new_PASS1!", "new_PASS1!");

    await waitFor(() => expect(submitButton()).toBeEnabled());
    expect(errorOf("new-password")).toBeUndefined();
    expect(errorOf("repeat-new-password")).toBeUndefined();

    await user.click(submitButton());

    await waitFor(() => expect(fetch).toHaveBeenCalledTimes(1));
    const sent = new URLSearchParams(fetch.mock.calls[0][1].body);
    expect(sent.get("newPassword")).toBe("new_PASS1!");
    expect(sent.get("confirmPassword")).toBe("new_PASS1!");
  });

  describe("on a MINN site", () => {
    const MINN = { PasswordRequirments: "MINN" };

    test.each([["Password1"], ["Abcdef1%"]])(
      "%s is accepted and sent, as on the server",
      async (password) => {
        const user = userEvent.setup();
        renderForm(MINN);

        await fillForm(user, password, password);

        await waitFor(() => expect(submitButton()).toBeEnabled());
        await user.click(submitButton());
        await waitFor(() => expect(fetch).toHaveBeenCalledTimes(1));
        const sent = new URLSearchParams(fetch.mock.calls[0][1].body);
        expect(sent.get("newPassword")).toBe(password);
      },
    );

    test.each([
      ["abcde1!", "validation.password.minn.minLength"],
      ["Abcdef1*", "validation.password.minn.characterTypes"],
      ["abcdefg1", "validation.password.minn.characterTypes"],
    ])("%s is refused before it is sent", async (password, messageId) => {
      const user = userEvent.setup();
      renderForm(MINN);

      await fillForm(user, password, password);

      await waitFor(() =>
        expect(errorOf("new-password")).toBe(messages[messageId]),
      );
      expect(submitButton()).toBeDisabled();
    });

    test("the instructions describe the MINN rule", () => {
      renderForm(MINN);

      expect(
        screen.getAllByText(messages["login.complexity.minn.message.1"]),
      ).not.toHaveLength(0);
      expect(
        screen.queryByText(messages["login.complexity.message.1"]),
      ).not.toBeInTheDocument();
    });
  });
});
