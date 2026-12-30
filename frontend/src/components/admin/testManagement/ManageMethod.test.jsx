import React from "react";
import { render, screen, fireEvent, within } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { MemoryRouter } from "react-router-dom";
import messages from "../../../languages/en.json";
import { NotificationContext } from "../../layout/Layout";

/**
 * Manage Methods is the only method page: it lists every method with both
 * names and its status, adds one, and renames one. A method added or renamed
 * shows without a page reload, and a name another method already has is
 * refused on the name field instead of reported as saved.
 */
const { utilsMock } = vi.hoisted(() => ({
  utilsMock: {
    getFromOpenElisServer: vi.fn(),
    postToOpenElisServerFullResponse: vi.fn(),
  },
}));

vi.mock("../../utils/Utils", () => utilsMock);

import ManageMethod from "./ManageMethod";

let methods;

let addNotification;

const renderPage = () =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <NotificationContext.Provider
        value={{
          notificationVisible: false,
          setNotificationVisible: vi.fn(),
          addNotification,
        }}
      >
        <MemoryRouter>
          <ManageMethod />
        </MemoryRouter>
      </NotificationContext.Provider>
    </IntlProvider>,
  );

const modal = () => screen.getByRole("dialog");
const cell = (text) => screen.queryByText(text, { selector: "td" });

const fill = (label, value) =>
  fireEvent.change(within(modal()).getByLabelText(label), {
    target: { value },
  });

