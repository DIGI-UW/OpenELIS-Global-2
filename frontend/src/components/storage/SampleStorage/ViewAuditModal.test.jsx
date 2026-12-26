import React from "react";
import { render, screen, act } from "@testing-library/react";
import { IntlProvider } from "react-intl";
import ViewAuditModal from "./ViewAuditModal";
import messages from "../../../languages/en.json";
import { getFromOpenElisServer } from "../../utils/Utils";

vi.mock("../../utils/Utils", () => ({
  getFromOpenElisServer: vi.fn(),
}));

const sampleA = { sampleItemId: "101", sampleItemExternalId: "S-A" };
const sampleB = { sampleItemId: "202", sampleItemExternalId: "S-B" };

const movementsOf = (reason) => [
  {
    id: reason,
    movementDate: "2025-01-01",
    movedByUserName: "tech",
    reason,
  },
];

const renderModal = (sample, open = true) => (
  <IntlProvider locale="en" messages={messages}>
    <ViewAuditModal open={open} sample={sample} onClose={() => {}} />
  </IntlProvider>
);

// Each request stays pending until the test answers it, so the test decides in
// which order the answers arrive.
let pending;

beforeEach(() => {
  pending = {};
  getFromOpenElisServer.mockReset();
  getFromOpenElisServer.mockImplementation((url, callback) => {
    pending[url.split("/")[4]] = callback;
  });
});

describe("ViewAuditModal", () => {
  test("shows only the open sample's movements when an earlier answer arrives last", () => {
    const { rerender } = render(renderModal(sampleA));
    rerender(renderModal(null, false));
    rerender(renderModal(sampleB));

    act(() => pending["202"](movementsOf("moved-for-B")));
    act(() => pending["101"](movementsOf("moved-for-A")));

    expect(screen.getByText("moved-for-B")).toBeTruthy();
    expect(screen.queryByText("moved-for-A")).toBeNull();
  });

  test("keeps loading, not another sample's movements, while the open sample's answer is pending", () => {
    const { rerender } = render(renderModal(sampleA));
    rerender(renderModal(null, false));
    rerender(renderModal(sampleB));

    act(() => pending["101"](movementsOf("moved-for-A")));

    expect(screen.queryByText("moved-for-A")).toBeNull();
    expect(screen.queryByText("No movements")).toBeNull();
  });

  test("shows the movements of a sample whose answer is not late", () => {
    render(renderModal(sampleA));

    act(() => pending["101"](movementsOf("moved-for-A")));

    expect(screen.getByText("moved-for-A")).toBeTruthy();
  });
});
