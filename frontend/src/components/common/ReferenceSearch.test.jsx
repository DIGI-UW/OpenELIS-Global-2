import React, { useState } from "react";
import { render, screen, within } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import userEvent from "@testing-library/user-event";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { beforeEach, describe, expect, it, vi } from "vitest";
import messages from "../../languages/en.json";
import ReferenceSearch from "./ReferenceSearch";

const SNOMED = "http://snomed.info/sct";

const cough = {
  dictionaryId: "7",
  name: "Cough",
  code: "49727002",
  system: SNOMED,
  matchedOn: "NAME",
  matchedText: "Cough",
  seenCount: 3,
  active: true,
};
const productiveCough = {
  dictionaryId: "8",
  name: "Productive cough",
  code: "28743005",
  system: SNOMED,
  matchedOn: "SYNONYM",
  matchedText: "Toux productive",
  seenCount: 0,
  active: true,
};
const fever = {
  dictionaryId: "9",
  name: "Fever",
  code: "386661006",
  system: SNOMED,
  matchedOn: "CODE",
  matchedText: "386661006",
  seenCount: 0,
  active: true,
};

/** The field as a form holds it: the picked items in the form's state. */
const Field = ({ search, initial = [], disabled = false, onChange }) => {
  const [selected, setSelected] = useState(initial);
  return (
    <IntlProvider locale="en" messages={messages}>
      <ReferenceSearch
        id="findings"
        labelText="Clinical findings"
        dialogHeading="Search clinical findings"
        selected={selected}
        onChange={(next) => {
          onChange?.(next);
          setSelected(next);
        }}
        search={search}
        disabled={disabled}
      />
    </IntlProvider>
  );
};

const box = () => screen.getByRole("combobox", { name: "Clinical findings" });

