/**
 * An alert rule names a measurement. On a multi-component test the test name
 * does not: a rule about the numeric Ct Value and one about the coded PCR
 * Result beside it are different rules, and the editor has to let the user say
 * which. A single-component test has nothing to disambiguate, so it keeps the
 * simpler form it has always had.
 */

// ========== MOCKS (before imports) ==========
vi.mock("../../../utils/Utils", () => ({
  getFromOpenElisServer: vi.fn(),
  postToOpenElisServer: vi.fn(),
  putToOpenElisServerFullResponse: vi.fn(),
}));

// ========== IMPORTS ==========
import React from "react";
import { fireEvent, render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import AlertRuleModal from "./AlertRuleModal";
import {
  getFromOpenElisServer,
  postToOpenElisServer,
  putToOpenElisServerFullResponse,
} from "../../../utils/Utils";
import messages from "../../../../languages/en.json";

const COMPONENTS = [
  { id: "c-pcr", value: "PCR Result" },
  { id: "c-ct", value: "Ct Value" },
];
const SAMPLE_TYPES = [
  { id: "30", value: "Respiratory Swab" },
  { id: "31", value: "Saliva" },
];

const serve = ({ components = COMPONENTS, sampleTypes = SAMPLE_TYPES }) => {
  getFromOpenElisServer.mockImplementation((url, cb) => {
    if (url.endsWith("/components")) cb(components);
    else if (url.endsWith("/sample-types")) cb(sampleTypes);
    else cb([]);
  });
};

const renderModal = (rule = null) =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <AlertRuleModal
        open={true}
        onClose={() => {}}
        testId="300"
        rule={rule}
        onSaved={() => {}}
      />
    </IntlProvider>,
  );

beforeEach(() => {
  vi.clearAllMocks();
  postToOpenElisServer.mockImplementation((url, payload, cb) => cb(201));
});

