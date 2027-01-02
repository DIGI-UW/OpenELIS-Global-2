import React from "react";
import { vi } from "vitest";
import { fireEvent, render } from "@testing-library/react";
import { IntlProvider } from "react-intl";
import messages from "../../../languages/en.json";
import { MenuCheckBox } from "./MenuUtil";

const renderWithIntl = (ui) =>
  render(
    <IntlProvider locale="en" messages={messages}>
      {ui}
    </IntlProvider>,
  );

describe("MenuCheckBox", () => {
  it("updates nested menuItem immutably when toggling a child checkbox", () => {
    const original = {
      menu: { elementId: "root", displayKey: "home.label", isActive: true },
      childMenus: [
        {
          menu: {
            elementId: "child",
            displayKey: "sidenav.label.reports",
            isActive: true,
          },
          childMenus: [],
        },
      ],
    };
    const setMenuItem = vi.fn();

    renderWithIntl(
      <MenuCheckBox
        menuItem={original}
        setMenuItem={setMenuItem}
        path="$"
        recurse={true}
      />,
    );

    fireEvent.click(document.getElementById("child_checkbox"));

    expect(setMenuItem).toHaveBeenCalledTimes(1);
    const updated = setMenuItem.mock.calls[0][0];

    // Original state must remain untouched
    expect(original.childMenus[0].menu.isActive).toBe(true);
    // Updated state must reflect the toggle
    expect(updated.childMenus[0].menu.isActive).toBe(false);
    expect(updated).not.toBe(original);
    expect(updated.childMenus).not.toBe(original.childMenus);
  });

  it("handles undefined path safely without throwing", () => {
    const original = {
      menu: { elementId: "root", displayKey: "home.label", isActive: true },
      childMenus: [],
    };
    const setMenuItem = vi.fn();

    renderWithIntl(
      <MenuCheckBox menuItem={original} setMenuItem={setMenuItem} />,
    );

    fireEvent.click(document.getElementById("root_checkbox"));

    expect(setMenuItem).toHaveBeenCalledTimes(1);
    expect(setMenuItem.mock.calls[0][0].menu.isActive).toBe(false);
    expect(original.menu.isActive).toBe(true);
  });

  it("returns empty output safely when menu object is missing", () => {
    const { container } = renderWithIntl(
      <MenuCheckBox menuItem={{}} setMenuItem={vi.fn()} path="$" />,
    );
    expect(container.firstChild).toBeNull();
  });
});
