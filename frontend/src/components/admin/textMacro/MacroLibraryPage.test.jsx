vi.mock("../../common/textMacro/TextMacroService", () => ({
  bulkAdminMacros: vi.fn(),
  exportAdminMacros: vi.fn(),
  getAdminMacroPage: vi.fn(),
  getAdminMacro: vi.fn(),
  saveAdminMacro: vi.fn(),
}));
vi.mock("../../utils/Utils", async (importOriginal) => ({
  ...(await importOriginal()),
  downloadBlob: vi.fn(),
}));

import React from "react";
import { waitFor, within } from "@testing-library/dom";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { IntlProvider } from "react-intl";
import { BrowserRouter } from "react-router-dom";
import messages from "../../../languages/en.json";
import {
  bulkAdminMacros,
  exportAdminMacros,
  getAdminMacro,
  getAdminMacroPage,
  saveAdminMacro,
} from "../../common/textMacro/TextMacroService";
import { downloadBlob } from "../../utils/Utils";
import MacroLibraryPage from "./MacroLibraryPage";

const renderPage = (url = "/admin/MacroLibrary") => {
  window.history.pushState({}, "", url);
  return render(
    <BrowserRouter>
      <IntlProvider locale="en" messages={messages}>
        <MacroLibraryPage />
      </IntlProvider>
    </BrowserRouter>,
  );
};

beforeEach(() => {
  vi.clearAllMocks();
  getAdminMacroPage.mockResolvedValue({
    items: [
      {
        id: "gpc",
        code: ".gpc",
        expansionText: "Gram-positive cocci",
        category: "GRAM_STAIN",
        contexts: ["MICROBIOLOGY_CULTURE_READING"],
        active: true,
      },
      {
        id: "ng24",
        code: ".ng24",
        expansionText: "No growth at 24 hours",
        category: "CULTURE",
        contexts: ["MICROBIOLOGY_CULTURE_READING", "MICROBIOLOGY_CASE_NOTE"],
        active: true,
      },
    ],
    page: 1,
    pageSize: 20,
    total: 2,
  });
  getAdminMacro.mockResolvedValue({
    id: "gpc",
    code: ".gpc",
    expansionText: "Gram-positive cocci",
    category: "GRAM_STAIN",
    contexts: ["MICROBIOLOGY_CULTURE_READING"],
    active: true,
  });
  saveAdminMacro.mockResolvedValue({ id: "new-macro" });
  bulkAdminMacros.mockResolvedValue({
    action: "DEACTIVATE",
    affectedCount: 1,
    affectedCodes: [".gpc"],
  });
  exportAdminMacros.mockResolvedValue({
    blob: new Blob(["code\n.gpc"], { type: "text/csv" }),
    filename: "openelis-text-macros.csv",
  });
});

const phrase = (id, active = true) => ({
  id,
  code: `.${id}`,
  expansionText: `Phrase ${id}`,
  category: "CULTURE",
  contexts: ["MICROBIOLOGY_CULTURE_READING"],
  active,
});
const pageOf = (...items) => ({
  items,
  page: 1,
  pageSize: 20,
  total: items.length,
});

