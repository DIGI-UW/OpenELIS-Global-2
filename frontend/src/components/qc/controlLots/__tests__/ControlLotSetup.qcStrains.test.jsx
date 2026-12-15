import React from "react";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { BrowserRouter } from "react-router-dom";
import { vi } from "vitest";
import messages from "../../../../languages/en.json";
import ControlLotSetup from "../ControlLotSetup";
import { getFromOpenElisServer } from "../../../utils/Utils";

vi.mock("../../../utils/Utils", () => ({
  getFromOpenElisServer: vi.fn(),
  postToOpenElisServerFullResponse: vi.fn(),
}));

const serve = (strains) =>
  getFromOpenElisServer.mockImplementation((url, callback) => {
    if (url.includes("/rest/analyzer/analyzers")) {
      callback({ analyzers: [{ id: "7", name: "Cobas c111" }] });
    } else if (url.includes("ALL_TESTS")) {
      callback([{ id: "42", value: "AST QC" }]);
    } else if (url.includes("/rest/microbiology/reference/qc-strains")) {
      callback(strains);
    }
  });

const renderSetup = () =>
  render(
    <BrowserRouter>
      <IntlProvider locale="en" messages={messages}>
        <ControlLotSetup />
      </IntlProvider>
    </BrowserRouter>,
  );

const material = () => screen.getByTestId("control-lot-material-input");

describe("ControlLotSetup: Control Material from the QC strains", () => {
  beforeEach(() => {
    getFromOpenElisServer.mockReset();
  });

  test("a bench lot offers the QC strains and takes the one picked", async () => {
    serve(["atcc25922", "atcc29213"]);
    renderSetup();

    await userEvent.type(
      await screen.findByRole("combobox", { name: /Control Material/ }),
      "2921",
    );
    await userEvent.click(await screen.findByText("atcc29213"));

    expect(material()).toHaveValue("atcc29213");
    expect(screen.queryByText("atcc25922")).not.toBeInTheDocument();
    expect(
      screen.getByText(
        "Pick a QC strain so AST runs offer this lot, or type another material.",
      ),
    ).toBeInTheDocument();
  });

  test("a QC strain asks for one general AST test and other material does not", async () => {
    serve(["atcc25922"]);
    renderSetup();
    const hint =
      "For AST controls, pick one general test such as AST QC: every antibiotic's control result is filed under it.";
    const picker = await screen.findByRole("combobox", {
      name: /Control Material/,
    });

    await userEvent.type(picker, "Level 2");
    expect(screen.queryByText(hint)).not.toBeInTheDocument();

    await userEvent.clear(picker);
    await userEvent.type(picker, "25922");
    await userEvent.click(await screen.findByText("atcc25922"));
    expect(screen.getByText(hint)).toBeInTheDocument();
  });

  test("a material that is no QC strain can still be typed", async () => {
    serve(["atcc25922"]);
    renderSetup();

    await userEvent.type(
      await screen.findByRole("combobox", { name: /Control Material/ }),
      "Level 2 lyophilised",
    );

    expect(material()).toHaveValue("Level 2 lyophilised");
  });

  test("leaving the strain picker empty says Control Material is required", async () => {
    serve(["atcc25922"]);
    renderSetup();

    await userEvent.click(
      await screen.findByRole("combobox", { name: /Control Material/ }),
    );
    await userEvent.tab();

    expect(
      await screen.findByText(
        messages["qc.controlLot.validation.materialRequired"],
      ),
    ).toBeInTheDocument();
  });

  test("a site with no QC strains keeps the plain text field", async () => {
    serve([]);
    renderSetup();

    await screen.findByText("Bench / no analyzer (manual method)");
    expect(material()).toHaveAttribute("type", "text");
    expect(
      screen.queryByRole("combobox", { name: /Control Material/ }),
    ).not.toBeInTheDocument();
  });

  test("choosing an analyzer turns the strain picker back into text", async () => {
    serve(["atcc25922"]);
    renderSetup();

    await screen.findByRole("combobox", { name: /Control Material/ });
    await userEvent.click(
      screen.getByText("Bench / no analyzer (manual method)"),
    );
    await userEvent.click(await screen.findByText("Cobas c111"));

    expect(
      screen.queryByRole("combobox", { name: /Control Material/ }),
    ).not.toBeInTheDocument();
    expect(material()).toHaveAttribute("type", "text");
  });
});
