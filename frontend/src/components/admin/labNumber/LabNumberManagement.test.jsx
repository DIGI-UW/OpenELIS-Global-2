import React from "react";
import { act, fireEvent, render, screen } from "@testing-library/react";
import { IntlProvider } from "react-intl";
import { MemoryRouter } from "react-router-dom";
import { beforeEach, describe, expect, it, vi } from "vitest";
import messages from "../../../languages/en.json";
import {
  ConfigurationContext,
  NotificationContext,
} from "../../layout/contexts";
import {
  getFromOpenElisServer,
  postToOpenElisServerFullResponse,
} from "../../utils/Utils";
import LabNumberManagement from "./LabNumberManagement";

vi.mock("../../layout/Layout", () => import("../../layout/contexts"));
vi.mock("../../utils/Utils", async () => ({
  ...(await vi.importActual("../../utils/Utils")),
  getFromOpenElisServer: vi.fn(),
  postToOpenElisServerFullResponse: vi.fn(),
}));

const currentPreviewUrl =
  "/rest/SampleEntryGenerateScanProvider?noIncrement=true";
const legacyPreviewUrl = `${currentPreviewUrl}&format=SITEYEARNUM`;
let previewCallbacks;

const renderForm = () =>
  render(
    <MemoryRouter>
      <IntlProvider locale="en" messages={messages}>
        <ConfigurationContext.Provider
          value={{
            configurationProperties: { AccessionFormat: "SITEYEARNUM" },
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
            <LabNumberManagement />
          </NotificationContext.Provider>
        </ConfigurationContext.Provider>
      </IntlProvider>
    </MemoryRouter>,
  );

const deliverPreview = (url, response) => {
  const callback = previewCallbacks.get(url);
  if (!callback) throw new Error(`No pending preview request: ${url}`);
  act(() => callback(response));
};

describe("Lab number preview failures", () => {
  beforeEach(() => {
    previewCallbacks = new Map();
    vi.mocked(getFromOpenElisServer).mockReset();
    vi.mocked(getFromOpenElisServer).mockImplementation((url, callback) => {
      if (url === "/rest/labnumbermanagement") {
        callback({
          labNumberType: "ALPHANUM",
          usePrefix: false,
          alphanumPrefix: "",
        });
      } else {
        previewCallbacks.set(url, (response) => callback(response));
      }
    });
  });

  // catchesInversion: removing the current-preview guard throws on the
  // documented callback(undefined) HTTP/network failure contract. This
  // component test covers visible recovery, not backend accession allocation.
  it("retains the current preview after a failed response and accepts a later valid response", () => {
    renderForm();
    deliverPreview(currentPreviewUrl, { status: true, body: "DEV012600001" });
    expect(screen.getByText("Current Format: DEV012600001")).toBeVisible();

    deliverPreview(currentPreviewUrl, undefined);
    expect(screen.getByText("Current Format: DEV012600001")).toBeVisible();
    expect(screen.getByLabelText("Lab Number Type")).toBeEnabled();

    deliverPreview(currentPreviewUrl, { status: true, body: "DEV012600002" });
    expect(screen.getByText("Current Format: DEV012600002")).toBeVisible();
  });

  // catchesInversion: removing the legacy-preview guard crashes when the
  // preview request fails after selecting Legacy, before any form submission.
  it("keeps the legacy form and valid preview usable when its preview request fails", () => {
    renderForm();
    const selector = screen.getByLabelText("Lab Number Type");
    fireEvent.change(selector, { target: { value: "SITEYEARNUM" } });
    deliverPreview(legacyPreviewUrl, { status: true, body: "DEV012600003" });
    expect(screen.getByText("New Format: DEV012600003")).toBeVisible();

    deliverPreview(legacyPreviewUrl, undefined);
    expect(screen.getByText("New Format: DEV012600003")).toBeVisible();
    expect(selector).toHaveValue("SITEYEARNUM");
    expect(screen.getByRole("button", { name: "Submit" })).toBeEnabled();

    deliverPreview(legacyPreviewUrl, { status: true, body: "DEV012600004" });
    expect(screen.getByText("New Format: DEV012600004")).toBeVisible();
    fireEvent.change(selector, { target: { value: "ALPHANUM" } });
    expect(screen.getByRole("textbox", { name: "Prefix" })).toBeVisible();
  });
});

const templatePreviewUrl = (template, prefix = "") =>
  "/rest/labnumbermanagement/preview?template=" +
  encodeURIComponent(template) +
  "&prefix=" +
  encodeURIComponent(prefix);

describe("Custom lab number format", () => {
  beforeEach(() => {
    previewCallbacks = new Map();
    vi.mocked(getFromOpenElisServer).mockReset();
    vi.mocked(getFromOpenElisServer).mockImplementation((url, callback) => {
      if (url === "/rest/labnumbermanagement") {
        callback({
          labNumberType: "ALPHANUM",
          usePrefix: true,
          alphanumPrefix: "LAB",
          labNumberTemplate: "",
        });
      } else {
        previewCallbacks.set(url, (response) => callback(response));
      }
    });
  });

  const chooseCustom = () => {
    renderForm();
    fireEvent.change(screen.getByLabelText("Lab Number Type"), {
      target: { value: "CUSTOM" },
    });
    return screen.getByRole("textbox", { name: "Template" });
  };

  // catchesInversion: without the CUSTOM preview the New Format line keeps
  // the alphanumeric sample instead of the number the template gives.
  it("starts from the default template and shows the number it gives", () => {
    const template = chooseCustom();
    expect(template).toHaveValue("{PREFIX}-{YYYY}-{SEQ:5}");

    deliverPreview(templatePreviewUrl("{PREFIX}-{YYYY}-{SEQ:5}", "LAB"), {
      example: "LAB-2026-00001",
    });
    expect(screen.getByText("New Format: LAB-2026-00001")).toBeVisible();
    expect(screen.getByRole("button", { name: "Submit" })).toBeEnabled();
  });

  // catchesInversion: dropping the error branch leaves Submit enabled for a
  // template the server will refuse.
  it("explains an invalid template and blocks Submit until it is fixed", () => {
    const template = chooseCustom();
    fireEvent.change(template, { target: { value: "{PREFIX}-{YYYY}" } });
    deliverPreview(templatePreviewUrl("{PREFIX}-{YYYY}", "LAB"), {
      error: "The template needs a {SEQ:N} token",
    });

    expect(
      screen.getByText(
        "This template cannot be used: The template needs a {SEQ:N} token",
      ),
    ).toBeVisible();
    expect(screen.getByRole("button", { name: "Submit" })).toBeDisabled();

    fireEvent.change(template, { target: { value: "{PREFIX}{SEQ:4}" } });
    deliverPreview(templatePreviewUrl("{PREFIX}{SEQ:4}", "LAB"), {
      example: "LAB0001",
    });
    expect(screen.getByText("New Format: LAB0001")).toBeVisible();
    expect(screen.getByRole("button", { name: "Submit" })).toBeEnabled();
  });

  // catchesInversion: without clearing the example on a refused template the
  // New Format line keeps showing the number of the last valid one.
  it("drops the previous example once the template is refused", () => {
    const template = chooseCustom();
    deliverPreview(templatePreviewUrl("{PREFIX}-{YYYY}-{SEQ:5}", "LAB"), {
      example: "LAB-2026-00001",
    });
    expect(screen.getByText("New Format: LAB-2026-00001")).toBeVisible();

    fireEvent.change(template, { target: { value: "{PREFIX}-{YYYY}" } });
    deliverPreview(templatePreviewUrl("{PREFIX}-{YYYY}", "LAB"), {
      error: "The template needs a {SEQ:N} token",
    });

    expect(
      screen.queryByText("New Format: LAB-2026-00001"),
    ).not.toBeInTheDocument();
  });

  // catchesInversion: without the latest-request check the slower reply for
  // an older template overwrites the preview of the one now typed.
  it("ignores a late reply for a template that has since changed", () => {
    const template = chooseCustom();
    fireEvent.change(template, { target: { value: "{SEQ:3}" } });

    deliverPreview(templatePreviewUrl("{SEQ:3}", "LAB"), { example: "001" });
    deliverPreview(templatePreviewUrl("{PREFIX}-{YYYY}-{SEQ:5}", "LAB"), {
      example: "LAB-2026-00001",
    });

    expect(screen.getByText("New Format: 001")).toBeVisible();
  });

  it("keeps the preview when its request fails", () => {
    chooseCustom();
    const url = templatePreviewUrl("{PREFIX}-{YYYY}-{SEQ:5}", "LAB");
    deliverPreview(url, { example: "LAB-2026-00001" });
    deliverPreview(url, undefined);

    expect(screen.getByText("New Format: LAB-2026-00001")).toBeVisible();
  });
});

describe("Lab number prefix characters (#5737)", () => {
  const renderWithStored = (stored) => {
    vi.mocked(getFromOpenElisServer).mockReset();
    vi.mocked(getFromOpenElisServer).mockImplementation((url, callback) => {
      if (url === "/rest/labnumbermanagement") {
        callback({ labNumberType: "ALPHANUM", ...stored });
      }
    });
    renderForm();
    return screen.getByRole("textbox", { name: "Prefix" });
  };

  // catchesInversion: without the character check the page saves a prefix
  // such as A#B, whose lab numbers are refused or cut short in URLs.
  it("refuses a prefix with characters other than letters and digits", () => {
    const prefix = renderWithStored({ usePrefix: true, alphanumPrefix: "LAB" });
    expect(screen.getByRole("button", { name: "Submit" })).toBeEnabled();

    fireEvent.change(prefix, { target: { value: "A#B" } });

    expect(
      screen.getByText("The prefix may hold only letters and digits"),
    ).toBeVisible();
    expect(screen.getByRole("button", { name: "Submit" })).toBeDisabled();

    fireEvent.change(prefix, { target: { value: "AB1" } });
    expect(
      screen.queryByText("The prefix may hold only letters and digits"),
    ).toBeNull();
    expect(screen.getByRole("button", { name: "Submit" })).toBeEnabled();
  });

  // catchesInversion: checking the prefix with Use Prefix off would leave a
  // site that stored a bad prefix unable to save with the prefix turned off.
  it("lets a stored bad prefix be turned off", () => {
    renderWithStored({ usePrefix: true, alphanumPrefix: "A#B" });
    expect(screen.getByRole("button", { name: "Submit" })).toBeDisabled();

    fireEvent.click(screen.getByLabelText("Use Prefix"));

    expect(screen.getByRole("button", { name: "Submit" })).toBeEnabled();
  });

  it("accepts spaces around the prefix, which saving trims", () => {
    renderWithStored({ usePrefix: true, alphanumPrefix: " LAB " });
    expect(screen.getByRole("button", { name: "Submit" })).toBeEnabled();
  });

  // catchesInversion: checking only Alpha Numeric would let a Custom template
  // with {PREFIX} save a prefix such as A#B.
  it("refuses a bad prefix for the Custom format too", () => {
    renderWithStored({ usePrefix: true, alphanumPrefix: "LAB" });
    fireEvent.change(screen.getByLabelText("Lab Number Type"), {
      target: { value: "CUSTOM" },
    });
    fireEvent.change(screen.getByRole("textbox", { name: "Prefix" }), {
      target: { value: "A#B" },
    });

    expect(
      screen.getByText("The prefix may hold only letters and digits"),
    ).toBeVisible();
    expect(screen.getByRole("button", { name: "Submit" })).toBeDisabled();
  });

  // catchesInversion: posting the prefix untrimmed sends "LAB\u00A0", which
  // the page accepts but the server refuses, as its trim keeps that space.
  it("posts the prefix trimmed, as the page checks it", () => {
    vi.mocked(postToOpenElisServerFullResponse).mockReset();
    renderWithStored({ usePrefix: true, alphanumPrefix: "LAB" });
    fireEvent.change(screen.getByRole("textbox", { name: "Prefix" }), {
      target: { value: "LAB\u00A0" },
    });
    expect(screen.getByRole("button", { name: "Submit" })).toBeEnabled();

    fireEvent.click(screen.getByRole("button", { name: "Submit" }));

    const [url, body] = vi.mocked(postToOpenElisServerFullResponse).mock
      .calls[0];
    expect(url).toBe("/rest/labnumbermanagement");
    expect(JSON.parse(body).alphanumPrefix).toBe("LAB");
  });
});
