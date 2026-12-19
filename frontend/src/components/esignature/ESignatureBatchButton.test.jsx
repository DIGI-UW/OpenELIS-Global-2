/**
 * One signature ceremony for several results: what is signed comes from the
 * caller's own checks, the ceremony signs it all at once, and a check of
 * whether signatures are on that cannot be made leaves nothing pending.
 */
import React from "react";
import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import { IntlProvider } from "react-intl";
import { beforeEach, describe, expect, it, vi } from "vitest";
import messages from "../../languages/en.json";
import UserSessionDetailsContext from "../../UserSessionDetailsContext";
import ESignatureBatchButton from "./ESignatureBatchButton";
import {
  executeResultSignatures,
  getSessionStatus,
  isEsigEnabled,
  isUserCertified,
} from "./api";

vi.mock("./api", async (importOriginal) => {
  const actual = await importOriginal();
  return {
    ...actual,
    isEsigEnabled: vi.fn(),
    isUserCertified: vi.fn(),
    getSessionStatus: vi.fn(),
    executeResultSignatures: vi.fn(),
  };
});

const RESULTS = [
  { analysisId: 11, meaning: "AUTHORED", label: "DEV01 - Glucose" },
  { analysisId: 12, meaning: "MODIFIED", label: "DEV02 - Urea" },
];

const GRANTS = [
  { analysisId: 11, meaning: "AUTHORED", signingGrant: "grant-11" },
  { analysisId: 12, meaning: "MODIFIED", signingGrant: "grant-12" },
];

const renderButton = ({
  prepare = vi.fn().mockResolvedValue(RESULTS),
  onSign = vi.fn(),
  onCancel = vi.fn(),
} = {}) => {
  render(
    <UserSessionDetailsContext.Provider
      value={{ userSessionDetails: { loginName: "admin", userId: "1" } }}
    >
      <IntlProvider locale="en" messages={messages}>
        <ESignatureBatchButton
          data-testid="save-all"
          context="Save all (2)"
          prepare={prepare}
          onSign={onSign}
          onCancel={onCancel}
        >
          Save all (2)
        </ESignatureBatchButton>
      </IntlProvider>
    </UserSessionDetailsContext.Provider>,
  );
  return { prepare, onSign, onCancel };
};

const modalButton = (name) => screen.getByText(name, { selector: "button" });

describe("ESignatureBatchButton", () => {
  beforeEach(() => {
    cleanup();
    isEsigEnabled.mockReset().mockResolvedValue({ enabled: true });
    isUserCertified.mockReset().mockResolvedValue({ certified: true });
    getSessionStatus
      .mockReset()
      .mockResolvedValue({ sessionActive: true, signingCount: 1 });
    executeResultSignatures.mockReset().mockResolvedValue(GRANTS);
  });

  it("with signatures off, hands over the prepared results unsigned", async () => {
    isEsigEnabled.mockResolvedValue({ enabled: false });
    const { prepare, onSign } = renderButton();

    fireEvent.click(screen.getByTestId("save-all"));

    await waitFor(() => expect(onSign).toHaveBeenCalledWith(null, RESULTS));
    expect(prepare).toHaveBeenCalledTimes(1);
    expect(screen.queryByTestId("esig-results")).toBeNull();
  });

  it("signs every prepared result in one ceremony, listing each with its meaning", async () => {
    const { onSign } = renderButton();

    fireEvent.click(screen.getByTestId("save-all"));

    const listed = await screen.findByTestId("esig-results");
    expect(listed).toHaveTextContent("DEV01 - Glucose: Authored");
    expect(listed).toHaveTextContent("DEV02 - Urea: Modified");
    expect(screen.getByText("Authored, Modified")).toBeInTheDocument();
    fireEvent.change(screen.getByLabelText("Password"), {
      target: { value: "adminADMIN!" },
    });
    fireEvent.click(modalButton("Sign"));

    await waitFor(() => expect(onSign).toHaveBeenCalledWith(GRANTS, RESULTS));
    expect(executeResultSignatures).toHaveBeenCalledWith({
      username: "admin",
      password: "adminADMIN!",
      results: [
        { analysisId: 11, meaning: "AUTHORED" },
        { analysisId: 12, meaning: "MODIFIED" },
      ],
    });
  });

  it("reports a cancelled ceremony with what it would have signed", async () => {
    const { onSign, onCancel } = renderButton();

    fireEvent.click(screen.getByTestId("save-all"));
    await screen.findByTestId("esig-results");
    fireEvent.click(modalButton("Cancel"));

    await waitFor(() => expect(onCancel).toHaveBeenCalledWith(RESULTS));
    expect(onSign).not.toHaveBeenCalled();
  });

  it("does nothing more when the checks leave nothing to sign", async () => {
    const prepare = vi.fn().mockResolvedValue([]);
    const { onSign } = renderButton({ prepare });

    fireEvent.click(screen.getByTestId("save-all"));

    await waitFor(() => expect(prepare).toHaveBeenCalledTimes(1));
    expect(onSign).not.toHaveBeenCalled();
    expect(screen.queryByTestId("esig-results")).toBeNull();
  });

  it("when it cannot tell whether signatures are on, prepares nothing and offers to try again", async () => {
    isEsigEnabled.mockRejectedValueOnce(new Error("network"));
    const { prepare, onSign } = renderButton();

    fireEvent.click(screen.getByTestId("save-all"));

    expect(
      await screen.findByTestId("save-all-check-failed"),
    ).toHaveTextContent(
      "Could not check whether electronic signatures are on, so nothing was signed or saved.",
    );
    expect(prepare).not.toHaveBeenCalled();
    expect(screen.getByTestId("save-all")).toBeEnabled();

    isEsigEnabled.mockResolvedValue({ enabled: false });
    fireEvent.click(screen.getByText("Try again", { selector: "button" }));

    await waitFor(() => expect(onSign).toHaveBeenCalledWith(null, RESULTS));
    expect(screen.queryByTestId("save-all-check-failed")).toBeNull();
  });

  it("does not let Try again start a second check while one is running", async () => {
    isEsigEnabled.mockRejectedValueOnce(new Error("network"));
    const { prepare } = renderButton();
    fireEvent.click(screen.getByTestId("save-all"));
    await screen.findByTestId("save-all-check-failed");

    let answer;
    isEsigEnabled.mockReturnValueOnce(
      new Promise((resolve) => {
        answer = resolve;
      }),
    );
    const retry = screen.getByText("Try again", { selector: "button" });
    fireEvent.click(retry);

    await waitFor(() => expect(retry).toBeDisabled());
    fireEvent.click(retry);
    expect(isEsigEnabled).toHaveBeenCalledTimes(2);

    answer({ enabled: false });
    await waitFor(() => expect(prepare).toHaveBeenCalledTimes(1));
  });
});
