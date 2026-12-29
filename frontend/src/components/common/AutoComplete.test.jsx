/**
 * A list that arrives after the user has started typing must still offer the
 * matching entries (the Add Order site search showed "No suggestions
 * available." for good when the sites loaded a moment late).
 */
import React from "react";
import { fireEvent, render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import AutoComplete from "./AutoComplete";

const sites = [
  { id: "1", value: "CAMES" },
  { id: "2", value: "Kampala Clinic" },
];

const renderSearch = (suggestions) => (
  <AutoComplete
    id="siteName"
    label="Search Site Name"
    suggestions={suggestions}
    onSelect={() => {}}
  />
);

describe("AutoComplete", () => {
  it("offers matches from a list that arrives after typing", () => {
    const { rerender } = render(renderSearch([]));
    fireEvent.change(screen.getByLabelText("Search Site Name"), {
      target: { value: "cam" },
    });
    expect(screen.queryByText("CAMES")).not.toBeInTheDocument();

    rerender(renderSearch(sites));

    expect(screen.getByText("CAMES")).toBeInTheDocument();
    expect(screen.queryByText("Kampala Clinic")).not.toBeInTheDocument();
  });

  it("offers matches when typing starts before there is any list at all", () => {
    const { rerender } = render(renderSearch(undefined));
    fireEvent.change(screen.getByLabelText("Search Site Name"), {
      target: { value: "cam" },
    });

    rerender(renderSearch(sites));

    expect(screen.getByText("CAMES")).toBeInTheDocument();
  });

  it("still filters as the user types once the list is there", () => {
    render(renderSearch(sites));
    fireEvent.change(screen.getByLabelText("Search Site Name"), {
      target: { value: "kam" },
    });

    expect(screen.getByText("Kampala Clinic")).toBeInTheDocument();
    expect(screen.queryByText("CAMES")).not.toBeInTheDocument();
  });

  describe("after text that matches nothing", () => {
    const typeUnknown = (props) => {
      const onSelect = vi.fn();
      render(
        <AutoComplete
          id="siteName"
          label="Search Site Name"
          suggestions={sites}
          onSelect={onSelect}
          {...props}
        />,
      );
      const field = screen.getByLabelText("Search Site Name");
      const type = (value) => fireEvent.change(field, { target: { value } });
      type("zzz");
      return { field, type, onSelect };
    };

    it("is invalid only while the text matches nothing", () => {
      const { field, type } = typeUnknown();
      expect(field).toBeInvalid();

      type("kam");
      expect(screen.getByText("Kampala Clinic")).toBeInTheDocument();
      expect(field).toBeValid();

      type("kamx");
      expect(field).toBeInvalid();

      type("");
      expect(field).toBeValid();
    });

    it("stays valid where free text is allowed", () => {
      expect(typeUnknown({ allowFreeText: true }).field).toBeValid();
    });

    it("selects on Enter only from a list that is showing", () => {
      const { field, type, onSelect } = typeUnknown();

      type("");
      fireEvent.keyDown(field, { keyCode: 13 });
      expect(onSelect).not.toHaveBeenCalled();
      expect(field.value).toBe("");

      type("a");
      fireEvent.keyDown(field, { keyCode: 40 });
      fireEvent.keyDown(field, { keyCode: 13 });
      expect(onSelect.mock.calls).toEqual([["2"]]);
      expect(field.value).toBe("Kampala Clinic");
    });
  });
});
