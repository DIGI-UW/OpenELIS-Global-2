import React from "react";
import { act, render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import userEvent from "@testing-library/user-event";
import { IntlProvider } from "react-intl";
import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import messages from "../../languages/en.json";
import UserSessionDetailsContext from "../../UserSessionDetailsContext";
import { ConfigurationContext } from "../layout/contexts";
import { getFromOpenElisServer, postToOpenElisServer } from "../utils/Utils";
import LandingPage from "./LandingPage";

vi.mock("../utils/Utils", () => ({
  getFromOpenElisServer: vi.fn(),
  postToOpenElisServer: vi.fn(),
}));

const LANDING = "http://localhost/landing";
const CAME_FROM = "http://localhost/Results";

const renderLanding = () =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <UserSessionDetailsContext.Provider
        value={{
          userSessionDetails: { authenticated: true },
          refresh: vi.fn(),
        }}
      >
        <ConfigurationContext.Provider
          value={{
            configurationProperties: { REQUIRE_LAB_UNIT_AT_LOGIN: "true" },
            reloadConfiguration: vi.fn(),
            supportedLocales: [],
            enabledLanguages: {},
          }}
        >
          <LandingPage />
        </ConfigurationContext.Provider>
      </UserSessionDetailsContext.Provider>
    </IntlProvider>,
  );

type SaveCallback = (status: number) => void;

const chooseBiochemistryAndContinue = async (): Promise<SaveCallback> => {
  await userEvent.click(await screen.findByText("Biochemistry"));
  await userEvent.click(
    screen.getByRole("button", {
      name: messages["landing.labUnit.continue"],
    }),
  );
  const call = vi.mocked(postToOpenElisServer).mock.calls[0];
  expect(call[0]).toBe("/rest/setUserLoginLabUnit/56");
  return call[2] as SaveCallback;
};

describe("LandingPage", () => {
  const originalLocation = window.location;

  beforeEach(() => {
    vi.mocked(getFromOpenElisServer).mockImplementation(
      (_url: string, callback: (response: unknown) => void) =>
        callback([{ id: "56", value: "Biochemistry" }]),
    );
    Object.defineProperty(document, "referrer", {
      value: CAME_FROM,
      configurable: true,
    });
    delete (window as { location?: Location }).location;
    (window as { location: unknown }).location = {
      ...originalLocation,
      href: LANDING,
    };
  });

  afterEach(() => {
    (window as { location: unknown }).location = originalLocation;
    vi.mocked(postToOpenElisServer).mockReset();
  });

  test("Continue leaves only once the lab unit is saved", async () => {
    renderLanding();
    expect(
      screen.getByText(messages["landing.labUnit.prompt"]),
    ).toBeInTheDocument();

    const saved = await chooseBiochemistryAndContinue();

    expect(window.location.href).toBe(LANDING);
    expect(
      screen.getByRole("button", {
        name: messages["landing.labUnit.continue"],
      }),
    ).toBeDisabled();

    act(() => saved(200));

    expect(window.location.href).toBe(CAME_FROM);
  });

  test("a lab unit that could not be saved keeps the user here and says so", async () => {
    renderLanding();

    const saved = await chooseBiochemistryAndContinue();
    act(() => saved(500));

    expect(window.location.href).toBe(LANDING);
    expect(
      screen.getByText(messages["landing.labUnit.saveFailed"]),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("button", {
        name: messages["landing.labUnit.continue"],
      }),
    ).toBeEnabled();
  });
});
