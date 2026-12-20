import React from "react";
import { act, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { IntlProvider } from "react-intl";
import { beforeEach, describe, expect, it, vi } from "vitest";
import messages from "../../../languages/en.json";
import { getTextMacros } from "../../common/textMacro/TextMacroService";

vi.mock("../../utils/Utils", () => ({
  getFromOpenElisServer: vi.fn(),
}));
vi.mock("../../common/textMacro/TextMacroService", () => ({
  getTextMacros: vi.fn(),
}));
// eslint-disable-next-line import/first
import { getFromOpenElisServer } from "../../utils/Utils";
// eslint-disable-next-line import/first
import InterpretationSection from "./InterpretationSection";

const getMock = getFromOpenElisServer as ReturnType<typeof vi.fn>;

/**
 * #5034: scope interpretation buckets to the result component while preserving
 * test-wide buckets for legacy rows without a component ID.
 * A and B identify distinct result components; each test configures their buckets.
 * The fixtures do not assign primary or secondary component roles.
 */
describe("InterpretationSection component rule scoping", () => {
  it("shows A's suggestion on row A when only A has a rule", async () => {
    getMock.mockReset();
    getMock.mockImplementation((_url: string, cb: (body: unknown) => void) =>
      cb([
        {
          id: "rule-a",
          componentId: "A",
          valueMatch: ">10",
          text: "Suggestion for A",
          severity: "NORMAL",
          displayOrder: 1,
        },
      ]),
    );

    render(
      <IntlProvider locale="en" messages={messages}>
        <InterpretationSection
          testId="7"
          componentId="A"
          draft={null}
          onDraftChange={vi.fn()}
          editable
          openOverride={true}
          onToggle={vi.fn()}
        />
      </IntlProvider>,
    );
    const suggestion = await screen.findByText("Suggestion for A");
    expect(suggestion).toBeInTheDocument();
  });

  it("shows no A suggestion on row B when B has no rules", async () => {
    getMock.mockReset();
    getMock.mockImplementation((_url: string, cb: (body: unknown) => void) =>
      cb([
        {
          id: "rule-a",
          componentId: "A",
          valueMatch: ">10",
          text: "Suggestion for A",
          severity: "NORMAL",
          displayOrder: 1,
        },
      ]),
    );

    render(
      <IntlProvider locale="en" messages={messages}>
        <InterpretationSection
          testId="7"
          componentId="B"
          draft={null}
          onDraftChange={vi.fn()}
          editable
          openOverride={true}
          onToggle={vi.fn()}
        />
      </IntlProvider>,
    );

    // Wait for interpretation loading to complete before asserting bucket absence.
    await screen.findByRole("textbox");
    expect(screen.queryByText("Suggestion for A")).not.toBeInTheDocument();
  });

  it("shows B's suggestion and excludes A's on row B when both have rules", async () => {
    getMock.mockReset();
    getMock.mockImplementation((_url: string, cb: (body: unknown) => void) =>
      cb([
        {
          id: "rule-a",
          componentId: "A",
          valueMatch: ">10",
          text: "Suggestion for A",
        },
        {
          id: "rule-b",
          componentId: "B",
          valueMatch: "<5",
          text: "Suggestion for B",
        },
      ]),
    );

    render(
      <IntlProvider locale="en" messages={messages}>
        <InterpretationSection
          testId="7"
          componentId="B"
          draft={null}
          onDraftChange={vi.fn()}
          editable
          openOverride={true}
          onToggle={vi.fn()}
        />
      </IntlProvider>,
    );

    expect(await screen.findByText("Suggestion for B")).toBeInTheDocument();
    expect(screen.queryByText("Suggestion for A")).not.toBeInTheDocument();
  });

  it('excludes a rule without a component ID when the row ID is the literal "undefined"', async () => {
    // Missing component IDs must be excluded before string-normalized comparison.
    getMock.mockReset();
    getMock.mockImplementation((_url: string, cb: (body: unknown) => void) =>
      cb([
        {
          id: "rule-without-component",
          valueMatch: ">10",
          text: "Suggestion without a component",
        },
      ]),
    );

    render(
      <IntlProvider locale="en" messages={messages}>
        <InterpretationSection
          testId="7"
          componentId="undefined"
          draft={null}
          onDraftChange={vi.fn()}
          editable
          openOverride={true}
          onToggle={vi.fn()}
        />
      </IntlProvider>,
    );

    await screen.findByRole("textbox");
    expect(
      screen.queryByText("Suggestion without a component"),
    ).not.toBeInTheDocument();
  });

  it("shows both A and B suggestions on a legacy row without a component ID", async () => {
    getMock.mockReset();
    getMock.mockImplementation((_url: string, cb: (body: unknown) => void) =>
      cb([
        {
          id: "rule-a",
          componentId: "A",
          valueMatch: ">10",
          text: "Suggestion for A",
        },
        {
          id: "rule-b",
          componentId: "B",
          valueMatch: "<5",
          text: "Suggestion for B",
        },
      ]),
    );

    render(
      <IntlProvider locale="en" messages={messages}>
        <InterpretationSection
          testId="7"
          draft={null}
          onDraftChange={vi.fn()}
          editable
          openOverride={true}
          onToggle={vi.fn()}
        />
      </IntlProvider>,
    );

    expect(await screen.findByText("Suggestion for A")).toBeInTheDocument();
    expect(screen.getByText("Suggestion for B")).toBeInTheDocument();
  });

  it('shows the rule with numeric component ID 1 on the row with string ID "1"', async () => {
    getMock.mockReset();
    getMock.mockImplementation((_url: string, cb: (body: unknown) => void) =>
      cb([
        {
          id: "rule-1",
          componentId: 1,
          valueMatch: ">10",
          text: "Suggestion for component 1",
        },
      ]),
    );

    render(
      <IntlProvider locale="en" messages={messages}>
        <InterpretationSection
          testId="7"
          componentId="1"
          draft={null}
          onDraftChange={vi.fn()}
          editable
          openOverride={true}
          onToggle={vi.fn()}
        />
      </IntlProvider>,
    );

    expect(
      await screen.findByText("Suggestion for component 1"),
    ).toBeInTheDocument();
  });
});

/**
 * OGC-1458: a select-list result and a bucket's match are dictionary ids. The
 * tech reads the option text the admin configured, never the id.
 */
describe("InterpretationSection on a select-list result", () => {
  beforeEach(() => {
    getMock.mockReset();
    getMock.mockImplementation((_url: string, cb: (body: unknown) => void) =>
      cb([
        {
          id: "b1",
          valueMatch: "1958",
          text: "Grade one",
          severity: "ABNORMAL",
          displayOrder: 1,
        },
      ]),
    );
  });

  it("names the option in the banner and the bucket, not its dictionary id", async () => {
    render(
      <IntlProvider locale="en" messages={messages}>
        <InterpretationSection
          testId="7"
          resultValue="1958"
          dictionaryOptions={[
            { id: "1958", value: "1" },
            { id: "1959", value: "2" },
          ]}
          draft={null}
          onDraftChange={vi.fn()}
          editable
          openOverride={true}
          onToggle={vi.fn()}
        />
      </IntlProvider>,
    );

    const banner = await screen.findByTestId("interpretation-rule");
    expect(banner).toHaveTextContent("the entered value 1 falls in 1.");
    expect(banner).not.toHaveTextContent("1958");
    expect(screen.getByTestId("bucket-1958")).not.toHaveTextContent("1958");
  });

  it("marks bucket as applied when latestInterpretation matches and draft is null", async () => {
    render(
      <IntlProvider locale="en" messages={messages}>
        <InterpretationSection
          testId="7"
          resultValue="1958"
          dictionaryOptions={[
            { id: "1958", value: "1" },
            { id: "1959", value: "2" },
          ]}
          latestInterpretation="Grade one"
          draft={null}
          onDraftChange={vi.fn()}
          editable
          openOverride={true}
          onToggle={vi.fn()}
        />
      </IntlProvider>,
    );

    const bucketBtn = await screen.findByTestId("bucket-1958");
    expect(bucketBtn).toHaveClass("unifiedBucket--applied");
  });
});

describe("InterpretationSection phrases", () => {
  it("offers interpretation phrases in the free-text interpretation", async () => {
    getMock.mockReset();
    getMock.mockImplementation((_url: string, cb: (body: unknown) => void) =>
      cb([]),
    );
    const macros = getTextMacros as ReturnType<typeof vi.fn>;
    macros.mockReset();
    macros.mockResolvedValue([
      {
        id: "rpt",
        code: ".rpt",
        expansionText: "Repeated and confirmed.",
        category: "RESULT_NOTES",
      },
    ]);
    const onDraftChange = vi.fn();
    const user = userEvent.setup();
    render(
      <IntlProvider locale="en" messages={messages}>
        <InterpretationSection
          testId="7"
          componentId="A"
          draft=""
          onDraftChange={onDraftChange}
          editable
          openOverride={true}
          onToggle={vi.fn()}
        />
      </IntlProvider>,
    );

    const field = screen.getByLabelText("Interpretation (free text)");
    expect(screen.getByText("Type . for phrases")).toBeInTheDocument();
    await user.click(field);

    expect(macros).toHaveBeenCalledWith(
      "RESULT_INTERPRETATION",
      expect.any(AbortSignal),
    );
  });

  it("tells the page while a code typed in the interpretation waits for the phrases", async () => {
    getMock.mockReset();
    getMock.mockImplementation((_url: string, cb: (body: unknown) => void) =>
      cb([]),
    );
    const macros = getTextMacros as ReturnType<typeof vi.fn>;
    macros.mockReset();
    let arrive: () => void = () => undefined;
    macros.mockImplementation(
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
    const onPendingChange = vi.fn();
    const Harness = () => {
      const [draft, setDraft] = React.useState<string | null>("");
      return (
        <InterpretationSection
          testId="7"
          componentId="A"
          draft={draft}
          onDraftChange={setDraft}
          editable
          openOverride={true}
          onToggle={vi.fn()}
          onPendingChange={onPendingChange}
        />
      );
    };
    const user = userEvent.setup();
    render(
      <IntlProvider locale="en" messages={messages}>
        <Harness />
      </IntlProvider>,
    );

    const field = screen.getByLabelText("Interpretation (free text)");
    await user.click(field);
    await user.type(field, ".rpt ");
    expect(onPendingChange).toHaveBeenLastCalledWith(true);

    await act(async () => arrive());

    expect(onPendingChange).toHaveBeenLastCalledWith(false);
    expect(field).toHaveValue("Repeated and confirmed. ");
  });
});
