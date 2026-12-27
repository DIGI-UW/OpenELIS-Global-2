import React, { useState } from "react";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { IntlProvider } from "react-intl";
import "@testing-library/jest-dom";
import messages from "../../../languages/en.json";
import ProfileStringList from "./ProfileStringList";

const Harness = ({ initial, choices }) => {
  const [values, setValues] = useState(initial);
  return (
    <IntlProvider locale="en" messages={messages}>
      <ProfileStringList
        id="extensions"
        label="Extensions"
        values={values}
        choices={choices}
        onChange={setValues}
      />
    </IntlProvider>
  );
};

const item = (number) => screen.getByLabelText(`Extensions ${number}`);
const removeButtons = () =>
  screen.getAllByRole("button", { name: "Remove value" });
const addButton = () => screen.getByRole("button", { name: "Add value" });

describe("keyboard use of a list of values", () => {
  it("moves focus to the value that was just added", async () => {
    render(<Harness initial={[".csv", ".xls"]} />);
    await userEvent.click(addButton());
    expect(item(3)).toHaveFocus();
  });

  it("moves focus to the new value when the list uses choices", async () => {
    render(<Harness initial={["result"]} choices={["result", "ctValue"]} />);
    await userEvent.click(addButton());
    expect(item(2)).toHaveFocus();
  });

  it("keeps focus in the list when a value is removed", async () => {
    render(<Harness initial={[".csv", ".xls", ".ods"]} />);
    await userEvent.click(removeButtons()[1]);
    expect(screen.queryByDisplayValue(".xls")).not.toBeInTheDocument();
    // the value that took the removed one's place receives focus
    expect(item(2)).toHaveValue(".ods");
    expect(item(2)).toHaveFocus();
  });

  it("moves focus to the previous value when the last one is removed", async () => {
    render(<Harness initial={[".csv", ".xls"]} />);
    await userEvent.click(removeButtons()[1]);
    expect(item(1)).toHaveValue(".csv");
    expect(item(1)).toHaveFocus();
  });

  it("moves focus to Add value when the only value is removed", async () => {
    render(<Harness initial={[".csv"]} />);
    await userEvent.click(removeButtons()[0]);
    expect(addButton()).toHaveFocus();
  });
});
