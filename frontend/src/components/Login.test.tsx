import React from "react";
import { act, render, screen } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import "@testing-library/jest-dom";
import userEvent from "@testing-library/user-event";
import { IntlProvider } from "react-intl";
import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import messages from "../languages/en.json";
import UserSessionDetailsContext from "../UserSessionDetailsContext";
import { ConfigurationContext, NotificationContext } from "./layout/contexts";
import { getBranding, type BrandingConfiguration } from "./utils/BrandingUtils";
import Login from "./Login";

vi.mock("./utils/BrandingUtils", () => ({
  getBranding: vi.fn((callback: (branding: unknown) => void) =>
    callback(undefined),
  ),
}));

const FORM_LOGIN = {
  useFormLogin: "true",
  useOauth: "false",
  useSaml: "false",
};

const loginTree = (
  refresh = vi.fn(),
  configurationProperties: Record<string, unknown> = FORM_LOGIN,
) => (
  <IntlProvider locale="en" messages={messages}>
    <UserSessionDetailsContext.Provider
      value={{
        userSessionDetails: { authenticated: false },
        refresh,
      }}
    >
      <ConfigurationContext.Provider
        value={{
          configurationProperties,
          reloadConfiguration: vi.fn(),
          supportedLocales: [],
          enabledLanguages: {},
        }}
      >
        <NotificationContext.Provider
          value={{
            notificationVisible: false,
            setNotificationVisible: vi.fn(),
            notifications: [],
            addNotification: vi.fn(),
            removeNotification: vi.fn(),
          }}
        >
          <Login />
        </NotificationContext.Provider>
      </ConfigurationContext.Provider>
    </UserSessionDetailsContext.Provider>
  </IntlProvider>
);

const renderLogin = () => render(loginTree());

const LOGO_ALT = "fullsize logo";
const DEFAULT_LOGO_SRC = "images/openelis_logo_full.png";

type BrandingCallback = (branding: BrandingConfiguration | undefined) => void;

