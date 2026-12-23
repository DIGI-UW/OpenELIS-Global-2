import React, { useState } from "react";
import { fireEvent, render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import messages from "../../languages/en.json";
import { NotificationContext } from "../layout/Layout";
import MarkLostModal from "./MarkLostModal";
import RejectModal from "./RejectModal";

vi.mock("../utils/Utils", () => ({
  putToOpenElisServer: vi.fn((url, body, callback) =>
    Promise.resolve().then(() => callback(204)),
  ),
}));

const REFERRAL = { id: "82", labNumber: "DEV01260000000001731" };

const Page = ({ Dialog, onSuccess }) => {
  const [target, setTarget] = useState(REFERRAL);
  return (
    <IntlProvider locale="en" messages={messages}>
      <NotificationContext.Provider
        value={{ addNotification: vi.fn(), setNotificationVisible: vi.fn() }}
      >
        {target && (
          <Dialog
            open
            referral={target}
            onClose={() => setTarget(null)}
            onSuccess={() => {
              setTarget(null);
              onSuccess();
            }}
          />
        )}
      </NotificationContext.Provider>
    </IntlProvider>
  );
};

const updatesAfterUnmount = (spy) =>
  spy.mock.calls.filter((args) =>
    String(args[0]).includes("unmounted component"),
  );

describe("a referral dialog closed by its own success", () => {
  let consoleError;

  beforeEach(() => {
    consoleError = vi.spyOn(console, "error").mockImplementation(() => {});
  });

  afterEach(() => {
    consoleError.mockRestore();
  });

  test("Mark Lost closes without touching the dialog after the page removed it", async () => {
    const onSuccess = vi.fn();
    render(<Page Dialog={MarkLostModal} onSuccess={onSuccess} />);
    fireEvent.change(
      screen.getByLabelText(messages["referral.markLost.reasonLabel"]),
      { target: { value: "Courier lost the box" } },
    );
    fireEvent.click(
      screen.getByRole("button", {
        name: new RegExp(messages["referral.markLost.confirmButton"]),
      }),
    );
    await vi.waitFor(() => expect(onSuccess).toHaveBeenCalledTimes(1));
    expect(updatesAfterUnmount(consoleError)).toEqual([]);
  });

  test("Reject closes without touching the dialog after the page removed it", async () => {
    const onSuccess = vi.fn();
    render(<Page Dialog={RejectModal} onSuccess={onSuccess} />);
    fireEvent.change(document.querySelector("#reject-reason-text"), {
      target: { value: "Haemolysed on arrival" },
    });
    fireEvent.click(
      screen.getByRole("button", {
        name: new RegExp(messages["referral.reject.confirmButton"]),
      }),
    );
    await vi.waitFor(() => expect(onSuccess).toHaveBeenCalledTimes(1));
    expect(updatesAfterUnmount(consoleError)).toEqual([]);
  });
});
