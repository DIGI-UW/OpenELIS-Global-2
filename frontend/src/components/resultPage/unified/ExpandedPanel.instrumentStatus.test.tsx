import React from "react";
import { fireEvent, render, screen, within } from "@testing-library/react";
import { IntlProvider } from "react-intl";
import { vi } from "vitest";
import messages from "../../../languages/en.json";

vi.mock("../../utils/Utils", () => ({
  getFromOpenElisServer: vi.fn(),
  postToOpenElisServerFullResponse: vi.fn(),
  postToOpenElisServer: vi.fn(),
}));
vi.mock("../../nonconform/common/InlineNceForm", () => ({
  default: () => <div data-testid="inline-nce-form" />,
}));

import ExpandedPanel from "./ExpandedPanel";
import { worklistRowKey } from "./PolymorphicResultCell";

/**
 * OGC-1015 FR-F2 and FR-F3: the Analyzer field names each instrument's service
 * status, an instrument that is out of service stays selectable but says so
 * with its reason, and a test that records its instrument marks the field
 * required.
 */
const baseRow = {
  id: "1",
  analysisId: "1",
  testName: "Glucose",
  resultValue: "5",
  resultType: "N",
};

const analyzers = [
  { id: "11", value: "Cobas c311" },
  { id: "12", value: "Balance B2" },
  { id: "13", value: "Old photometer" },
];

const statuses = {
  "11": { analyzerId: "11", status: "IN_SERVICE", reasonCount: 0 },
  "12": {
    analyzerId: "12",
    status: "OUT_OF_SERVICE",
    reasonCount: 2,
    firstReason: {
      code: "checkOverdue",
      eventTypeLabel: "Calibration",
      date: "2027-01-01",
    },
  },
};

const noop = () => {};

const panelProps = (
  onFieldChange: (field: string, value: string) => void = noop,
  editable = true,
) => ({
  domain: "CLINICAL",
  editable,
  editing: false,
  methods: [],
  analyzers,
  analyzerStatuses: statuses,
  noteDraft: { text: "", visibility: "I" },
  dilutionDraft: { measuredValue: "", factor: "" },
  sectionLayout: {},
  onSectionLayoutChange: noop,
  onFieldChange,
  onValueChange: noop,
  onNoteDraftChange: noop,
  onDilutionDraftChange: noop,
  actions: null,
  allowResultRejection: false,
  nceOpen: false,
  onNceOpenChange: noop,
  referralOrganizations: [],
  referralReasons: [],
  referralDraft: null,
  onReferralDraftChange: noop,
  rejectReasons: [],
  rejectDraft: null,
  onRejectDraftChange: noop,
  interpretationDraft: null,
  onInterpretationDraftChange: noop,
  nceDisposition: "NONE",
  onNceDispositionChange: noop,
  nceRejectReasonId: "",
  onNceRejectReasonChange: noop,
  onNceApplyDisposition: noop,
});

const panel = (
  row: Record<string, unknown>,
  onFieldChange?: (field: string, value: string) => void,
  editable?: boolean,
) => (
  <IntlProvider locale="en" messages={messages}>
    <ExpandedPanel
      {...(panelProps(onFieldChange, editable) as never)}
      row={row}
    />
  </IntlProvider>
);

const renderPanel = (
  row: Record<string, unknown>,
  onFieldChange?: (field: string, value: string) => void,
  editable?: boolean,
) => render(panel(row, onFieldChange, editable));

const key = worklistRowKey(baseRow);

describe("ExpandedPanel instrument status (OGC-1015)", () => {
  it("names each instrument's service status in the Analyzer options, and the name alone when it has none", () => {
    renderPanel(baseRow);
    const select = document.getElementById(`analyzer-${key}`) as HTMLElement;
    const options = within(select)
      .getAllByRole("option")
      .map((option) => option.textContent);
    expect(options).toEqual([
      messages["label.results.analyzer.none"],
      "Cobas c311 (In service)",
      "Balance B2 (Out of service)",
      "Old photometer",
    ]);
  });

  it("keeps an instrument that is out of service selectable and warns with its first reason once it is chosen", () => {
    const onFieldChange = vi.fn();
    const { rerender } = renderPanel(baseRow, onFieldChange);
    expect(
      screen.queryByTestId(`analyzer-status-${key}`),
    ).not.toBeInTheDocument();

    fireEvent.change(document.getElementById(`analyzer-${key}`)!, {
      target: { value: "12" },
    });
    expect(onFieldChange).toHaveBeenCalledWith("analyzerId", "12");

    rerender(panel({ ...baseRow, analyzerId: "12" }, onFieldChange));
    expect(screen.getByTestId(`analyzer-status-${key}-tag`)).toHaveTextContent(
      "Out of service",
    );
    const warning = screen.getByTestId(`analyzer-status-${key}-warning`);
    expect(warning).toHaveTextContent(messages["analyzer.picker.outOfService"]);
    expect(warning).toHaveTextContent(
      "Calibration overdue since 2027-01-01 (+1 more)",
    );
  });

  it("shows an instrument in service with its Tag and no warning, also where the row is read-only", () => {
    renderPanel({ ...baseRow, analyzerId: "11" }, noop, false);
    expect(screen.getByTestId(`analyzer-status-${key}-tag`)).toHaveTextContent(
      "In service",
    );
    expect(
      screen.queryByTestId(`analyzer-status-${key}-warning`),
    ).not.toBeInTheDocument();
  });

  it("marks the Analyzer field required and invalid while empty when the test records its instrument", () => {
    renderPanel({ ...baseRow, instrumentRequired: true });
    expect(screen.getByTestId(`analyzer-required-${key}`)).toHaveTextContent(
      messages["analyzer.picker.required"],
    );
    expect(
      screen.getByText(messages["analyzer.picker.instrumentRequired"]),
    ).toBeInTheDocument();
  });

  it("leaves the Analyzer field optional when the test does not record its instrument, or once one is named", () => {
    const { unmount } = renderPanel(baseRow);
    expect(
      screen.queryByTestId(`analyzer-required-${key}`),
    ).not.toBeInTheDocument();
    expect(
      screen.queryByText(messages["analyzer.picker.instrumentRequired"]),
    ).not.toBeInTheDocument();
    unmount();

    renderPanel({ ...baseRow, instrumentRequired: true, analyzerId: "11" });
    expect(
      screen.queryByText(messages["analyzer.picker.instrumentRequired"]),
    ).not.toBeInTheDocument();
  });
});
