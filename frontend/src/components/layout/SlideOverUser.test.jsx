import React from "react";
import { render, screen, fireEvent, within } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { vi } from "vitest";
import SlideOverUser from "./SlideOverUser";
import messages from "../../languages/en.json";

const LANGUAGES = {
  en: { label: "English" },
  fr: { label: "Français" },
};

const SESSION = {
  authenticated: true,
  firstName: "Test",
  lastName: "User",
  loginLabUnit: "Test Lab",
};

const renderPanel = (overrides = {}) => {
  const props = {
    userSessionDetails: SESSION,
    releaseNumber: "3.2.1",
    languages: LANGUAGES,
    locale: "en",
    onChangeLanguage: vi.fn(),
    onChangePassword: vi.fn(),
    onLogout: vi.fn(),
    ...overrides,
  };
  const result = render(
    <IntlProvider locale="en" messages={messages}>
      <SlideOverUser {...props} />
    </IntlProvider>,
  );
  return { ...result, props };
};

describe("SlideOverUser", () => {
  test("shows the signed-in user's name and lab unit", () => {
    renderPanel();

    expect(screen.getByText("Test User")).toBeInTheDocument();
    expect(screen.getByText("Test Lab")).toBeInTheDocument();
  });

  test("leaves out the lab unit row when the user has none", () => {
    renderPanel({
      userSessionDetails: { ...SESSION, loginLabUnit: undefined },
    });

    expect(screen.getByText("Test User")).toBeInTheDocument();
    expect(screen.queryByText("Test Lab")).not.toBeInTheDocument();
  });

  test("shows the release number next to the version label", () => {
    renderPanel();

    expect(screen.getByText(/Version:/)).toHaveTextContent("Version: 3.2.1");
  });

  test("lists every enabled language and selects the current locale", () => {
    renderPanel({ locale: "fr" });

    const select = screen.getByLabelText(messages["header.label.selectlocale"]);
    expect(select).toHaveValue("fr");
    expect(
      within(select).getAllByRole("option", { hidden: true }),
    ).toHaveLength(2);
    expect(screen.getByRole("option", { name: "English" })).toBeInTheDocument();
    expect(
      screen.getByRole("option", { name: "Français" }),
    ).toBeInTheDocument();
  });

  test("reports the chosen language", () => {
    const { props } = renderPanel();

    fireEvent.change(
      screen.getByLabelText(messages["header.label.selectlocale"]),
      { target: { value: "fr" } },
    );

    expect(props.onChangeLanguage).toHaveBeenCalledTimes(1);
    expect(props.onChangeLanguage).toHaveBeenCalledWith("fr");
  });

  test("Change password is a real button that calls its handler", () => {
    const { props } = renderPanel();

    const button = screen.getByRole("button", {
      name: messages["label.button.changepassword"],
    });
    expect(button.tagName).toBe("BUTTON");
    expect(button).toHaveAttribute("type", "button");
    expect(button).toHaveAttribute("data-cy", "headerChangePassword");

    fireEvent.click(button);
    expect(props.onChangePassword).toHaveBeenCalledTimes(1);
    expect(props.onLogout).not.toHaveBeenCalled();
  });

  test("Logout is a real button that calls its handler", () => {
    const { props } = renderPanel();

    const button = screen.getByRole("button", {
      name: messages["header.label.logout"],
    });
    expect(button.tagName).toBe("BUTTON");
    expect(button).toHaveAttribute("data-cy", "logOut");

    fireEvent.click(button);
    expect(props.onLogout).toHaveBeenCalledTimes(1);
    expect(props.onChangePassword).not.toHaveBeenCalled();
  });

  test("orders the actions: language, change password, then logout", () => {
    renderPanel();

    const items = [...document.querySelectorAll(".slide-over-user__item")];
    const language = items.findIndex((li) => li.querySelector("select"));
    const changePassword = items.findIndex(
      (li) => li.querySelector("[data-cy='headerChangePassword']") !== null,
    );
    const logout = items.findIndex(
      (li) => li.querySelector("[data-cy='logOut']") !== null,
    );

    expect(language).toBeGreaterThan(-1);
    expect(changePassword).toBe(language + 1);
    expect(logout).toBe(changePassword + 1);
  });

  test("signed-out visitors only get the language choice", () => {
    renderPanel({ userSessionDetails: { authenticated: false } });

    expect(
      screen.getByLabelText(messages["header.label.selectlocale"]),
    ).toBeInTheDocument();
    expect(screen.queryByText("Test User")).not.toBeInTheDocument();
    expect(
      screen.queryByRole("button", {
        name: messages["label.button.changepassword"],
      }),
    ).not.toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: messages["header.label.logout"] }),
    ).not.toBeInTheDocument();
  });

  test("keeps the .headerPanel hook that the end-to-end tests select", () => {
    const { container } = renderPanel();

    const panel = container.querySelector(".headerPanel");
    expect(panel).not.toBeNull();
    expect(
      within(panel).getByText(messages["header.label.logout"]),
    ).toBeInTheDocument();
  });

  test("uses CSS classes, not inline styles", () => {
    const { container } = renderPanel();

    expect(container.querySelectorAll("[style]")).toHaveLength(0);
  });

  test("exposes the panel as a labelled navigation region", () => {
    renderPanel({ label: "User" });

    expect(
      screen.getByRole("navigation", { name: "User" }),
    ).toBeInTheDocument();
  });
});