describe("MacroLibraryPage", () => {
  it("keeps rendering when a filter leaves fewer rows", async () => {
    const user = userEvent.setup();
    getAdminMacroPage.mockImplementation((query) =>
      Promise.resolve(
        query.includes("category=AST")
          ? pageOf(phrase("beta"))
          : pageOf(phrase("alpha"), phrase("beta"), phrase("gamma")),
      ),
    );
    renderPage();

    expect(await screen.findByText(".gamma")).toBeInTheDocument();
    await user.selectOptions(screen.getByLabelText("Category"), "AST");

    expect(await screen.findByText(".beta")).toBeInTheDocument();
    await waitFor(() => expect(screen.queryByText(".alpha")).toBeNull());
    expect(screen.queryByText(".gamma")).toBeNull();
    expect(
      screen.getByRole("checkbox", { name: "Select .beta" }),
    ).toBeInTheDocument();
  });

  it("keeps rendering after a bulk deactivation empties part of the Active view", async () => {
    const user = userEvent.setup();
    getAdminMacroPage
      .mockResolvedValueOnce(pageOf(phrase("alpha"), phrase("beta")))
      .mockResolvedValue(pageOf(phrase("beta")));
    renderPage();

    expect(await screen.findByText(".alpha")).toBeInTheDocument();
    await user.click(screen.getByRole("checkbox", { name: "Select .alpha" }));
    await user.click(screen.getByRole("button", { name: "Deactivate" }));
    await user.click(
      screen.getByRole("button", { name: "Deactivate phrases" }),
    );

    await waitFor(() => expect(screen.queryByText(".alpha")).toBeNull());
    expect(screen.getByText(".beta")).toBeInTheDocument();
    expect(bulkAdminMacros).toHaveBeenCalledWith({
      action: "DEACTIVATE",
      ids: ["alpha"],
    });
  });

  it("renders a Carbon administration table and writes create state to the URL", async () => {
    const user = userEvent.setup();
    renderPage();

    expect(await screen.findByText("Gram-positive cocci")).toBeInTheDocument();
    expect(
      screen.getAllByRole("button", { name: "Phrase actions" }),
    ).toHaveLength(2);
    await user.click(screen.getByRole("button", { name: "Add phrase" }));

    expect(window.location.search).toContain("edit=new");
    expect(
      screen.getByRole("dialog", { name: "Add phrase" }),
    ).toBeInTheDocument();
  });

  it("shows each phrase's source and filters the library by it", async () => {
    const user = userEvent.setup();
    getAdminMacroPage.mockResolvedValue({
      items: [
        {
          id: "gpc",
          code: ".gpc",
          expansionText: "Gram-positive cocci",
          category: "GRAM_STAIN",
          contexts: ["MICROBIOLOGY_CULTURE_READING"],
          active: true,
          source: "PACKAGED",
          packageName: "Reviewed test package",
          packageVersion: "2026.1",
        },
        {
          id: "ng24",
          code: ".ng24",
          expansionText: "No growth at 24 hours",
          category: "CULTURE",
          contexts: ["MICROBIOLOGY_CULTURE_READING"],
          active: true,
          source: "LOCAL",
        },
      ],
      page: 1,
      pageSize: 20,
      total: 2,
    });
    renderPage();

    expect(
      await screen.findByRole("columnheader", { name: "Source" }),
    ).toBeInTheDocument();
    expect(screen.getByText(".gpc").closest("tr")).toHaveTextContent(
      "Reviewed test package 2026.1",
    );
    expect(screen.getByText(".ng24").closest("tr")).toHaveTextContent("Local");

    await user.selectOptions(screen.getByLabelText("Source"), "local");
    await waitFor(() =>
      expect(getAdminMacroPage).toHaveBeenLastCalledWith(
        expect.stringContaining("source=local"),
        expect.anything(),
      ),
    );
  });

  it("loads exact edit state from a bookmark and saves without an actor field", async () => {
    const user = userEvent.setup();
    renderPage(
      "/admin/MacroLibrary?q=gpc&context=all&status=active&sort=code%3Aasc&page=1&pageSize=20&edit=gpc",
    );

    expect(
      await screen.findByRole("dialog", { name: "Edit phrase" }),
    ).toBeInTheDocument();
    await user.clear(screen.getByLabelText("Phrase text"));
    await user.type(
      screen.getByLabelText("Phrase text"),
      "Gram-positive cocci in clusters",
    );
    await user.click(screen.getByRole("button", { name: "Save phrase" }));

    expect(saveAdminMacro).toHaveBeenCalledWith(
      expect.not.objectContaining({ actor: expect.anything() }),
    );
    expect(window.location.search).not.toContain("edit=");
  });

  it("confirms a Carbon bulk action with selected codes before applying it", async () => {
    const user = userEvent.setup();
    renderPage();

    expect(await screen.findByText("Gram-positive cocci")).toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: "Activate", hidden: true }),
    ).not.toBeInTheDocument();
    await user.click(screen.getByRole("checkbox", { name: "Select .gpc" }));
    expect(
      screen.getByRole("button", { name: "Activate" }),
    ).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Deactivate" }));

    const confirmation = screen.getByRole("dialog", {
      name: "Deactivate 1 phrase?",
    });
    expect(confirmation).toBeInTheDocument();
    expect(within(confirmation).getByText(".gpc")).toBeInTheDocument();
    await user.click(
      screen.getByRole("button", { name: "Deactivate phrases" }),
    );

    expect(bulkAdminMacros).toHaveBeenCalledWith({
      action: "DEACTIVATE",
      ids: ["gpc"],
    });
    await waitFor(() => expect(getAdminMacroPage).toHaveBeenCalledTimes(2));
    expect(window.location.search).toContain("status=active");
  });

  it("shows category and field contexts for each phrase", async () => {
    renderPage();

    const row = (await screen.findByText(".ng24")).closest("tr");
    expect(within(row).getByText("Culture")).toBeInTheDocument();
    expect(
      within(row).getByText("Culture reading notes, Case notes"),
    ).toBeInTheDocument();
    const local = screen.getByText(".gpc").closest("tr");
    expect(within(local).getByText("Gram stain")).toBeInTheDocument();
  });

  it("names the fields that offer a phrase by its category as well as the ticked ones", async () => {
    getAdminMacroPage.mockResolvedValue({
      items: [
        {
          id: "rpt",
          code: ".rpt",
          expansionText: "Repeated and confirmed.",
          category: "RESULT_NOTES",
          contexts: [],
          active: true,
        },
        {
          id: "fin",
          code: ".fin",
          expansionText: "Final report.",
          category: "REPORTING",
          contexts: ["MICROBIOLOGY_CASE_NOTE"],
          active: true,
        },
      ],
      page: 1,
      pageSize: 20,
      total: 2,
    });
    renderPage();

    const resultNote = (await screen.findByText(".rpt")).closest("tr");
    expect(
      within(resultNote).getByText(
        "Results: notes, Results: interpretation, Validation: notes",
      ),
    ).toBeInTheDocument();
    const reporting = screen.getByText(".fin").closest("tr");
    expect(
      within(reporting).getByText(
        "Case notes, Results: notes, Results: interpretation, Validation: notes",
      ),
    ).toBeInTheDocument();
  });

  it("keeps typed search in one history entry", async () => {
    const user = userEvent.setup();
    renderPage();

    expect(await screen.findByText("Gram-positive cocci")).toBeInTheDocument();
    const entries = window.history.length;
    await user.type(
      screen.getByPlaceholderText("Search codes and phrase text"),
      "gpc",
    );

    expect(window.location.search).toContain("q=gpc");
    expect(window.history.length).toBe(entries);
  });

  it("filters by category through the bookmarkable URL", async () => {
    const user = userEvent.setup();
    renderPage();

    expect(await screen.findByText("Gram-positive cocci")).toBeInTheDocument();
    await user.selectOptions(screen.getByLabelText("Category"), "AST");

    expect(window.location.search).toContain("category=AST");
    await waitFor(() =>
      expect(getAdminMacroPage).toHaveBeenLastCalledWith(
        expect.stringContaining("category=AST&status=active"),
        expect.any(AbortSignal),
      ),
    );
  });

  it("keeps the editor open and marks a reserved code on the code field", async () => {
    const user = userEvent.setup();
    saveAdminMacro.mockRejectedValue({
      status: 400,
      error: "MACRO_CODE_RESERVED",
      message: "This code is reserved by the system",
    });
    renderPage("/admin/MacroLibrary?edit=new");

    const dialog = await screen.findByRole("dialog", { name: "Add phrase" });
    await user.type(within(dialog).getByLabelText("Shortcut code"), ".help");
    await user.selectOptions(
      within(dialog).getByLabelText("Category"),
      "CLINICAL",
    );
    await user.type(within(dialog).getByLabelText("Phrase text"), "Help text");
    await user.click(within(dialog).getByLabelText("Clinical history"));
    await user.click(
      within(dialog).getByRole("button", { name: "Save phrase" }),
    );

    expect(
      await within(dialog).findByText("This code is reserved by the system."),
    ).toBeInTheDocument();
    expect(within(dialog).getByLabelText("Shortcut code")).toHaveAttribute(
      "aria-invalid",
      "true",
    );
    expect(window.location.search).toContain("edit=new");
  });

  it("says a taken code is taken in the phrase's category", async () => {
    const user = userEvent.setup();
    saveAdminMacro.mockRejectedValue({
      status: 409,
      error: "MACRO_CODE_EXISTS",
      message: "Macro code already exists in this category: .help",
    });
    renderPage("/admin/MacroLibrary?edit=new");

    const dialog = await screen.findByRole("dialog", { name: "Add phrase" });
    await user.type(within(dialog).getByLabelText("Shortcut code"), ".help");
    await user.selectOptions(
      within(dialog).getByLabelText("Category"),
      "CLINICAL",
    );
    await user.type(within(dialog).getByLabelText("Phrase text"), "Help text");
    await user.click(within(dialog).getByLabelText("Clinical history"));
    await user.click(
      within(dialog).getByRole("button", { name: "Save phrase" }),
    );

    expect(
      await within(dialog).findByText(
        "This code is already used in this category.",
      ),
    ).toBeInTheDocument();
    expect(within(dialog).getByLabelText("Shortcut code")).toHaveAttribute(
      "aria-invalid",
      "true",
    );
  });

  it("lists the codes a local removal deletes before it runs", async () => {
    const user = userEvent.setup();
    bulkAdminMacros.mockResolvedValue({
      action: "DELETE_LOCAL",
      affectedCount: 1,
      affectedCodes: [".gpc"],
    });
    renderPage();

    expect(await screen.findByText("Gram-positive cocci")).toBeInTheDocument();
    await user.click(screen.getByRole("checkbox", { name: "Select .gpc" }));
    await user.click(
      screen.getByRole("button", { name: "Remove local phrases" }),
    );

    const confirmation = screen.getByRole("dialog", {
      name: "Remove 1 local phrase?",
    });
    expect(within(confirmation).getAllByRole("listitem")).toHaveLength(1);
    expect(within(confirmation).getByText(".gpc")).toBeInTheDocument();
    expect(bulkAdminMacros).not.toHaveBeenCalled();
    await user.click(screen.getByRole("button", { name: /Remove phrases$/ }));

    expect(bulkAdminMacros).toHaveBeenCalledWith({
      action: "DELETE_LOCAL",
      ids: ["gpc"],
    });
  });

  it("lists only local phrases for removal and turns Remove off when only packaged ones are selected", async () => {
    const user = userEvent.setup();
    getAdminMacroPage.mockResolvedValue(
      pageOf(
        { ...phrase("pkg"), source: "PACKAGED" },
        { ...phrase("own"), source: "LOCAL" },
      ),
    );
    renderPage();

    expect(await screen.findByText("Phrase pkg")).toBeInTheDocument();
    await user.click(screen.getByRole("checkbox", { name: "Select .pkg" }));
    const remove = screen.getByRole("button", { name: "Remove local phrases" });
    expect(remove).toBeDisabled();

    await user.click(screen.getByRole("checkbox", { name: "Select .own" }));
    expect(remove).toBeEnabled();
    await user.click(remove);

    const confirmation = screen.getByRole("dialog", {
      name: "Remove 1 local phrase?",
    });
    expect(
      within(confirmation)
        .getAllByRole("listitem")
        .map((item) => item.textContent),
    ).toEqual([".own"]);
  });

  it("exports through the shared download helper", async () => {
    const user = userEvent.setup();
    renderPage();

    expect(await screen.findByText("Gram-positive cocci")).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Export phrases" }));

    expect(exportAdminMacros).toHaveBeenCalledTimes(1);
    await waitFor(() =>
      expect(downloadBlob).toHaveBeenCalledWith(
        expect.any(Blob),
        "openelis-text-macros.csv",
      ),
    );
  });

  it("names the page and its menu entry Phrase library", async () => {
    renderPage();

    expect(
      await screen.findByRole("heading", { name: "Phrase library" }),
    ).toBeInTheDocument();
  });

  it("saves a result-note phrase with no field ticked and says where it is offered", async () => {
    const user = userEvent.setup();
    saveAdminMacro.mockResolvedValue({
      id: "rpt",
      code: ".rpt",
      category: "RESULT_NOTES",
      sharedCodeCategories: [],
    });
    renderPage("/admin/MacroLibrary?edit=new");

    const dialog = await screen.findByRole("dialog", { name: "Add phrase" });
    await user.type(within(dialog).getByLabelText("Shortcut code"), ".rpt");
    await user.selectOptions(
      within(dialog).getByLabelText("Category"),
      "RESULT_NOTES",
    );
    await user.type(
      within(dialog).getByLabelText("Phrase text"),
      "Repeated and confirmed.",
    );

    expect(
      within(dialog).getByText(
        "Offered in: Results: notes, Results: interpretation, Validation: notes. Tick another field to offer it there too.",
      ),
    ).toBeInTheDocument();
    await user.click(
      within(dialog).getByRole("button", { name: "Save phrase" }),
    );

    expect(saveAdminMacro).toHaveBeenCalledWith(
      expect.objectContaining({
        code: ".rpt",
        category: "RESULT_NOTES",
        contexts: [],
      }),
    );
    await waitFor(() => expect(window.location.search).not.toContain("edit="));
    expect(
      screen.queryByText("Code used in another category"),
    ).not.toBeInTheDocument();
  });

  it("keeps Save off for a category no field offers until a field is ticked", async () => {
    const user = userEvent.setup();
    renderPage("/admin/MacroLibrary?edit=new");

    const dialog = await screen.findByRole("dialog", { name: "Add phrase" });
    await user.type(within(dialog).getByLabelText("Shortcut code"), ".gpr");
    await user.selectOptions(
      within(dialog).getByLabelText("Category"),
      "GRAM_STAIN",
    );
    await user.type(
      within(dialog).getByLabelText("Phrase text"),
      "Gram-positive rods",
    );

    expect(
      within(dialog).getByRole("button", { name: "Save phrase" }),
    ).toBeDisabled();
    expect(within(dialog).queryByText(/^Offered in:/)).not.toBeInTheDocument();
    await user.click(within(dialog).getByLabelText("Culture reading notes"));
    expect(
      within(dialog).getByRole("button", { name: "Save phrase" }),
    ).toBeEnabled();
  });

  it("warns after saving a code that another category already uses", async () => {
    const user = userEvent.setup();
    saveAdminMacro.mockResolvedValue({
      id: "rc",
      code: ".rc",
      category: "REPORTING",
      sharedCodeCategories: ["RESULT_NOTES", "SAMPLE_QUALITY"],
    });
    renderPage("/admin/MacroLibrary?edit=new");

    const dialog = await screen.findByRole("dialog", { name: "Add phrase" });
    await user.type(within(dialog).getByLabelText("Shortcut code"), ".rc");
    await user.selectOptions(
      within(dialog).getByLabelText("Category"),
      "REPORTING",
    );
    await user.type(
      within(dialog).getByLabelText("Phrase text"),
      "Recollection recommended.",
    );
    await user.click(
      within(dialog).getByRole("button", { name: "Save phrase" }),
    );

    expect(
      await screen.findByText("Code used in another category"),
    ).toBeInTheDocument();
    expect(
      screen.getByText(
        ".rc is also used in: Result notes, Sample quality. A field that offers more than one of them opens the list for .rc instead of inserting it.",
      ),
    ).toBeInTheDocument();
    expect(window.location.search).not.toContain("edit=");
  });
});
