import React, { useEffect, useRef, useState } from "react";
import { render, screen } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import "@testing-library/jest-dom";
import { IntlProvider, useIntl } from "react-intl";
import { describe, expect, it, vi, beforeEach } from "vitest";
import { OrderProvider, useOrderContext } from "./OrderContext";
import SaveFailureNotice, { saveFailureMessage } from "./SaveFailureNotice";
import messages from "../../languages/en.json";
import {
  postToOpenElisServerFullResponse,
  getFromOpenElisServer,
} from "../utils/Utils";

vi.mock("react-router-dom", () => ({
  useLocation: () => ({ pathname: "/order/environmental/enter", search: "" }),
}));

vi.mock("../utils/Utils", () => ({
  getFromOpenElisServer: vi.fn(),
  postToOpenElisServerFullResponse: vi.fn(),
  putToOpenElisServer: vi.fn(),
}));

const refused = (body) => ({
  ok: false,
  status: 400,
  json: () => Promise.resolve(body),
});

/** Saves the entry step once and shows the toast text the step would show. */
const SaveOnce = () => {
  const intl = useIntl();
  const context = useOrderContext();
  const started = useRef(false);
  const [toast, setToast] = useState("");
  useEffect(() => {
    context.setSamples([{ sampleTypeId: "3" }]);
  }, []);
  useEffect(() => {
    if (started.current || !context.samples.some((s) => s.sampleTypeId)) {
      return;
    }
    started.current = true;
    context
      .saveOrderEntry()
      .catch((error) => setToast(saveFailureMessage(intl, error)));
  }, [context.samples]);
  return <div data-testid="toast">{toast}</div>;
};

const renderSave = () =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <OrderProvider workflowType="environmental">
        <SaveFailureNotice />
        <SaveOnce />
      </OrderProvider>
    </IntlProvider>,
  );

// OGC-1239: the order flow showed a keyed refusal in the server's English
// ("The request contains markup that is not allowed in a field.") instead of
// the translated message the key names.
describe("a save refused with a message key", () => {
  beforeEach(() => {
    postToOpenElisServerFullResponse.mockReset();
    getFromOpenElisServer.mockReset();
  });

  it("shows the translated refusal for markup in a field", async () => {
    postToOpenElisServerFullResponse.mockImplementation((url, body, cb) =>
      cb(
        refused({
          error: "The request contains markup that is not allowed in a field.",
          messageKey: "error.request.markupNotAllowed",
        }),
      ),
    );
    renderSave();

    const translated = messages["error.request.markupNotAllowed"];
    await waitFor(() =>
      expect(screen.getByTestId("toast")).toHaveTextContent(translated),
    );
    expect(screen.getAllByText(translated).length).toBeGreaterThan(1);
    expect(
      screen.queryByText(/The request contains markup/),
    ).not.toBeInTheDocument();
  });

  it("fills in the refusal's arguments", async () => {
    postToOpenElisServerFullResponse.mockImplementation((url, body, cb) =>
      cb(
        refused({
          error: "Label quantity 80 is above the limit of 50",
          messageKey: "barcode.label.error.quantity.limit",
          messageArgs: { max: 50 },
        }),
      ),
    );
    renderSave();

    await waitFor(() =>
      expect(screen.getByTestId("toast")).toHaveTextContent(
        "Each label quantity can be at most 50.",
      ),
    );
    expect(
      screen.getAllByText("Each label quantity can be at most 50.").length,
    ).toBeGreaterThan(1);
  });

  it("keeps the server's words for a refusal without a key", async () => {
    postToOpenElisServerFullResponse.mockImplementation((url, body, cb) =>
      cb(refused({ error: "Box A1 is already occupied" })),
    );
    renderSave();

    await waitFor(() =>
      expect(screen.getByTestId("toast")).toHaveTextContent(
        "Box A1 is already occupied",
      ),
    );
  });
});
