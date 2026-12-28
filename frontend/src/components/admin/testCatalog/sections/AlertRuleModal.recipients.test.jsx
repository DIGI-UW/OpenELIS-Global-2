/**
 * OGC-1506 FR-E2: a rule alerts the ordering clinician, so the editor saves
 * that tick. The order's facility is reached at its report addresses, which
 * cannot be set before the Result delivery section exists (FR-B1), so the
 * editor says the facility is not sent yet rather than letting the tick do
 * nothing in silence.
 */

// ========== MOCKS (before imports) ==========
vi.mock("../../../utils/Utils", () => ({
  getFromOpenElisServer: vi.fn(),
  postToOpenElisServer: vi.fn(),
  putToOpenElisServerFullResponse: vi.fn(),
}));

// ========== IMPORTS ==========
import React from "react";
import { fireEvent, render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import AlertRuleModal from "./AlertRuleModal";
import {
  getFromOpenElisServer,
  postToOpenElisServer,
  putToOpenElisServerFullResponse,
} from "../../../utils/Utils";
import messages from "../../../../languages/en.json";

const renderModal = (rule = null) =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <AlertRuleModal
        open={true}
        onClose={() => {}}
        testId="300"
        rule={rule}
        onSaved={() => {}}
      />
    </IntlProvider>,
  );

const sentBody = (mock) => JSON.parse(mock.mock.calls[0][1]);

beforeEach(() => {
  vi.clearAllMocks();
  getFromOpenElisServer.mockImplementation((url, cb) => cb([]));
  postToOpenElisServer.mockImplementation((url, payload, cb) => cb(201));
  putToOpenElisServerFullResponse.mockImplementation((url, payload, cb) =>
    cb({ status: 200 }),
  );
});

describe("AlertRuleModal recipients", () => {
  it("saves a rule that alerts the ordering provider", async () => {
    renderModal();

    fireEvent.change(
      screen.getByLabelText(messages["label.testCatalog.alerts.field.name"]),
      { target: { value: "Positive" } },
    );
    fireEvent.click(
      screen.getByLabelText(
        messages["label.testCatalog.alerts.recipient.physician"],
      ),
    );
    fireEvent.click(
      screen.getByRole("button", { name: messages["button.save"] }),
    );

    expect(postToOpenElisServer).toHaveBeenCalledTimes(1);
    expect(sentBody(postToOpenElisServer).notifyOrderingPhysician).toBe(true);
  });

  it("says under the facility box that the facility is reached at its report addresses", () => {
    renderModal({
      id: "r1",
      version: "3",
      name: "Positive",
      triggerType: "ALL",
      notifyReferringFacility: true,
    });

    const facility = screen.getByLabelText(
      messages["label.testCatalog.alerts.recipient.facility"],
    );
    expect(facility).toBeChecked();
    expect(facility.closest(".cds--checkbox-wrapper")).toHaveTextContent(
      messages["label.testCatalog.alerts.recipient.facility.helper"],
    );
  });
});