describe("AlertRuleModal scope", () => {
  it("offers the component and specimen a multi-component test needs", async () => {
    serve({});
    renderModal();

    expect(
      await screen.findByText(
        messages["label.testCatalog.alerts.field.component"],
      ),
    ).toBeInTheDocument();
    expect(
      screen.getByText(messages["label.testCatalog.alerts.field.sampleType"]),
    ).toBeInTheDocument();
  });

  it("stays simple when there is nothing to disambiguate", async () => {
    serve({ components: [{ id: "c-only", value: "Result" }], sampleTypes: [] });
    renderModal();

    await screen.findByLabelText(
      messages["label.testCatalog.alerts.field.name"],
    );
    expect(
      screen.queryByText(messages["label.testCatalog.alerts.field.component"]),
    ).not.toBeInTheDocument();
    expect(
      screen.queryByText(messages["label.testCatalog.alerts.field.sampleType"]),
    ).not.toBeInTheDocument();
  });

  it("sends the chosen component and specimen with the rule", async () => {
    serve({});
    renderModal();

    fireEvent.change(
      await screen.findByLabelText(
        messages["label.testCatalog.alerts.field.name"],
      ),
      { target: { value: "High Ct" } },
    );
    fireEvent.click(screen.getByText("Any component"));
    fireEvent.click(await screen.findByText("Ct Value"));
    fireEvent.click(screen.getByText("Any sample type"));
    fireEvent.click(await screen.findByText("Respiratory Swab"));
    fireEvent.click(screen.getByText(messages["button.save"]));

    const body = JSON.parse(postToOpenElisServer.mock.calls[0][1]);
    expect(body.componentId).toBe("c-ct");
    expect(body.sampleTypeId).toBe("30");
  });

  it("sends nothing for a rule left watching the whole test", async () => {
    serve({});
    renderModal();

    fireEvent.change(
      await screen.findByLabelText(
        messages["label.testCatalog.alerts.field.name"],
      ),
      { target: { value: "Any abnormal" } },
    );
    fireEvent.click(screen.getByText(messages["button.save"]));

    const body = JSON.parse(postToOpenElisServer.mock.calls[0][1]);
    expect(body.componentId).toBeNull();
    expect(body.sampleTypeId).toBeNull();
  });

  it("shows an existing rule's scope when editing it", async () => {
    serve({});
    renderModal({
      id: "r1",
      name: "High Ct",
      triggerType: "ALL",
      componentId: "c-ct",
      sampleTypeId: "31",
    });

    expect(await screen.findByText("Ct Value")).toBeInTheDocument();
    expect(screen.getByText("Saliva")).toBeInTheDocument();
  });

  /**
   * OGC-1506 FR-E9: rules are turned off, never deleted, so a rule can outlive
   * its specimen's link to the test. Its edit names that specimen and lets it be
   * re-scoped, even where one specimen would otherwise hide the picker.
   */
  it("names a specimen the test no longer runs on and lets the rule be re-scoped", async () => {
    serve({
      components: [{ id: "c-only", value: "Result" }],
      sampleTypes: [{ id: "30", value: "Respiratory Swab" }],
    });
    putToOpenElisServerFullResponse.mockImplementation((url, body, cb) =>
      cb({ status: 200, json: () => Promise.resolve({}) }),
    );
    renderModal({
      id: "r1",
      name: "Plasma rule",
      triggerType: "ALL",
      sampleTypeId: "44",
      enabled: false,
      version: "v1",
    });

    expect(
      await screen.findByText(
        messages["label.testCatalog.alerts.scope.sampleTypeGone"],
      ),
    ).toBeInTheDocument();
    fireEvent.click(
      screen.getByText(
        messages["label.testCatalog.alerts.scope.sampleTypeGone"],
      ),
    );
    fireEvent.click(await screen.findByText("Any sample type"));
    fireEvent.click(
      screen.getByRole("button", { name: messages["button.save"] }),
    );

    expect(
      JSON.parse(putToOpenElisServerFullResponse.mock.calls[0][1]).sampleTypeId,
    ).toBeNull();
  });

  it("never calls a specimen gone when the specimens could not be read", async () => {
    getFromOpenElisServer.mockImplementation((url, cb) => {
      if (url.endsWith("/components")) cb([{ id: "c-only", value: "Result" }]);
      else if (url.endsWith("/sample-types")) cb(undefined);
      else cb([]);
    });
    renderModal({
      id: "r1",
      name: "Serum rule",
      triggerType: "ALL",
      sampleTypeId: "30",
    });

    await screen.findByDisplayValue("Serum rule");
    expect(
      screen.queryByText(
        messages["label.testCatalog.alerts.scope.sampleTypeGone"],
      ),
    ).not.toBeInTheDocument();
  });

  it("keeps a single-specimen test's form simple when the rule's specimen is still on it", async () => {
    serve({
      components: [{ id: "c-only", value: "Result" }],
      sampleTypes: [{ id: "30", value: "Respiratory Swab" }],
    });
    renderModal({
      id: "r1",
      name: "Swab rule",
      triggerType: "ALL",
      sampleTypeId: "30",
    });

    await screen.findByDisplayValue("Swab rule");
    expect(
      screen.queryByText(messages["label.testCatalog.alerts.field.sampleType"]),
    ).not.toBeInTheDocument();
  });

  /** OGC-1463: an edit carries the rule's version; a stale one is refused in words. */
  it("sends the rule's version on edit and shows a stale refusal", async () => {
    serve({ components: [{ id: "c-only", value: "Result" }], sampleTypes: [] });
    putToOpenElisServerFullResponse.mockImplementation((url, body, cb) =>
      cb({
        status: 409,
        json: () => Promise.resolve({ conflict: "stale", version: "v2" }),
      }),
    );
    renderModal({
      id: "r1",
      name: "Critical",
      triggerType: "CRITICAL",
      notifyEmail: true,
      notifyCustomEmail: "lab@example.org",
      enabled: true,
      version: "v1",
    });
    await screen.findByDisplayValue("Critical");

    fireEvent.click(
      screen.getByRole("button", { name: messages["button.save"] }),
    );

    expect(
      await screen.findByTestId("alert-rule-stale-save"),
    ).toBeInTheDocument();
    expect(
      JSON.parse(putToOpenElisServerFullResponse.mock.calls[0][1]).version,
    ).toBe("v1");
  });

  /** OGC-1467: the inputs stop at their columns, and a refusal says why. */
  it("stops the inputs at their columns and explains a refused rule", async () => {
    serve({ components: [{ id: "c-only", value: "Result" }], sampleTypes: [] });
    postToOpenElisServer.mockImplementation((url, payload, cb) => cb(400));
    const { container } = renderModal();

    expect(container.querySelector("#alert-name")).toHaveAttribute(
      "maxlength",
      "100",
    );
    expect(container.querySelector("#recipient-custom-phone")).toHaveAttribute(
      "maxlength",
      "20",
    );
    expect(container.querySelector("#recipient-custom-email")).toHaveAttribute(
      "maxlength",
      "100",
    );
    fireEvent.change(container.querySelector("#alert-name"), {
      target: { value: "Critical glucose" },
    });
    fireEvent.click(screen.getByRole("button", { name: "Save" }));

    expect(
      await screen.findByText(messages["label.testCatalog.alerts.saveRefused"]),
    ).toBeInTheDocument();
  });
});
