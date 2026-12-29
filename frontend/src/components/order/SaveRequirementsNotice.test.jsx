import React from "react";
import { render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { describe, it, expect } from "vitest";
import messages from "../../languages/en.json";
import SaveRequirementsNotice from "./SaveRequirementsNotice";

const renderNotice = (requirements) =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <SaveRequirementsNotice requirements={requirements} />
    </IntlProvider>,
  );

describe("SaveRequirementsNotice", () => {
  it("renders nothing when requirements is empty", () => {
    const { container } = renderNotice([]);
    expect(container).toBeEmptyDOMElement();
    expect(
      screen.queryByTestId("save-requirements-notice"),
    ).not.toBeInTheDocument();
  });

  it("renders nothing when every requirement is met", () => {
    const { container } = renderNotice([
      { met: true, labelId: "order.save.requirement.labNumber" },
      { met: true, labelId: "order.save.requirement.sampleType" },
    ]);
    expect(container).toBeEmptyDOMElement();
  });

  it("shows a non-dismissible info notice for a single unmet requirement", () => {
    renderNotice([
      { met: false, labelId: "order.save.requirement.labNumber" },
      { met: true, labelId: "order.save.requirement.sampleType" },
    ]);

    const notice = screen.getByTestId("save-requirements-notice");
    expect(notice).toBeInTheDocument();
    expect(notice).toHaveAttribute("role", "status");
    expect(screen.getByText("Required before saving")).toBeInTheDocument();
    expect(
      screen.getByText("Add a lab number before saving."),
    ).toBeInTheDocument();
    expect(screen.queryByText(/sample type/i)).not.toBeInTheDocument();
    expect(screen.queryByRole("button")).not.toBeInTheDocument();
  });

  it("lists two unmet requirements joined with 'and' while omitting met ones", () => {
    renderNotice([
      { met: false, labelId: "order.save.requirement.labNumber" },
      { met: true, labelId: "order.save.requirement.patient" },
      { met: false, labelId: "order.save.requirement.sampleType" },
    ]);

    expect(
      screen.getByText(
        "Add a lab number and at least one sample type before saving.",
      ),
    ).toBeInTheDocument();
    expect(screen.queryByText(/patient/i)).not.toBeInTheDocument();
  });

  it("lists three or more unmet requirements with commas and 'and'", () => {
    renderNotice([
      { met: false, labelId: "order.save.requirement.labNumber" },
      { met: false, labelId: "order.save.requirement.samplingSite" },
      { met: false, labelId: "order.save.requirement.sampleType" },
    ]);

    expect(
      screen.getByText(
        "Add a lab number, a sampling site and at least one sample type before saving.",
      ),
    ).toBeInTheDocument();
  });

  it("updates visibility when requirements transition from unmet to met", () => {
    const { rerender } = renderNotice([
      { met: false, labelId: "order.save.requirement.labNumber" },
    ]);

    expect(screen.getByTestId("save-requirements-notice")).toBeInTheDocument();

    rerender(
      <IntlProvider locale="en" messages={messages}>
        <SaveRequirementsNotice
          requirements={[
            { met: true, labelId: "order.save.requirement.labNumber" },
          ]}
        />
      </IntlProvider>,
    );

    expect(
      screen.queryByTestId("save-requirements-notice"),
    ).not.toBeInTheDocument();
  });
});
