import React from "react";
import { fireEvent, render, screen } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import { IntlProvider } from "react-intl";
import { beforeEach, describe, expect, it, vi } from "vitest";
import messages from "../../languages/en.json";
import UserSessionDetailsContext from "../../UserSessionDetailsContext";
import ESignatureButton from "./ESignatureButton";
import { isEsigEnabled, isUserCertified } from "./api";

vi.mock("./api", async (importOriginal) => {
  const actual = await importOriginal();
  return {
    ...actual,
    isEsigEnabled: vi.fn(),
    isUserCertified: vi.fn(),
    getSessionStatus: vi.fn(),
  };
});

const renderButton = (onSign, onBeforeSign) =>
  render(
    <UserSessionDetailsContext.Provider
      value={{ userSessionDetails: { loginName: "admin", userId: "1" } }}
    >
      <IntlProvider locale="en" messages={messages}>
        <ESignatureButton
          meaning="AUTHORED"
          context="Save 1 result"
          recordType="RESULT"
          recordId={1}
          onSign={onSign}
          onBeforeSign={onBeforeSign}
        />
      </IntlProvider>
    </UserSessionDetailsContext.Provider>,
  );

describe("ESignatureButton when the signatures-enabled check fails", () => {
  beforeEach(() => {
    isEsigEnabled.mockReset();
    isUserCertified.mockReset().mockRejectedValue(new Error("network"));
  });

  it("saves nothing, opens no signature dialog and says the check failed", async () => {
    isEsigEnabled.mockRejectedValue(new Error("network"));
    const onSign = vi.fn();
    const onBeforeSign = vi.fn();
    renderButton(onSign, onBeforeSign);

    fireEvent.click(screen.getByRole("button", { name: "Save" }));

    expect(
      await screen.findByText(
        "Could not check whether electronic signatures are required. Try again.",
      ),
    ).toBeInTheDocument();
    await new Promise((resolve) => setTimeout(resolve, 100));
    expect(isUserCertified).not.toHaveBeenCalled();
    expect(onBeforeSign).not.toHaveBeenCalled();
    expect(onSign).not.toHaveBeenCalled();
  });

  it("reports the failed check without a dialog that holds keyboard focus", async () => {
    isEsigEnabled.mockRejectedValue(new Error("network"));
    renderButton(vi.fn());

    fireEvent.click(screen.getByRole("button", { name: "Save" }));

    await screen.findByRole("button", { name: "Try again" });
    expect(screen.queryByRole("alertdialog")).toBeNull();
  });

  it("checks again on retry and saves once the server says signatures are off", async () => {
    isEsigEnabled
      .mockRejectedValueOnce(new Error("network"))
      .mockResolvedValueOnce({ enabled: false });
    const onSign = vi.fn();
    renderButton(onSign);

    fireEvent.click(screen.getByRole("button", { name: "Save" }));
    fireEvent.click(await screen.findByRole("button", { name: "Try again" }));

    await waitFor(() => expect(onSign).toHaveBeenCalledWith(null));
    expect(isEsigEnabled).toHaveBeenCalledTimes(2);
    expect(
      screen.queryByText(
        "Could not check whether electronic signatures are required. Try again.",
      ),
    ).toBeNull();
  });

  it("saves once when Try again is clicked twice while the check is pending", async () => {
    let resolveCheck;
    isEsigEnabled
      .mockRejectedValueOnce(new Error("network"))
      .mockReturnValue(new Promise((resolve) => (resolveCheck = resolve)));
    const onSign = vi.fn();
    renderButton(onSign);

    fireEvent.click(screen.getByRole("button", { name: "Save" }));
    const retry = await screen.findByRole("button", { name: "Try again" });
    fireEvent.click(retry);
    fireEvent.click(retry);
    resolveCheck({ enabled: false });

    await waitFor(() => expect(onSign).toHaveBeenCalled());
    await new Promise((resolve) => setTimeout(resolve, 100));
    expect(onSign).toHaveBeenCalledTimes(1);
  });
});
