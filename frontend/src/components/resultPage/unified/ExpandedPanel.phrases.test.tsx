import React from "react";
import { act, render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { IntlProvider } from "react-intl";
import { vi } from "vitest";
import messages from "../../../languages/en.json";
import { getTextMacros } from "../../common/textMacro/TextMacroService";
import ExpandedPanel from "./ExpandedPanel";

vi.mock("../../utils/Utils", () => ({
  getFromOpenElisServer: vi.fn(),
  postToOpenElisServerFullResponse: vi.fn(),
  postToOpenElisServer: vi.fn(),
}));
vi.mock("../../nonconform/common/InlineNceForm", () => ({
  default: () => <div data-testid="inline-nce-form" />,
}));
vi.mock("../../common/textMacro/TextMacroService", () => ({
  getTextMacros: vi.fn(),
}));

const getTextMacrosMock = getTextMacros as ReturnType<typeof vi.fn>;

const row = {
  id: "1",
  analysisId: "1",
  testName: "Glucose",
  resultValue: "5",
  resultType: "N",
};

const noop = () => undefined;

type NoteDraft = { text: string; visibility: "I" | "E" };

const Harness = ({
  onNote,
  onPhrasePendingChange,
  sectionLayout = {},
}: {
  onNote: (draft: NoteDraft) => void;
  onPhrasePendingChange?: (field: string, pending: boolean) => void;
  sectionLayout?: Record<string, boolean>;
}) => {
  const [noteDraft, setNoteDraft] = React.useState<NoteDraft>({
    text: "",
    visibility: "E",
  });
  const [interpretationDraft, setInterpretationDraft] = React.useState<
    string | null
  >(null);
  return (
    <IntlProvider locale="en" messages={messages}>
      <ExpandedPanel
        row={row}
        domain="CLINICAL"
        editable={true}
        editing={false}
        methods={[]}
        analyzers={[]}
        noteDraft={noteDraft}
        dilutionDraft={{ measuredValue: "", factor: "" }}
        sectionLayout={sectionLayout}
        onSectionLayoutChange={noop}
        onFieldChange={noop}
        onValueChange={noop}
        onNoteDraftChange={(draft: NoteDraft) => {
          setNoteDraft(draft);
          onNote(draft);
        }}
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
        interpretationDraft={interpretationDraft}
        onInterpretationDraftChange={setInterpretationDraft}
        nceDisposition="NONE"
        onNceDispositionChange={noop}
        nceRejectReasonId=""
        onNceRejectReasonChange={noop}
        onNceApplyDisposition={noop}
        onPhrasePendingChange={onPhrasePendingChange}
      />
    </IntlProvider>
  );
};

describe("ExpandedPanel note phrases", () => {
  beforeEach(() => {
    getTextMacrosMock.mockReset();
    getTextMacrosMock.mockResolvedValue([
      {
        id: "rpt",
        code: ".rpt",
        expansionText: "Repeated and confirmed.",
        category: "RESULT_NOTES",
      },
      {
        id: "haem",
        code: ".haem",
        expansionText: "Haemolysed sample, interpret with caution.",
        category: "SAMPLE_QUALITY",
      },
    ]);
  });

  it("offers result-note phrases in the note and keeps the inserted text, never the code", async () => {
    const onNote = vi.fn();
    const user = userEvent.setup();
    render(<Harness onNote={onNote} />);

    const note = screen.getByLabelText("Notes");
    expect(screen.getByText("Type . for phrases")).toBeInTheDocument();
    await user.click(note);
    await user.type(note, "Glucose .ha");

    expect(getTextMacrosMock).toHaveBeenCalledWith(
      "RESULT_NOTE",
      expect.any(AbortSignal),
    );
    const quality = await screen.findByRole("group", {
      name: "Sample quality",
    });
    expect(within(quality).getByRole("option")).toHaveTextContent(
      "Haemolysed sample",
    );
    await user.keyboard("{Enter}");

    expect(note).toHaveValue(
      "Glucose Haemolysed sample, interpret with caution.",
    );
    expect(onNote).toHaveBeenLastCalledWith({
      text: "Glucose Haemolysed sample, interpret with caution.",
      visibility: "E",
    });
  });

  it("tells the page while a code typed in the note waits for the phrases", async () => {
    let arrive: () => void = noop;
    getTextMacrosMock.mockImplementation(
      () =>
        new Promise((resolve) => {
          arrive = () =>
            resolve([
              {
                id: "rpt",
                code: ".rpt",
                expansionText: "Repeated and confirmed.",
                category: "RESULT_NOTES",
              },
            ]);
        }),
    );
    const onPhrasePendingChange = vi.fn();
    const user = userEvent.setup();
    render(
      <Harness
        onNote={vi.fn()}
        onPhrasePendingChange={onPhrasePendingChange}
      />,
    );

    const note = screen.getByLabelText("Notes");
    await user.click(note);
    await user.type(note, ".rpt ");
    expect(onPhrasePendingChange).toHaveBeenLastCalledWith("note", true);

    await act(async () => arrive());

    expect(onPhrasePendingChange).toHaveBeenLastCalledWith("note", false);
    expect(note).toHaveValue("Repeated and confirmed. ");
  });

  it("tells the page while a code typed in the interpretation waits for the phrases", async () => {
    let arrive: () => void = noop;
    getTextMacrosMock.mockImplementation(
      () =>
        new Promise((resolve) => {
          arrive = () =>
            resolve([
              {
                id: "rpt",
                code: ".rpt",
                expansionText: "Repeated and confirmed.",
                category: "RESULT_NOTES",
              },
            ]);
        }),
    );
    const onPhrasePendingChange = vi.fn();
    const user = userEvent.setup();
    render(
      <Harness
        onNote={vi.fn()}
        onPhrasePendingChange={onPhrasePendingChange}
        sectionLayout={{ interpretation: true }}
      />,
    );

    const interpretation = screen.getByLabelText("Interpretation (free text)");
    await user.click(interpretation);
    await user.type(interpretation, ".rpt ");
    expect(onPhrasePendingChange).toHaveBeenLastCalledWith(
      "interpretation",
      true,
    );

    await act(async () => arrive());

    expect(onPhrasePendingChange).toHaveBeenLastCalledWith(
      "interpretation",
      false,
    );
  });
});
