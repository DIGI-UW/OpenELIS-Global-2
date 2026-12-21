vi.mock("./TextMacroService", () => ({
  getTextMacros: vi.fn(),
}));

import React from "react";
import { act, render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { IntlProvider } from "react-intl";
import { Modal } from "@carbon/react";
import messages from "../../../languages/en.json";
import MacroTextArea from "./MacroTextArea";
import { getTextMacros } from "./TextMacroService";

const macros = [
  {
    id: "gpc",
    code: ".gpc",
    expansionText: "Gram-positive cocci",
    category: "GRAM_STAIN",
    contexts: ["MICROBIOLOGY_CULTURE_READING"],
  },
  {
    id: "ng24",
    code: ".ng24",
    expansionText: "No growth at 24 hours",
    category: "CULTURE",
    contexts: ["MICROBIOLOGY_CULTURE_READING"],
  },
];

const renderField = ({
  initialValue = "",
  maxLength,
  context = "MICROBIOLOGY_CULTURE_READING",
  onPendingChange,
} = {}) => {
  const Harness = () => {
    const [value, setValue] = React.useState(initialValue);
    return (
      <>
        <button type="button">Before</button>
        <MacroTextArea
          id="reading-note"
          labelText="Reading note"
          context={context}
          maxLength={maxLength}
          value={value}
          onChange={(event) => setValue(event.target.value)}
          onPendingChange={onPendingChange}
        />
        <button type="button">After</button>
      </>
    );
  };
  return render(
    <IntlProvider locale="en" messages={messages}>
      <Harness />
    </IntlProvider>,
  );
};

beforeEach(() => {
  vi.clearAllMocks();
  getTextMacros.mockResolvedValue(macros);
});

describe("MacroTextArea", () => {
  it("expands an exact code on Space and persists only plain text", async () => {
    const user = userEvent.setup();
    renderField();

    const field = screen.getByLabelText("Reading note");
    await user.click(field);
    await user.type(field, "Observed: .gpc ");

    expect(field).toHaveValue("Observed: Gram-positive cocci ");
    expect(getTextMacros).toHaveBeenCalledWith(
      "MICROBIOLOGY_CULTURE_READING",
      expect.any(AbortSignal),
    );
  });

  it("replaces only the code at the caret and keeps the text on both sides", async () => {
    const user = userEvent.setup();
    renderField({ initialValue: "Seen  today" });

    const field = screen.getByLabelText("Reading note");
    await user.click(field);
    field.setSelectionRange(5, 5);
    await user.type(field, ".gpc ", {
      initialSelectionStart: 5,
      initialSelectionEnd: 5,
    });

    expect(field).toHaveValue("Seen Gram-positive cocci today");
  });

  it("supports discoverable keyboard selection and shows each phrase category", async () => {
    const user = userEvent.setup();
    renderField();

    const field = screen.getByLabelText("Reading note");
    await user.click(field);
    await user.type(field, ".ng");
    const group = await screen.findByRole("group", { name: "Culture" });
    const option = within(group).getByRole("option", {
      name: /\.ng24.*No growth/,
    });
    expect(option).toBeInTheDocument();
    expect(field).toHaveAttribute(
      "aria-controls",
      "reading-note-macro-options",
    );
    expect(field).toHaveAttribute(
      "aria-activedescendant",
      "reading-note-macro-options-ng24",
    );

    await user.keyboard("{ArrowDown}{Enter}");

    expect(field).toHaveValue("No growth at 24 hours");
    expect(field).toHaveFocus();
    expect(screen.getByText("Inserted .ng24.")).toBeInTheDocument();
  });

  it("supports pointer selection and returns focus to the controlled field", async () => {
    const user = userEvent.setup();
    renderField();

    const field = screen.getByLabelText("Reading note");
    await user.click(field);
    await user.type(field, ".gp");
    const gramStain = await screen.findByRole("group", { name: "Gram stain" });
    await user.click(
      within(gramStain).getByRole("option", {
        name: /\.gpc.*Gram-positive cocci/,
      }),
    );

    expect(field).toHaveValue("Gram-positive cocci");
    expect(field).toHaveFocus();
  });

  it("leaves unknown codes unchanged and closes suggestions on Escape", async () => {
    const user = userEvent.setup();
    renderField();

    const field = screen.getByLabelText("Reading note");
    await user.click(field);
    await user.type(field, ".unknown");
    await user.keyboard("{Escape} ");

    expect(field).toHaveValue(".unknown ");
    expect(screen.queryByRole("listbox")).not.toBeInTheDocument();
  });

  it("closes only the suggestions on Escape inside a dialog, then lets Escape close the dialog", async () => {
    const user = userEvent.setup();
    const onRequestClose = vi.fn();
    const Harness = () => {
      const [value, setValue] = React.useState("");
      return (
        <Modal open modalHeading="Add reading" onRequestClose={onRequestClose}>
          <MacroTextArea
            id="reading-note"
            labelText="Reading note"
            context="MICROBIOLOGY_CULTURE_READING"
            value={value}
            onChange={(event) => setValue(event.target.value)}
          />
        </Modal>
      );
    };
    render(
      <IntlProvider locale="en" messages={messages}>
        <Harness />
      </IntlProvider>,
    );

    const field = screen.getByLabelText("Reading note");
    await user.click(field);
    await user.type(field, "Plate read: .ng");
    expect(await screen.findByRole("listbox")).toBeInTheDocument();

    await user.keyboard("{Escape}");

    expect(screen.queryByRole("listbox")).not.toBeInTheDocument();
    expect(onRequestClose).not.toHaveBeenCalled();
    expect(field).toHaveValue("Plate read: .ng");

    await user.keyboard("{Escape}");

    expect(onRequestClose).toHaveBeenCalledTimes(1);
  });

  it("does not expand a phrase that would exceed the field limit", async () => {
    const user = userEvent.setup();
    renderField({ maxLength: 10 });

    const field = screen.getByLabelText("Reading note");
    await user.click(field);
    await user.type(field, ".gpc ");

    expect(field).toHaveValue(".gpc ");
    expect(
      screen.getByText(
        ".gpc was not inserted because the text would be longer than this field allows.",
      ),
    ).toBeInTheDocument();
  });

  it("tells the user to type a period for phrases", () => {
    renderField();

    expect(screen.getByText("Type . for phrases")).toBeInTheDocument();
  });

  it("lists phrases under a heading per category, with its helper text and no tooltip", async () => {
    getTextMacros.mockResolvedValue([
      {
        id: "rpt",
        code: ".rpt",
        expansionText: "Repeated and confirmed.",
        category: "RESULT_NOTES",
      },
      {
        id: "dil",
        code: ".dil",
        expansionText: "Result from a diluted sample.",
        category: "RESULT_NOTES",
      },
      {
        id: "haem",
        code: ".haem",
        expansionText: "Haemolysed sample, interpret with caution.",
        category: "SAMPLE_QUALITY",
      },
    ]);
    const user = userEvent.setup();
    renderField({ context: "RESULT_NOTE" });

    const field = screen.getByLabelText("Reading note");
    await user.click(field);
    await user.type(field, ".");

    const groups = await screen.findAllByRole("group");
    expect(groups.map((group) => group.getAttribute("aria-label"))).toEqual([
      "Result notes",
      "Sample quality",
    ]);
    expect(
      within(groups[0])
        .getAllByRole("option")
        .map((option) => option.id),
    ).toEqual([
      "reading-note-macro-options-rpt",
      "reading-note-macro-options-dil",
    ]);
    expect(
      within(groups[0]).getByText(
        "Notes on a result: repeats, dilutions, and checks done.",
      ),
    ).toBeInTheDocument();
    expect(
      within(groups[1]).getByText(
        "The state of the sample and how it limits the result.",
      ),
    ).toBeInTheDocument();
    expect(
      document.querySelector(".text-macro-field__popover [title]"),
    ).toBeNull();
    expect(screen.queryByRole("tooltip")).not.toBeInTheDocument();
  });

  it("moves through the list in the order the headings show it", async () => {
    getTextMacros.mockResolvedValue([
      { id: "a", code: ".a1", expansionText: "Alpha", category: "CULTURE" },
      { id: "b", code: ".b1", expansionText: "Beta", category: "GRAM_STAIN" },
      { id: "c", code: ".c1", expansionText: "Gamma", category: "CULTURE" },
    ]);
    const user = userEvent.setup();
    renderField();

    const field = screen.getByLabelText("Reading note");
    await user.click(field);
    await user.type(field, ".");
    const culture = await screen.findByRole("group", { name: "Culture" });
    expect(
      within(culture)
        .getAllByRole("option")
        .map((option) => option.id),
    ).toEqual(["reading-note-macro-options-a", "reading-note-macro-options-c"]);

    await user.keyboard("{ArrowDown}");
    expect(field).toHaveAttribute(
      "aria-activedescendant",
      "reading-note-macro-options-c",
    );
    await user.keyboard("{ArrowDown}{Enter}");
    expect(field).toHaveValue("Beta");
  });

  it("opens the list for a code two of the field's categories share instead of expanding it", async () => {
    getTextMacros.mockResolvedValue([
      {
        id: "rc-result",
        code: ".rc",
        expansionText: "Repeated and confirmed.",
        category: "RESULT_NOTES",
      },
      {
        id: "rc-report",
        code: ".rc",
        expansionText: "Recollection recommended.",
        category: "REPORTING",
      },
      {
        id: "rcx",
        code: ".rcx",
        expansionText: "Recheck after calibration.",
        category: "RESULT_NOTES",
      },
    ]);
    const user = userEvent.setup();
    renderField({ context: "RESULT_NOTE" });

    const field = screen.getByLabelText("Reading note");
    await user.click(field);
    await user.type(field, ".rc ");

    expect(field).toHaveValue(".rc");
    const options = await screen.findAllByRole("option");
    expect(options.map((option) => option.id)).toEqual([
      "reading-note-macro-options-rc-result",
      "reading-note-macro-options-rc-report",
    ]);
    expect(
      screen.getByText("2 phrases use .rc. Choose one."),
    ).toBeInTheDocument();

    await user.keyboard("{ArrowDown}{Enter}");
    expect(field).toHaveValue("Recollection recommended.");
  });

  it("still expands a code that only one of the field's phrases uses", async () => {
    getTextMacros.mockResolvedValue([
      {
        id: "rc-result",
        code: ".rc",
        expansionText: "Repeated and confirmed.",
        category: "RESULT_NOTES",
      },
      {
        id: "rcx",
        code: ".rcx",
        expansionText: "Recheck after calibration.",
        category: "RESULT_NOTES",
      },
    ]);
    const user = userEvent.setup();
    renderField({ context: "RESULT_NOTE" });

    const field = screen.getByLabelText("Reading note");
    await user.click(field);
    await user.type(field, ".rc ");

    expect(field).toHaveValue("Repeated and confirmed. ");
  });

  describe("when a code and Space come before the phrases have loaded", () => {
    const deferredLoad = () => {
      let settle;
      getTextMacros.mockReturnValue(
        new Promise((resolve, reject) => {
          settle = { resolve, reject };
        }),
      );
      return () => settle;
    };

    it("expands the code once the phrases arrive", async () => {
      const settle = deferredLoad();
      const user = userEvent.setup();
      renderField();

      const field = screen.getByLabelText("Reading note");
      await user.click(field);
      await user.type(field, "Seen .gpc ");
      expect(field).toHaveValue("Seen .gpc");

      await act(async () => settle().resolve(macros));

      expect(field).toHaveValue("Seen Gram-positive cocci ");
    });

    it("types the held space when no phrase uses the code", async () => {
      const settle = deferredLoad();
      const user = userEvent.setup();
      renderField();

      const field = screen.getByLabelText("Reading note");
      await user.click(field);
      await user.type(field, "Seen .zz ");

      await act(async () => settle().resolve(macros));

      expect(field).toHaveValue("Seen .zz ");
    });

    it("types a second Space at once while the phrases are still loading", async () => {
      const settle = deferredLoad();
      const user = userEvent.setup();
      renderField();

      const field = screen.getByLabelText("Reading note");
      await user.click(field);
      await user.type(field, "Seen .gpc  ");
      expect(field).toHaveValue("Seen .gpc ");

      await act(async () => settle().resolve(macros));

      expect(field).toHaveValue("Seen .gpc ");
    });

    const nextFrame = () =>
      act(() => new Promise((resolve) => requestAnimationFrame(resolve)));

    it("keeps the caret after text typed on while the phrases load", async () => {
      const settle = deferredLoad();
      const user = userEvent.setup();
      renderField();

      const field = screen.getByLabelText("Reading note");
      await user.click(field);
      await user.type(field, "Seen .gpc abc");
      expect(field).toHaveValue("Seen .gpcabc");

      await act(async () => settle().resolve(macros));
      await nextFrame();
      await user.keyboard("XYZ");

      expect(field).toHaveValue("Seen Gram-positive cocci abcXYZ");
    });

    it("keeps the caret after text typed on when no phrase uses the code", async () => {
      const settle = deferredLoad();
      const user = userEvent.setup();
      renderField();

      const field = screen.getByLabelText("Reading note");
      await user.click(field);
      await user.type(field, "Seen .zz abc");

      await act(async () => settle().resolve(macros));
      await nextFrame();
      await user.keyboard("XYZ");

      expect(field).toHaveValue("Seen .zz abcXYZ");
    });

    it("types the held space when the phrases cannot load", async () => {
      const settle = deferredLoad();
      const user = userEvent.setup();
      renderField();

      const field = screen.getByLabelText("Reading note");
      await user.click(field);
      await user.type(field, "Seen .gpc ");

      await act(async () => settle().reject(new Error("offline")));

      expect(field).toHaveValue("Seen .gpc ");
    });

    it("drops the code on Escape: the Space is typed and no phrase replaces the code", async () => {
      const settle = deferredLoad();
      const user = userEvent.setup();
      renderField();

      const field = screen.getByLabelText("Reading note");
      await user.click(field);
      await user.type(field, "Seen .gpc {Escape}");
      expect(field).toHaveValue("Seen .gpc ");

      await act(async () => settle().resolve(macros));

      expect(field).toHaveValue("Seen .gpc ");
    });

    it("drops the code on Escape after the list was closed", async () => {
      const settle = deferredLoad();
      const user = userEvent.setup();
      renderField();

      const field = screen.getByLabelText("Reading note");
      await user.click(field);
      await user.type(field, "Seen .gpc{Escape} {Escape}");
      expect(field).toHaveValue("Seen .gpc ");

      await act(async () => settle().resolve(macros));

      expect(field).toHaveValue("Seen .gpc ");
    });

    it("lets Tab move on at once, as it does when no phrase uses the code", async () => {
      const settle = deferredLoad();
      const user = userEvent.setup();
      renderField();

      const field = screen.getByLabelText("Reading note");
      await user.click(field);
      await user.type(field, "Seen .zz");
      await user.tab();

      expect(screen.getByRole("button", { name: "After" })).toHaveFocus();
      await act(async () => settle().resolve(macros));
      expect(field).toHaveValue("Seen .zz");
      expect(screen.getByRole("button", { name: "After" })).toHaveFocus();
    });

    it("tells the form a code waits for the phrases, and when it no longer does", async () => {
      const settle = deferredLoad();
      const onPendingChange = vi.fn();
      const user = userEvent.setup();
      renderField({ onPendingChange });

      const field = screen.getByLabelText("Reading note");
      await user.click(field);
      await user.type(field, "Seen .gpc");
      expect(onPendingChange).not.toHaveBeenCalled();
      await user.keyboard(" ");
      expect(onPendingChange).toHaveBeenLastCalledWith(true);

      await act(async () => settle().resolve(macros));

      expect(onPendingChange).toHaveBeenLastCalledWith(false);
      expect(onPendingChange).toHaveBeenCalledTimes(2);
      expect(field).toHaveValue("Seen Gram-positive cocci ");
    });

    it("tells the form when Escape drops the code", async () => {
      deferredLoad();
      const onPendingChange = vi.fn();
      const user = userEvent.setup();
      renderField({ onPendingChange });

      const field = screen.getByLabelText("Reading note");
      await user.click(field);
      await user.type(field, "Seen .gpc ");
      expect(onPendingChange).toHaveBeenLastCalledWith(true);
      await user.keyboard("{Escape}");

      expect(onPendingChange).toHaveBeenLastCalledWith(false);
    });

    describe("when the field goes away while the code waits", () => {
      const Row = ({ id, stored, onStore, onPendingChange }) => {
        const [text, setText] = React.useState(stored);
        return (
          <MacroTextArea
            id={id}
            labelText={`Note ${id}`}
            context="MICROBIOLOGY_CULTURE_READING"
            value={text}
            onChange={(event) => {
              setText(event.target.value);
              onStore(event.target.value);
            }}
            onPendingChange={onPendingChange}
          />
        );
      };

      const renderRows = ({ pendingA = vi.fn(), pendingB = vi.fn() } = {}) => {
        const Page = () => {
          const [stored, setStored] = React.useState({ a: "", b: "" });
          const [shown, setShown] = React.useState("a");
          const store = (key) => (text) =>
            setStored((current) => ({ ...current, [key]: text }));
          return (
            <>
              {shown === "a" && (
                <Row
                  id="row-note"
                  stored={stored.a}
                  onStore={store("a")}
                  onPendingChange={pendingA}
                />
              )}
              {shown === "b" && (
                <Row
                  id="row-note"
                  stored={stored.b}
                  onStore={store("b")}
                  onPendingChange={pendingB}
                />
              )}
              <button type="button" onClick={() => setShown(null)}>
                Collapse
              </button>
              <button type="button" onClick={() => setShown("a")}>
                Show A
              </button>
              <button type="button" onClick={() => setShown("b")}>
                Show B
              </button>
              <output data-testid="stored-a">{stored.a}</output>
              <output data-testid="stored-b">{stored.b}</output>
            </>
          );
        };
        return render(
          <IntlProvider locale="en" messages={messages}>
            <Page />
          </IntlProvider>,
        );
      };

      const typeAndCollapse = async (user, text) => {
        const field = screen.getByLabelText("Note row-note");
        await user.click(field);
        await user.type(field, text);
        await user.click(screen.getByRole("button", { name: "Collapse" }));
        expect(screen.queryByLabelText("Note row-note")).toBeNull();
      };

      it("finishes the phrase request and gives the form the phrase, then tells it the wait is over", async () => {
        const settle = deferredLoad();
        const pendingA = vi.fn();
        const user = userEvent.setup();
        renderRows({ pendingA });

        await typeAndCollapse(user, "Seen .gpc ");
        expect(screen.getByTestId("stored-a")).toHaveTextContent(
          /^Seen \.gpc$/,
        );
        expect(pendingA).toHaveBeenLastCalledWith(true);
        expect(getTextMacros.mock.calls[0][1].aborted).toBe(false);

        await act(async () => settle().resolve(macros));

        expect(screen.getByTestId("stored-a").textContent).toBe(
          "Seen Gram-positive cocci ",
        );
        expect(pendingA).toHaveBeenLastCalledWith(false);
      });

      it("types the Space when the phrases cannot load", async () => {
        const settle = deferredLoad();
        const pendingA = vi.fn();
        const user = userEvent.setup();
        renderRows({ pendingA });

        await typeAndCollapse(user, "Seen .gpc ");
        await act(async () => settle().reject(new Error("offline")));

        expect(screen.getByTestId("stored-a").textContent).toBe("Seen .gpc ");
        expect(pendingA).toHaveBeenLastCalledWith(false);
      });

      it("types the Space for a code two phrases share, which needs a choice", async () => {
        const settle = deferredLoad();
        const user = userEvent.setup();
        renderRows();

        await typeAndCollapse(user, "Seen .gpc ");
        await act(async () =>
          settle().resolve([
            ...macros,
            { ...macros[0], id: "gpc-culture", category: "CULTURE" },
          ]),
        );

        expect(screen.getByTestId("stored-a").textContent).toBe("Seen .gpc ");
      });

      it("a field shown again follows the wait: read-only and waiting, then it shows the phrase", async () => {
        const settle = deferredLoad();
        const pendingA = vi.fn();
        const user = userEvent.setup();
        renderRows({ pendingA });

        await typeAndCollapse(user, "Seen .gpc ");
        expect(pendingA.mock.calls).toEqual([[true]]);
        await user.click(screen.getByRole("button", { name: "Show A" }));
        const field = screen.getByLabelText("Note row-note");
        expect(field).toHaveValue("Seen .gpc");
        expect(field).toHaveAttribute("readonly");
        expect(pendingA.mock.calls).toEqual([[true], [true]]);
        await user.type(field, "x ");
        expect(field).toHaveValue("Seen .gpc");

        await act(async () => settle().resolve(macros));

        expect(field).toHaveValue("Seen Gram-positive cocci ");
        expect(field).not.toHaveAttribute("readonly");
        expect(pendingA).toHaveBeenLastCalledWith(false);
        expect(screen.getByTestId("stored-a").textContent).toBe(
          "Seen Gram-positive cocci ",
        );
      });

      it("a field shown again and gone again before the phrases arrive still ends its wait", async () => {
        const settle = deferredLoad();
        const pendingA = vi.fn();
        const user = userEvent.setup();
        renderRows({ pendingA });

        await typeAndCollapse(user, "Seen .gpc ");
        await user.click(screen.getByRole("button", { name: "Show A" }));
        await user.click(screen.getByRole("button", { name: "Collapse" }));

        await act(async () => settle().resolve(macros));

        expect(screen.getByTestId("stored-a").textContent).toBe(
          "Seen Gram-positive cocci ",
        );
        expect(pendingA).toHaveBeenLastCalledWith(false);
      });

      it("another row's field with the same id is left alone", async () => {
        const settle = deferredLoad();
        const pendingB = vi.fn();
        const user = userEvent.setup();
        renderRows({ pendingB });

        await typeAndCollapse(user, "Seen .gpc ");
        await user.click(screen.getByRole("button", { name: "Show B" }));
        const field = screen.getByLabelText("Note row-note");
        expect(field).not.toHaveAttribute("readonly");

        await act(async () => settle().resolve(macros));

        expect(screen.getByTestId("stored-a").textContent).toBe(
          "Seen Gram-positive cocci ",
        );
        expect(field).toHaveValue("");
        expect(pendingB).not.toHaveBeenCalled();
      });

      describe("a form that keeps more than the text with the note", () => {
        const renderNote = (pending = vi.fn()) => {
          const Page = () => {
            const [note, setNote] = React.useState({
              text: "",
              kind: "Internal",
            });
            const [shown, setShown] = React.useState(true);
            return (
              <>
                {shown && (
                  <MacroTextArea
                    id="row-note"
                    labelText="Note row-note"
                    context="MICROBIOLOGY_CULTURE_READING"
                    value={note.text}
                    onChange={(event) =>
                      setNote({ ...note, text: event.target.value })
                    }
                    onPendingChange={pending}
                  />
                )}
                <button type="button" onClick={() => setShown(false)}>
                  Collapse
                </button>
                <button type="button" onClick={() => setShown(true)}>
                  Show A
                </button>
                <button
                  type="button"
                  onClick={() => setNote({ ...note, kind: "External" })}
                >
                  Send with result
                </button>
                <button
                  type="button"
                  onClick={() => setNote({ ...note, text: "Picked reading" })}
                >
                  Pick
                </button>
                <output data-testid="note">{`${note.kind}: ${note.text}`}</output>
              </>
            );
          };
          return render(
            <IntlProvider locale="en" messages={messages}>
              <Page />
            </IntlProvider>,
          );
        };

        it("a choice made in the field shown again is kept when the phrase arrives", async () => {
          const settle = deferredLoad();
          const pending = vi.fn();
          const user = userEvent.setup();
          renderNote(pending);

          await typeAndCollapse(user, "Seen .gpc ");
          await user.click(screen.getByRole("button", { name: "Show A" }));
          await user.click(
            screen.getByRole("button", { name: "Send with result" }),
          );
          await act(async () => settle().resolve(macros));

          expect(screen.getByTestId("note").textContent).toBe(
            "External: Seen Gram-positive cocci ",
          );
          expect(pending).toHaveBeenLastCalledWith(false);
        });

        it("a text put in the field shown again while it waits is kept", async () => {
          const settle = deferredLoad();
          const pending = vi.fn();
          const user = userEvent.setup();
          renderNote(pending);

          await typeAndCollapse(user, "Seen .gpc ");
          await user.click(screen.getByRole("button", { name: "Show A" }));
          await user.click(screen.getByRole("button", { name: "Pick" }));
          await act(async () => settle().resolve(macros));

          expect(screen.getByTestId("note").textContent).toBe(
            "Internal: Picked reading",
          );
          expect(pending).toHaveBeenLastCalledWith(false);
        });

        it("a choice made while the field was shown again is kept after it goes away again", async () => {
          const settle = deferredLoad();
          const pending = vi.fn();
          const user = userEvent.setup();
          renderNote(pending);

          await typeAndCollapse(user, "Seen .gpc ");
          await user.click(screen.getByRole("button", { name: "Show A" }));
          await user.click(
            screen.getByRole("button", { name: "Send with result" }),
          );
          await user.click(screen.getByRole("button", { name: "Collapse" }));
          await act(async () => settle().resolve(macros));

          expect(screen.getByTestId("note").textContent).toBe(
            "External: Seen Gram-positive cocci ",
          );
          expect(pending).toHaveBeenLastCalledWith(false);
        });
      });
    });

    it("types the Space when the field's phrases change while a code waits", async () => {
      deferredLoad();
      const onPendingChange = vi.fn();
      const user = userEvent.setup();
      const Switching = () => {
        const [value, setValue] = React.useState("");
        const [retest, setRetest] = React.useState(false);
        return (
          <>
            <MacroTextArea
              id="review-note"
              labelText="Note"
              context={retest ? "VALIDATION_RETEST_NOTE" : "VALIDATION_NOTE"}
              value={value}
              onChange={(event) => setValue(event.target.value)}
              onPendingChange={onPendingChange}
            />
            <button type="button" onClick={() => setRetest(true)}>
              Send for retest
            </button>
          </>
        );
      };
      render(
        <IntlProvider locale="en" messages={messages}>
          <Switching />
        </IntlProvider>,
      );

      const field = screen.getByLabelText("Note");
      await user.click(field);
      await user.type(field, "Seen .gpc ");
      await user.click(screen.getByRole("button", { name: "Send for retest" }));

      expect(field).toHaveValue("Seen .gpc ");
      expect(onPendingChange).toHaveBeenLastCalledWith(false);
    });

    it("types the Space when the user leaves a field whose form does not wait", async () => {
      const settle = deferredLoad();
      const user = userEvent.setup();
      renderField();

      const field = screen.getByLabelText("Reading note");
      await user.click(field);
      await user.type(field, "Seen .gpc ");
      await user.click(screen.getByRole("button", { name: "After" }));
      expect(field).toHaveValue("Seen .gpc ");

      await act(async () => settle().resolve(macros));

      expect(field).toHaveValue("Seen .gpc ");
    });

    it("expands the code of a field whose form waits after the user left it, without taking the focus back", async () => {
      const settle = deferredLoad();
      const user = userEvent.setup();
      renderField({ onPendingChange: vi.fn() });

      const field = screen.getByLabelText("Reading note");
      await user.click(field);
      await user.type(field, "Seen .gpc ");
      const after = screen.getByRole("button", { name: "After" });
      await user.click(after);
      expect(field).toHaveValue("Seen .gpc");

      await act(async () => settle().resolve(macros));
      await nextFrame();

      expect(field).toHaveValue("Seen Gram-positive cocci ");
      expect(after).toHaveFocus();
    });
  });
});