describe("ReferenceSearch", () => {
  let search;

  beforeEach(() => {
    search = vi.fn().mockResolvedValue({
      matches: [cough, productiveCough, fever],
      total: 3,
    });
  });

  it("asks the server once two characters are typed, for the text the user stopped at", async () => {
    render(<Field search={search} />);

    await userEvent.type(box(), "c");
    await new Promise((resolve) => setTimeout(resolve, 300));
    expect(search).not.toHaveBeenCalled();

    await userEvent.type(box(), "ou");

    expect(await screen.findByRole("option", { name: /^Cough/ })).toBeVisible();
    expect(search).toHaveBeenCalledTimes(1);
    expect(search).toHaveBeenCalledWith({
      text: "cou",
      page: 0,
      pageSize: 20,
      seenOnly: false,
    });
  });

  it("says what a row matched: a synonym by name, a code with its system", async () => {
    render(<Field search={search} />);

    await userEvent.type(box(), "cou");

    expect(
      await screen.findByRole("option", { name: /Productive cough/ }),
    ).toHaveTextContent("Also called Toux productive");
    expect(screen.getByRole("option", { name: /Fever/ })).toHaveTextContent(
      "SNOMED CT code 386661006",
    );
    expect(screen.getByText("3 of 3 matches")).toBeInTheDocument();
  });

  it("picks a row by click, or by the arrow keys and Enter, once each, as tags with their code", async () => {
    const onChange = vi.fn();
    render(<Field search={search} onChange={onChange} />);

    await userEvent.type(box(), "cou");
    await userEvent.click(
      await screen.findByRole("option", { name: /^Cough/ }),
    );
    expect(onChange).toHaveBeenLastCalledWith([
      { dictionaryId: "7", code: "49727002", system: SNOMED, display: "Cough" },
    ]);
    expect(box()).toHaveValue("");

    await userEvent.type(box(), "cou");
    await screen.findByRole("option", { name: /^Cough/ });
    await userEvent.keyboard("{ArrowDown}{ArrowDown}{Enter}");
    expect(onChange).toHaveBeenLastCalledWith([
      expect.objectContaining({ display: "Cough" }),
      {
        dictionaryId: "8",
        code: "28743005",
        system: SNOMED,
        display: "Productive cough",
      },
    ]);

    await userEvent.type(box(), "cou");
    await userEvent.click(
      await screen.findByRole("option", { name: /^Cough/ }),
    );
    expect(onChange.mock.calls.at(-1)[0]).toHaveLength(2);
    expect(screen.getByText("Cough (SNOMED CT 49727002)")).toBeInTheDocument();
  });

  it("removes a picked item with its tag", async () => {
    const onChange = vi.fn();
    render(
      <Field
        search={search}
        onChange={onChange}
        initial={[
          {
            dictionaryId: "7",
            code: "49727002",
            system: SNOMED,
            display: "Cough",
          },
          { dictionaryId: "", code: "", system: "", display: "Malaise" },
        ]}
      />,
    );

    await userEvent.click(screen.getByRole("button", { name: "Remove Cough" }));

    expect(onChange).toHaveBeenLastCalledWith([
      { dictionaryId: "", code: "", system: "", display: "Malaise" },
    ]);
  });

  it("names a tag's remove button after its item also when the tag's text is cut short", () => {
    const shown = vi
      .spyOn(HTMLElement.prototype, "offsetWidth", "get")
      .mockReturnValue(100);
    const full = vi
      .spyOn(HTMLElement.prototype, "scrollWidth", "get")
      .mockReturnValue(500);
    try {
      render(
        <Field
          search={search}
          onChange={vi.fn()}
          initial={[
            {
              dictionaryId: "7",
              code: "49727002",
              system: SNOMED,
              display: "Cough",
            },
          ]}
        />,
      );

      expect(
        screen.getByRole("button", { name: "Remove Cough" }),
      ).toBeInTheDocument();
    } finally {
      shown.mockRestore();
      full.mockRestore();
    }
  });

  it("says when nothing matches and when the search is unavailable, never an empty list", async () => {
    search.mockResolvedValueOnce({ matches: [], total: 0 });
    render(<Field search={search} />);

    await userEvent.type(box(), "zz");
    expect(await screen.findByText("No matches for zz")).toBeInTheDocument();

    search.mockRejectedValueOnce(new Error("down"));
    await userEvent.type(box(), "z");
    expect(
      await screen.findByText("Search is unavailable; try again"),
    ).toBeInTheDocument();
  });

  it("keeps the answer to the latest text when an older one arrives later", async () => {
    let answerOld;
    search
      .mockImplementationOnce(
        () => new Promise((resolve) => (answerOld = resolve)),
      )
      .mockResolvedValueOnce({ matches: [fever], total: 1 });
    render(<Field search={search} />);

    await userEvent.type(box(), "co");
    await waitFor(() => expect(search).toHaveBeenCalledTimes(1));
    await userEvent.type(box(), "{Backspace}{Backspace}fev");
    expect(await screen.findByRole("option", { name: /Fever/ })).toBeVisible();
    answerOld({ matches: [cough], total: 1 });
    await new Promise((resolve) => setTimeout(resolve, 50));

    expect(screen.queryByRole("option", { name: /^Cough/ })).toBeNull();
    expect(screen.getByRole("option", { name: /Fever/ })).toBeVisible();
  });

  it("offers Search all when there are more, and the dialog pages in 50s, filters to seen here and adds the ticked rows", async () => {
    search.mockImplementation(({ page, pageSize, seenOnly }) =>
      Promise.resolve(
        pageSize === 20
          ? { matches: [cough, productiveCough], total: 75 }
          : seenOnly
            ? { matches: [cough], total: 1 }
            : page === 0
              ? { matches: [cough, productiveCough], total: 75 }
              : { matches: [fever], total: 75 },
      ),
    );
    const onChange = vi.fn();
    render(
      <Field
        search={search}
        onChange={onChange}
        initial={[
          {
            dictionaryId: "7",
            code: "49727002",
            system: SNOMED,
            display: "Cough",
          },
        ]}
      />,
    );

    await userEvent.type(box(), "cou");
    await userEvent.click(
      await screen.findByRole("option", { name: "Search all 75 matches" }),
    );

    const dialog = await screen.findByRole("dialog");
    expect(within(dialog).getByRole("searchbox")).toHaveValue("cou");
    await within(dialog).findByLabelText("Productive cough");
    expect(search).toHaveBeenLastCalledWith({
      text: "cou",
      page: 0,
      pageSize: 50,
      seenOnly: false,
    });
    expect(within(dialog).getByLabelText("Cough")).toBeDisabled();
    expect(within(dialog).getByText("3 in 12 months")).toBeInTheDocument();
    expect(within(dialog).getAllByText("Not seen here")).toHaveLength(1);
    expect(
      within(dialog).getByRole("button", { name: "Add 0" }),
    ).toBeDisabled();

    await userEvent.click(within(dialog).getByLabelText("Productive cough"));
    await userEvent.click(
      within(dialog).getByRole("button", { name: /next page/i }),
    );
    await within(dialog).findByText("SNOMED CT 386661006");
    expect(search).toHaveBeenLastCalledWith({
      text: "cou",
      page: 1,
      pageSize: 50,
      seenOnly: false,
    });
    await userEvent.click(within(dialog).getByLabelText("Fever"));
    await userEvent.click(
      within(dialog).getByRole("button", { name: "Add 2" }),
    );

    expect(onChange).toHaveBeenLastCalledWith([
      expect.objectContaining({ display: "Cough" }),
      {
        dictionaryId: "8",
        code: "28743005",
        system: SNOMED,
        display: "Productive cough",
      },
      {
        dictionaryId: "9",
        code: "386661006",
        system: SNOMED,
        display: "Fever",
      },
    ]);
    expect(screen.queryByRole("dialog")).toBeNull();
  });

  it("filters the dialog to what this lab has seen in the last 12 months", async () => {
    search.mockImplementation(({ seenOnly }) =>
      Promise.resolve(
        seenOnly
          ? { matches: [cough], total: 1 }
          : { matches: [cough, productiveCough], total: 2 },
      ),
    );
    render(<Field search={search} />);

    await userEvent.click(screen.getByRole("button", { name: "Search" }));
    const dialog = await screen.findByRole("dialog");
    await userEvent.type(within(dialog).getByRole("searchbox"), "cou");
    await within(dialog).findByLabelText("Productive cough");
    await userEvent.click(
      within(dialog).getByLabelText("Seen here in the last 12 months"),
    );

    await waitFor(() =>
      expect(within(dialog).queryByLabelText("Productive cough")).toBeNull(),
    );
    expect(search).toHaveBeenLastCalledWith({
      text: "cou",
      page: 0,
      pageSize: 50,
      seenOnly: true,
    });
  });

  it("shows a read-only field's items without a way to change them", () => {
    const { unmount } = render(
      <Field
        search={search}
        disabled
        initial={[
          { dictionaryId: "", code: "", system: "", display: "Malaise" },
        ]}
      />,
    );

    expect(screen.getByText("Malaise")).toBeInTheDocument();
    expect(screen.queryByRole("combobox")).toBeNull();
    expect(screen.queryByRole("button", { name: /Remove/ })).toBeNull();
    unmount();

    render(<Field search={search} disabled />);
    expect(screen.getByText("None recorded")).toBeInTheDocument();
  });

  it("names the code systems an EMR sends by their usual names, and any other as sent", () => {
    render(
      <Field
        search={search}
        initial={[
          {
            dictionaryId: "",
            code: "R50.9",
            system: "http://hl7.org/fhir/sid/icd-10",
            display: "Fever, unspecified",
          },
          {
            dictionaryId: "",
            code: "R05.9",
            system: "http://hl7.org/fhir/sid/icd-10-cm",
            display: "Cough, unspecified",
          },
          {
            dictionaryId: "",
            code: "MG26",
            system: "http://id.who.int/icd/release/11/mms",
            display: "Fever of other or unknown origin",
          },
          {
            dictionaryId: "",
            code: "140238",
            system: "https://openconceptlab.org/orgs/CIEL/sources/CIEL",
            display: "Fever",
          },
          {
            dictionaryId: "",
            code: "R50",
            system: "ICD10",
            display: "Pyrexia",
          },
        ]}
      />,
    );

    expect(
      screen.getByText("Fever, unspecified (ICD-10 R50.9)"),
    ).toBeInTheDocument();
    expect(
      screen.getByText("Cough, unspecified (ICD-10-CM R05.9)"),
    ).toBeInTheDocument();
    expect(
      screen.getByText("Fever of other or unknown origin (ICD-11 MMS MG26)"),
    ).toBeInTheDocument();
    expect(screen.getByText("Fever (CIEL 140238)")).toBeInTheDocument();
    expect(screen.getByText("Pyrexia (ICD10 R50)")).toBeInTheDocument();
  });
});