describe("Login", () => {
  beforeEach(() => {
    vi.stubGlobal(
      "fetch",
      vi.fn(() => new Promise(() => {})),
    );
    sessionStorage.clear();
    vi.mocked(getBranding).mockImplementation((callback) =>
      callback(undefined),
    );
  });

  afterEach(() => {
    vi.unstubAllGlobals();
    vi.clearAllMocks();
  });

  test("submits the credentials entered in the Carbon login fields", async () => {
    const user = userEvent.setup();
    renderLogin();

    await user.type(screen.getByLabelText("Username"), "admin");
    await user.type(screen.getByLabelText("Password"), "adminADMIN!");
    await user.click(screen.getByRole("button", { name: /^Login/ }));

    await waitFor(() => expect(fetch).toHaveBeenCalledOnce());
    const fetchMock = vi.mocked(fetch);
    const [, request] = fetchMock.mock.calls[0];
    const submitted = new URLSearchParams(request?.body as string);

    expect(submitted.get("loginName")).toBe("admin");
    expect(submitted.get("password")).toBe("adminADMIN!");
    expect(submitted.has("username")).toBe(false);
  });

  test("opens with the cursor in Username and leaves it in Password when the session check answers again", async () => {
    const user = userEvent.setup();
    const { rerender } = render(loginTree());
    expect(screen.getByLabelText("Username")).toHaveFocus();

    await user.click(screen.getByLabelText("Password"));
    rerender(loginTree(vi.fn()));

    expect(screen.getByLabelText("Password")).toHaveFocus();
  });

  test("puts the cursor in Username when the form appears after the configuration arrives", () => {
    const refresh = vi.fn();
    const { rerender } = render(loginTree(refresh, {}));
    expect(screen.queryByLabelText("Username")).toBeNull();

    rerender(loginTree(refresh));

    expect(screen.getByLabelText("Username")).toHaveFocus();
  });

  test("does not render the default logo while branding is still loading", () => {
    vi.mocked(getBranding).mockImplementation(() => {});

    renderLogin();

    expect(screen.queryByAltText(LOGO_ALT)).toBeNull();
  });

  test("renders the custom login logo once branding resolves", async () => {
    vi.mocked(getBranding).mockImplementation((callback) =>
      callback({ loginLogoUrl: "/images/branding/custom-logo.png" }),
    );

    renderLogin();

    await waitFor(() => {
      const logos = screen.getAllByAltText(LOGO_ALT);
      expect(logos).toHaveLength(2);
      logos.forEach((logo) =>
        expect(logo).toHaveAttribute(
          "src",
          expect.stringContaining("/images/branding/custom-logo.png"),
        ),
      );
    });
  });

  test("renders the default logo when no custom logo is configured", async () => {
    vi.mocked(getBranding).mockImplementation((callback) =>
      callback(undefined),
    );

    renderLogin();

    await waitFor(() => {
      const logos = screen.getAllByAltText(LOGO_ALT);
      logos.forEach((logo) =>
        expect(logo).toHaveAttribute("src", DEFAULT_LOGO_SRC),
      );
    });
  });

  test("seeds the logo from sessionStorage cache on first paint", () => {
    sessionStorage.setItem(
      "openelis.loginLogoUrl",
      JSON.stringify({
        url: "/images/branding/cached-logo.png",
        version: 7,
      }),
    );
    vi.mocked(getBranding).mockImplementation(() => {});

    renderLogin();

    const logos = screen.getAllByAltText(LOGO_ALT);
    logos.forEach((logo) =>
      expect(logo).toHaveAttribute(
        "src",
        expect.stringContaining("/images/branding/cached-logo.png?v=7"),
      ),
    );
  });

  test("versions the logo by the branding's lastModified, which a replacement changes", async () => {
    const before = "2026-11-30T05:00:00.000Z";
    const after = "2026-11-30T06:30:00.000Z";
    let brandingCallback: BrandingCallback | undefined;
    vi.mocked(getBranding).mockImplementation((callback) => {
      brandingCallback = callback;
      callback({
        loginLogoUrl: "/rest/site-branding/logo/login",
        lastModified: before,
      });
    });

    renderLogin();

    await waitFor(() => {
      expect(screen.getAllByAltText(LOGO_ALT)[0]).toHaveAttribute(
        "src",
        expect.stringContaining(`?v=${Date.parse(before)}`),
      );
    });

    await act(async () => {
      brandingCallback?.({
        loginLogoUrl: "/rest/site-branding/logo/login",
        lastModified: before,
      });
    });
    expect(screen.getAllByAltText(LOGO_ALT)[0]).toHaveAttribute(
      "src",
      expect.stringContaining(`?v=${Date.parse(before)}`),
    );

    await act(async () => {
      brandingCallback?.({
        loginLogoUrl: "/rest/site-branding/logo/login",
        lastModified: after,
      });
    });
    expect(screen.getAllByAltText(LOGO_ALT)[0]).toHaveAttribute(
      "src",
      expect.stringContaining(`?v=${Date.parse(after)}`),
    );
  });

  test("keeps the cached version while the server sends the same logo URL", async () => {
    sessionStorage.setItem(
      "openelis.loginLogoUrl",
      JSON.stringify({ url: "/images/branding/custom-logo.png", version: 7 }),
    );
    let brandingCallback: BrandingCallback | undefined;
    vi.mocked(getBranding).mockImplementation((callback) => {
      brandingCallback = callback;
      callback({ loginLogoUrl: "/images/branding/custom-logo.png" });
    });

    renderLogin();

    await waitFor(() => {
      expect(screen.getAllByAltText(LOGO_ALT)[0]).toHaveAttribute(
        "src",
        expect.stringContaining("/images/branding/custom-logo.png?v=7"),
      );
    });

    await act(async () => {
      brandingCallback?.({ loginLogoUrl: "/images/branding/custom-logo.png" });
    });

    expect(screen.getAllByAltText(LOGO_ALT)[0]).toHaveAttribute(
      "src",
      expect.stringContaining("/images/branding/custom-logo.png?v=7"),
    );
  });

  test("takes a new version when the server sends a different logo URL", async () => {
    sessionStorage.setItem(
      "openelis.loginLogoUrl",
      JSON.stringify({ url: "/images/branding/old-logo.png", version: 7 }),
    );
    vi.mocked(getBranding).mockImplementation((callback) => {
      callback({ loginLogoUrl: "/images/branding/new-logo.png" });
    });

    renderLogin();

    await waitFor(() => {
      expect(screen.getAllByAltText(LOGO_ALT)[0]).toHaveAttribute(
        "src",
        expect.stringContaining("/images/branding/new-logo.png?v="),
      );
    });
    expect(
      screen.getAllByAltText(LOGO_ALT)[0].getAttribute("src"),
    ).not.toContain("?v=7");
  });
});