describe("Manage Methods", () => {
  beforeEach(() => {
    addNotification = vi.fn();
    methods = [
      {
        id: "1",
        nameEnglish: "EIA",
        nameFrench: "EIA FR",
        code: "",
        active: "true",
      },
      {
        id: "2",
        nameEnglish: "Flow cytometry",
        nameFrench: "Cytométrie",
        code: "",
        active: "false",
      },
    ];
    utilsMock.getFromOpenElisServer.mockReset();
    utilsMock.getFromOpenElisServer.mockImplementation((url, callback) =>
      callback({ methods: methods.map((m) => ({ ...m })) }),
    );
    utilsMock.postToOpenElisServerFullResponse.mockReset();
  });

  it("lists each method with both names and its status", () => {
    renderPage();
    expect(cell("EIA")).toBeInTheDocument();
    expect(cell("EIA FR")).toBeInTheDocument();
    const inactiveRow = cell("Flow cytometry").closest("tr");
    expect(within(inactiveRow).getByText("Inactive")).toBeInTheDocument();
  });

  it("narrows the list as a name is typed, and opens the match for edit", () => {
    renderPage();

    fireEvent.change(screen.getByRole("searchbox"), {
      target: { value: "flow" },
    });

    expect(cell("Flow cytometry")).toBeInTheDocument();
    expect(cell("EIA")).toBeNull();
    fireEvent.click(screen.getByRole("button", { name: /Edit/ }));
    expect(within(modal()).getByLabelText(/English/)).toHaveValue(
      "Flow cytometry",
    );
  });

  it("adds a method and lists it", async () => {
    utilsMock.postToOpenElisServerFullResponse.mockImplementation(
      (url, body, callback) => {
        const sent = JSON.parse(body);
        methods.push({
          id: "3",
          nameEnglish: sent.methodEnglishName,
          nameFrench: sent.methodFrenchName,
          active: "false",
        });
        callback({ status: 200 });
      },
    );
    renderPage();

    fireEvent.click(screen.getByRole("button", { name: "Add New Method" }));
    fill(/English/, "PCR");
    fill(/French/, "PCR FR");
    fill(/Code/, "pcr-1");
    fireEvent.click(within(modal()).getByRole("button", { name: "Save" }));

    expect(utilsMock.postToOpenElisServerFullResponse).toHaveBeenCalledWith(
      "/rest/MethodCreate",
      JSON.stringify({
        methodEnglishName: "PCR",
        methodFrenchName: "PCR FR",
        methodCode: "PCR-1",
      }),
      expect.any(Function),
    );
    await waitFor(() => expect(cell("PCR")).toBeInTheDocument());
  });

  it("renames a method in place", async () => {
    utilsMock.postToOpenElisServerFullResponse.mockImplementation(
      (url, body, callback) => {
        const sent = JSON.parse(body);
        methods[0] = {
          ...methods[0],
          nameEnglish: sent.nameEnglish,
          nameFrench: sent.nameFrench,
        };
        callback({ status: 200 });
      },
    );
    renderPage();

    fireEvent.click(screen.getAllByRole("button", { name: /Edit/ })[0]);
    expect(within(modal()).getByLabelText(/English/)).toHaveValue("EIA");
    expect(within(modal()).getByLabelText(/French/)).toHaveValue("EIA FR");
    fill(/English/, "ELISA");
    fireEvent.click(within(modal()).getByRole("button", { name: "Save" }));

    expect(utilsMock.postToOpenElisServerFullResponse).toHaveBeenCalledWith(
      "/rest/MethodRenameEntry",
      JSON.stringify({
        methodId: "1",
        nameEnglish: "ELISA",
        nameFrench: "EIA FR",
      }),
      expect.any(Function),
    );
    await waitFor(() => expect(cell("ELISA")).toBeInTheDocument());
  });

  it("refuses a name another method has, on the name field", () => {
    utilsMock.postToOpenElisServerFullResponse.mockImplementation(
      (url, body, callback) => callback({ status: 409 }),
    );
    renderPage();

    fireEvent.click(screen.getAllByRole("button", { name: /Edit/ })[0]);
    fill(/English/, "Flow cytometry");
    fireEvent.click(within(modal()).getByRole("button", { name: "Save" }));

    expect(
      within(modal()).getByText(
        "A method with this name already exists. Use a different name.",
      ),
    ).toBeInTheDocument();
    expect(cell("EIA")).toBeInTheDocument();
  });

  it("does not send a method without both names", () => {
    renderPage();

    fireEvent.click(screen.getByRole("button", { name: "Add New Method" }));
    fill(/English/, "PCR");
    fill(/Code/, "PCR");
    fireEvent.click(within(modal()).getByRole("button", { name: "Save" }));

    expect(utilsMock.postToOpenElisServerFullResponse).not.toHaveBeenCalled();
    expect(
      within(modal()).getByText("This field is required"),
    ).toBeInTheDocument();
  });

  it("does not send a new method without a valid code", () => {
    renderPage();

    fireEvent.click(screen.getByRole("button", { name: "Add New Method" }));
    fill(/English/, "PCR");
    fill(/French/, "PCR FR");
    const save = within(modal()).getByRole("button", { name: "Save" });
    fireEvent.click(save);
    expect(
      within(modal()).getByText("This field is required"),
    ).toBeInTheDocument();

    fill(/Code/, "PCR_1");
    fireEvent.click(save);
    expect(
      within(modal()).getByText(
        messages["admin.testCatalog.methods.error.codeFormat"],
      ),
    ).toBeInTheDocument();
    expect(utilsMock.postToOpenElisServerFullResponse).not.toHaveBeenCalled();
  });

  it("refuses a code another method has, on the code field", async () => {
    utilsMock.postToOpenElisServerFullResponse.mockImplementation(
      (url, body, callback) =>
        callback({
          status: 409,
          json: () => Promise.resolve({ field: "code" }),
        }),
    );
    renderPage();

    fireEvent.click(screen.getByRole("button", { name: "Add New Method" }));
    fill(/English/, "PCR");
    fill(/French/, "PCR FR");
    fill(/Code/, "EIA");
    fireEvent.click(within(modal()).getByRole("button", { name: "Save" }));

    expect(
      await within(modal()).findByText(
        messages["admin.testCatalog.methods.error.duplicateCode"],
      ),
    ).toBeInTheDocument();
    expect(within(modal()).getByLabelText(/Code/)).toBeInvalid();
    expect(within(modal()).getByLabelText(/English/)).toBeValid();
  });

  it.each([
    ["English", "Eia", "Nouveau"],
    ["French", "New", "eia fr"],
  ])(
    "refuses a new method whose %s name is taken, on that field",
    async (taken, english, french) => {
      utilsMock.postToOpenElisServerFullResponse.mockImplementation(
        (url, body, callback) =>
          callback({
            status: 409,
            json: () => Promise.resolve({ error: "duplicate" }),
          }),
      );
      renderPage();

      fireEvent.click(screen.getByRole("button", { name: "Add New Method" }));
      fill(/English/, english);
      fill(/French/, french);
      fill(/Code/, "NEW-1");
      fireEvent.click(within(modal()).getByRole("button", { name: "Save" }));

      await within(modal()).findByText(
        messages["configuration.method.create.duplicate"],
      );
      for (const field of ["English", "French", "Code"]) {
        const input = within(modal()).getByLabelText(new RegExp(field));
        if (field === taken) {
          expect(input).toBeInvalid();
        } else {
          expect(input).toBeValid();
        }
      }
    },
  );

  it("does not offer the code when a method is renamed", () => {
    renderPage();
    fireEvent.click(screen.getAllByRole("button", { name: /Edit/ })[0]);
    expect(within(modal()).queryByLabelText(/Code/)).toBeNull();
  });

  it("says so when the list cannot be loaded", () => {
    utilsMock.getFromOpenElisServer.mockImplementation((url, callback) =>
      callback(undefined),
    );

    renderPage();

    expect(addNotification).toHaveBeenCalledWith(
      expect.objectContaining({
        kind: "error",
        message: messages["server.error.msg"],
      }),
    );
  });
});
