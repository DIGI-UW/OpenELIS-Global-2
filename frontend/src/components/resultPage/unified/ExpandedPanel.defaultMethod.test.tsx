import React from "react";
import { render } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import { IntlProvider } from "react-intl";
import { beforeEach, describe, expect, it, vi } from "vitest";
import messages from "../../../languages/en.json";
import { getFromOpenElisServer } from "../../utils/Utils";
import { clearMethodChoices } from "./methodChoices";

vi.mock("../../utils/Utils", () => ({
  getFromOpenElisServer: vi.fn(),
  postToOpenElisServerFullResponse: vi.fn(),
  postToOpenElisServer: vi.fn(),
}));
vi.mock("../../nonconform/common/InlineNceForm", () => ({
  default: () => <div data-testid="inline-nce-form" />,
}));

// eslint-disable-next-line import/first
import ExpandedPanel from "./ExpandedPanel";

const methods = [
  { id: "41", value: "STAIN" },
  { id: "48", value: "AUTO" },
];

const baseRow = {
  id: "1",
  analysisId: "1",
  testId: "4",
  testName: "Glucose",
  resultValue: "5",
  resultType: "N",
};

const noop = () => {};

const renderPanel = (
  row: Record<string, unknown>,
  {
    editable = true,
    onFieldChange = vi.fn(),
  }: { editable?: boolean; onFieldChange?: ReturnType<typeof vi.fn> } = {},
) =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <ExpandedPanel
        row={row}
        domain="CLINICAL"
        editable={editable}
        editing={false}
        methods={methods}
        analyzers={[]}
        noteDraft={{ text: "", visibility: "I" }}
        dilutionDraft={{ measuredValue: "", factor: "" }}
        sectionLayout={{}}
        onSectionLayoutChange={noop}
        onFieldChange={onFieldChange}
        onValueChange={noop}
        onNoteDraftChange={noop}
        onDilutionDraftChange={noop}
        actions={null}
        allowResultRejection={false}
        nceOpen={false}
        onNceOpenChange={noop}
        referralOrganizations={[]}
        referralReasons={[]}
        referralDraft={null}
        onReferralDraftChange={noop}
        rejectReasons={[]}
        rejectDraft={null}
        onRejectDraftChange={noop}
        interpretationDraft={null}
        onInterpretationDraftChange={noop}
        nceDisposition="NONE"
        onNceDispositionChange={noop}
        nceRejectReasonId=""
        onNceRejectReasonChange={noop}
        onNceApplyDisposition={noop}
      />
    </IntlProvider>,
  );

describe("ExpandedPanel default method pre-selection", () => {
  beforeEach(() => {
    clearMethodChoices();
    vi.mocked(getFromOpenElisServer).mockReset();
    vi.mocked(getFromOpenElisServer).mockImplementation(
      (url: string, callback: (r: unknown) => void) => {
        if (url === "/rest/methods-for-test/4") {
          callback({ methods, defaultMethodId: "48" });
        }
      },
    );
  });

  it("visually pre-selects the test default method without marking the row dirty", async () => {
    const onFieldChange = vi.fn();
    const { container } = renderPanel(baseRow, { onFieldChange });

    await waitFor(() => {
      const select = container.querySelector(
        "select[id^='method-']",
      ) as HTMLSelectElement;
      expect(select?.value).toBe("48");
    });
    expect(onFieldChange).not.toHaveBeenCalled();
  });

  it("does not overwrite an already-recorded method", async () => {
    const onFieldChange = vi.fn();
    const { container } = renderPanel(
      { ...baseRow, testMethod: "41" },
      { onFieldChange },
    );

    await waitFor(() => {
      const select = container.querySelector(
        "select[id^='method-']",
      ) as HTMLSelectElement;
      expect(select?.value).toBe("41");
    });
    expect(onFieldChange).not.toHaveBeenCalled();
  });

  it("does not pre-select when the row is not editable", async () => {
    const onFieldChange = vi.fn();
    renderPanel(baseRow, { editable: false, onFieldChange });

    await waitFor(() =>
      expect(getFromOpenElisServer).toHaveBeenCalledWith(
        "/rest/methods-for-test/4",
        expect.any(Function),
      ),
    );
    expect(onFieldChange).not.toHaveBeenCalled();
  });
});
