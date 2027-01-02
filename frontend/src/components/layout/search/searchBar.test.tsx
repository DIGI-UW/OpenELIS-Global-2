import React from "react";
import { act, fireEvent, render, screen } from "@testing-library/react";
import { IntlProvider } from "react-intl";
import { beforeEach, describe, expect, test, vi } from "vitest";
import messages from "../../../languages/en.json";
import SearchBar from "./searchBar";
import { fetchPatientData, type PatientSearchResult } from "./searchService";

vi.mock("./searchService", async (importOriginal) => ({
  ...(await importOriginal<typeof import("./searchService")>()),
  fetchPatientData: vi.fn(),
}));
vi.mock("../../patient/photoManagement/photoAvatar/AyncAvatar", () => ({
  default: () => null,
}));
vi.mock("../../common/useInAppNavigation", () => ({
  default: () => () => () => {},
}));

const ANNA = { patientID: "11", firstName: "Anna", lastName: "Adams" };
const ANIL = { patientID: "12", firstName: "Anil", lastName: "Brown" };

const box = () => screen.getByRole("searchbox") as HTMLInputElement;
const type = (value: string) => fireEvent.change(box(), { target: { value } });

/** Delivers the server's answer to the search for `query`. */
const answer = (query: string, patients: PatientSearchResult[]) => {
  const call = vi
    .mocked(fetchPatientData)
    .mock.calls.find(([searched]) => searched === query);
  if (!call) throw new Error(`"${query}" was not searched`);
  act(() => call[1](patients));
};

describe("SearchBar answers that arrive late", () => {
  beforeEach(() => {
    vi.mocked(fetchPatientData).mockReset();
    render(
      <IntlProvider locale="en" messages={messages}>
        <SearchBar />
      </IntlProvider>,
    );
  });

  test("shows the patients found for the text in the box", () => {
    type("an");
    answer("an", [ANNA, ANIL]);

    expect(screen.getByText("Adams Anna")).toBeTruthy();
    expect(screen.getByText("Brown Anil")).toBeTruthy();
  });

  test("an answer to older text does not replace the newer one", () => {
    type("an");
    type("anna");
    answer("anna", [ANNA]);
    answer("an", [ANNA, ANIL]);

    expect(screen.getByText("Adams Anna")).toBeTruthy();
    expect(screen.queryByText("Brown Anil")).toBeNull();
  });

  test("an answer to older text does not end the wait for the newer one", () => {
    type("an");
    type("anna");
    answer("an", [ANNA, ANIL]);

    expect(screen.queryByText("Brown Anil")).toBeNull();
    expect(screen.getByText("loading", { exact: false })).toBeTruthy();
  });

  test("the clear button drops the search still under way", () => {
    type("an");
    fireEvent.click(
      screen.getByRole("button", { name: messages["label.button.clear"] }),
    );

    expect(screen.queryByText("loading", { exact: false })).toBeNull();
    answer("an", [ANNA]);
    expect(box().value).toBe("");
    expect(screen.queryByText("Adams Anna")).toBeNull();
  });

  test("deleting the text drops the search still under way", () => {
    type("an");
    type("");
    answer("an", [ANNA]);

    expect(screen.queryByText("Adams Anna")).toBeNull();
  });

  test("the Search button's answer is dropped once the box is cleared", () => {
    type("an");
    answer("an", [ANNA]);
    fireEvent.click(
      screen.getByRole("button", { name: messages["label.button.search"] }),
    );
    const repeated = vi.mocked(fetchPatientData).mock.calls[1][1];
    type("");
    act(() => repeated([ANNA]));

    expect(screen.queryByText("Adams Anna")).toBeNull();
  });

  test("choosing a patient closes the list", () => {
    type("an");
    answer("an", [ANNA]);
    fireEvent.click(screen.getByText("Adams Anna"));

    expect(box().value).toBe("");
    expect(screen.queryByText("Adams Anna")).toBeNull();
  });
});
