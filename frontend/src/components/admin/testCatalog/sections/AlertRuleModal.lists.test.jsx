/**
 * OGC-1506 FR-E2: a rule alerts distribution lists. The editor offers the
 * active lists, keeps an inactive list the rule already alerts (named as
 * inactive) so saving does not silently drop it, and sends the picked lists.
 */

// ========== MOCKS (before imports) ==========
vi.mock("../../../utils/Utils", () => ({
  getFromOpenElisServer: vi.fn(),
  postToOpenElisServer: vi.fn(),
  putToOpenElisServerFullResponse: vi.fn(),
}));

// ========== IMPORTS ==========
import React from "react";
import { fireEvent, render, screen, within } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import AlertRuleModal from "./AlertRuleModal";
import {
  getFromOpenElisServer,
  postToOpenElisServer,
  putToOpenElisServerFullResponse,
} from "../../../utils/Utils";
import messages from "../../../../languages/en.json";

const LISTS = [
  { id: "L-off", name: "Duty officers", active: true },
  { id: "L-cli", name: "Clinicians", active: true },
  { id: "L-old", name: "Old team", active: false },
  { id: "L-gone", name: "Retired team", active: false },
];

const serve = (lists = LISTS) => {
  getFromOpenElisServer.mockImplementation((url, cb) => {
    if (url.endsWith("/distribution-lists")) cb(lists);
    else cb([]);
  });
};

const renderModal = (rule = null, onClose = () => {}) =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <AlertRuleModal
        open={true}
        onClose={onClose}
        testId="300"
        rule={rule}
        onSaved={() => {}}
      />
    </IntlProvider>,
  );

const openPicker = async () => {
  const label = await screen.findByText(
    messages["label.testCatalog.alerts.recipient.lists"],
  );
  const wrapper = label.closest(".cds--multi-select__wrapper");
  fireEvent.click(within(wrapper).getByRole("combobox"));
  return wrapper;
};

const sentBody = (mock) => JSON.parse(mock.mock.calls[0][1]);

beforeEach(() => {
  vi.clearAllMocks();
  postToOpenElisServer.mockImplementation((url, payload, cb) => cb(201));
  putToOpenElisServerFullResponse.mockImplementation((url, payload, cb) =>
    cb({ status: 200 }),
  );
});

describe("AlertRuleModal distribution lists", () => {
  it("offers only the active lists to a new rule and sends the ones picked", async () => {
    serve();
    renderModal();

    await openPicker();
    expect(
      screen.getByRole("option", { name: "Duty officers" }),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("option", { name: "Clinicians" }),
    ).toBeInTheDocument();
    expect(screen.queryByRole("option", { name: /Old team/ })).toBeNull();
    fireEvent.click(screen.getByRole("option", { name: "Duty officers" }));
    await waitFor(() =>
      expect(
        screen.getByRole("option", { name: "Duty officers" }),
      ).toHaveAttribute("aria-selected", "true"),
    );

    fireEvent.change(
      screen.getByLabelText(messages["label.testCatalog.alerts.field.name"]),
      { target: { value: "Positive" } },
    );
    fireEvent.click(
      screen.getByRole("button", { name: messages["button.save"] }),
    );

    expect(postToOpenElisServer).toHaveBeenCalledTimes(1);
    expect(sentBody(postToOpenElisServer).distributionListIds).toEqual([
      "L-off",
    ]);
  });

  it("keeps an inactive list the rule already alerts, named as inactive, and offers no other inactive list", async () => {
    serve();
    renderModal({
      id: "r1",
      version: "7",
      name: "Positive",
      triggerType: "ALL",
      distributionListIds: ["L-old", "L-cli"],
    });

    await openPicker();
    expect(
      screen.getByRole("option", { name: "Old team (inactive)" }),
    ).toBeInTheDocument();
    expect(screen.queryByRole("option", { name: /Retired team/ })).toBeNull();

    fireEvent.click(
      screen.getByRole("button", { name: messages["button.save"] }),
    );

    expect(putToOpenElisServerFullResponse).toHaveBeenCalledTimes(1);
    expect(
      sentBody(putToOpenElisServerFullResponse).distributionListIds,
    ).toEqual(["L-old", "L-cli"]);
  });

  it("says where lists are kept when there is no active list to offer", async () => {
    serve([{ id: "L-gone", name: "Retired team", active: false }]);
    renderModal();

    expect(await screen.findByTestId("recipient-lists-none")).toHaveTextContent(
      messages["label.testCatalog.alerts.recipient.lists.none"],
    );
  });

  it("keeps the form when Escape is pressed in an open menu, and still closes on Escape elsewhere", async () => {
    serve();
    const onClose = vi.fn();
    renderModal(null, onClose);

    const wrapper = await openPicker();
    const picker = within(wrapper).getByRole("combobox");
    await waitFor(() =>
      expect(picker).toHaveAttribute("aria-expanded", "true"),
    );
    fireEvent.keyDown(picker, { key: "Escape", code: "Escape", keyCode: 27 });
    expect(onClose).not.toHaveBeenCalled();

    fireEvent.keyDown(
      screen.getByLabelText(messages["label.testCatalog.alerts.field.name"]),
      { key: "Escape", code: "Escape", keyCode: 27 },
    );
    expect(onClose).toHaveBeenCalledTimes(1);
  });

  it("shows no picker while the lists have not loaded, and still sends the rule's own lists", async () => {
    getFromOpenElisServer.mockImplementation((url, cb) => {
      if (url.endsWith("/distribution-lists")) cb(undefined);
      else cb([]);
    });
    renderModal({
      id: "r1",
      version: "7",
      name: "Positive",
      triggerType: "ALL",
      distributionListIds: ["L-off"],
    });

    await screen.findByText(
      messages["label.testCatalog.alerts.field.recipients"],
    );
    expect(
      screen.queryByText(messages["label.testCatalog.alerts.recipient.lists"]),
    ).toBeNull();
    expect(screen.queryByTestId("recipient-lists-none")).toBeNull();

    fireEvent.click(
      screen.getByRole("button", { name: messages["button.save"] }),
    );
    expect(
      sentBody(putToOpenElisServerFullResponse).distributionListIds,
    ).toEqual(["L-off"]);
  });
});
