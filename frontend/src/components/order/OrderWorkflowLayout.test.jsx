import React from "react";
import { act, render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { vi, describe, it, expect, beforeEach, afterEach } from "vitest";
import userEvent from "@testing-library/user-event";
import messages from "../../languages/en.json";

const { orderContextValue, push, replace, routerLocation, scanner } =
  vi.hoisted(() => ({
    orderContextValue: {
      saveStatus: "saved",
      isDirty: false,
      labNumber: "LAB-42",
      isReadOnly: false,
      isEditMode: false,
      enableEditMode: vi.fn(),
      orderData: {},
    },
    push: vi.fn(),
    replace: vi.fn(),
    routerLocation: { pathname: "/order/clinical/enter", search: "" },
    scanner: {},
  }));

vi.mock("react-router-dom", () => ({
  useLocation: () => routerLocation,
  useHistory: () => ({ push, replace }),
}));
vi.mock("./OrderContext", () => ({
  useOrderContext: () => orderContextValue,
  SaveStatus: {
    SAVED: "saved",
    SAVING: "saving",
    ERROR: "error",
    UNSAVED: "unsaved",
  },
}));
vi.mock("../common/PageBreadCrumb", () => ({
  default: ({ breadcrumbs }) => (
    <nav>
      {breadcrumbs.map((crumb) => (
        <span key={crumb.label}>{messages[crumb.label] || crumb.label}</span>
      ))}
    </nav>
  ),
}));
vi.mock("./OrderContextCard", () => ({ default: () => null }));
const { searchCases } = vi.hoisted(() => ({
  searchCases: vi.fn(() => Promise.resolve({ rows: [] })),
}));
vi.mock("../microbiology/CaseWorkspaceService", () => ({ searchCases }));
vi.mock("./BarcodeScannerBar", () => ({
  default: (props) => {
    scanner.props = props;
    return null;
  },
}));
vi.mock("./SaveNavigationButtons", () => ({
  default: () => <div data-testid="order-footer" />,
}));
vi.mock("./OrderStepper", async () => {
  const actual = await vi.importActual("./OrderStepper");
  return { ...actual, default: () => null };
});

import OrderWorkflowLayout from "./OrderWorkflowLayout";

const renderLayout = () =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <OrderWorkflowLayout title="order.step.enter">
        <div>form</div>
      </OrderWorkflowLayout>
    </IntlProvider>,
  );

describe("a step opened on an order the address names", () => {
  afterEach(() => {
    orderContextValue.awaitingAddressedOrder = "";
    orderContextValue.addressedOrderMissing = "";
  });

  it("shows the order loading instead of a form that could be typed into", () => {
    orderContextValue.awaitingAddressedOrder = "DEV01260000000000394";
    renderLayout();
    expect(
      screen.getByText("Loading order DEV01260000000000394..."),
    ).toBeInTheDocument();
    expect(screen.queryByText("form")).not.toBeInTheDocument();
  });

  it("shows the form once the order is in place", () => {
    orderContextValue.awaitingAddressedOrder = "";
    renderLayout();
    expect(screen.getByText("form")).toBeInTheDocument();
    expect(screen.queryByText("Failed to load order")).not.toBeInTheDocument();
  });

  it("says the order it names could not be loaded, rather than show a blank order silently", () => {
    orderContextValue.addressedOrderMissing = "DEV01260000000000999";
    renderLayout();
    expect(screen.getByText("Failed to load order")).toBeInTheDocument();
    expect(screen.getByText("DEV01260000000000999")).toBeInTheDocument();
    expect(screen.getByText("form")).toBeInTheDocument();
  });
});

/**
 * OGC-1239: a step opened on an order that could not be loaded kept that order
 * in its address after another order was scanned, so a refresh brought the
 * failed order back instead of the scanned one.
 */
describe("an order scanned on a step", () => {
  beforeEach(() => {
    replace.mockClear();
    routerLocation.pathname = "/order/clinical/collect";
    routerLocation.search = "?labNumber=NOTANORDER999";
  });

  afterEach(() => {
    routerLocation.pathname = "/order/clinical/enter";
    routerLocation.search = "";
  });

  it("becomes the order the address names, on the same step", () => {
    renderLayout();

    act(() =>
      scanner.props.onOrderLoaded({ labNumber: "DEV01260000000000476" }, true),
    );

    expect(replace).toHaveBeenCalledWith({
      pathname: "/order/clinical/collect",
      search: "?labNumber=DEV01260000000000476",
    });
  });
});

describe("the state after the entry step saves", () => {
  beforeEach(() => {
    push.mockClear();
    orderContextValue.saveStatus = "saved";
    orderContextValue.isDirty = false;
    orderContextValue.labNumber = "LAB-42";
  });

  it("leads with the domain action, not a generic order parent", () => {
    renderLayout();
    expect(screen.getByText("Clinical Orders")).toBeInTheDocument();
    expect(screen.queryByText("Add Generic Order")).not.toBeInTheDocument();
  });

  it("names the saved order and offers the next step", async () => {
    renderLayout();

    const collect = messages["order.step.prepare"];
    expect(screen.getByText("Order LAB-42 saved")).toBeInTheDocument();
    expect(screen.getByText(`Next: ${collect}`)).toBeInTheDocument();
    await userEvent
      .setup()
      .click(screen.getByRole("button", { name: collect }));
    expect(push).toHaveBeenCalledWith("/order/clinical/collect");
  });

  it("leaves focus and typing with the form of a reopened saved order", async () => {
    render(
      <IntlProvider locale="en" messages={messages}>
        <OrderWorkflowLayout title="order.step.enter">
          <label>
            Collection Date
            <input />
          </label>
        </OrderWorkflowLayout>
      </IntlProvider>,
    );
    const collect = messages["order.step.prepare"];
    expect(screen.getByRole("button", { name: collect })).not.toHaveFocus();

    const user = userEvent.setup();
    const date = screen.getByRole("textbox", { name: "Collection Date" });
    await user.click(date);
    await user.keyboard("2026-09-28{Enter}");

    expect(date).toHaveFocus();
    expect(date).toHaveValue("2026-09-28");
    expect(push).not.toHaveBeenCalled();
  });

  it("says nothing while the order is unsaved or has changed since", () => {
    orderContextValue.labNumber = null;
    const first = renderLayout();
    expect(screen.queryByText(/saved$/)).not.toBeInTheDocument();
    first.unmount();

    orderContextValue.labNumber = "LAB-42";
    orderContextValue.isDirty = true;
    renderLayout();
    expect(screen.queryByText("Order LAB-42 saved")).not.toBeInTheDocument();
  });
});

// OGC-1266 FR-A4: a cancelled order is read-only and offers no Edit.
describe("a cancelled order", () => {
  beforeEach(() => {
    orderContextValue.isReadOnly = true;
    orderContextValue.progress = {
      status: "CANCELLED",
      cancelReason: "Duplicate order",
    };
  });

  afterEach(() => {
    orderContextValue.isReadOnly = false;
    orderContextValue.progress = undefined;
  });

  it("says why it was cancelled and offers no Edit", () => {
    renderLayout();

    expect(
      screen.getByText("This order was cancelled: Duplicate order"),
    ).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Edit" })).toBeNull();
  });
});

describe("the save status indicator", () => {
  beforeEach(() => {
    orderContextValue.saveStatus = "saved";
    orderContextValue.isDirty = false;
    orderContextValue.labNumber = "LAB-42";
    orderContextValue.orderId = "42";
  });

  // OGC-1201 AE: saveStatus starts at SAVED, so a brand-new entry form
  // announced an order that had never been saved. OGC-1051 is the same
  // indicator claiming the opposite; neither is true before an order exists.
  it("says nothing on an untouched new order", () => {
    orderContextValue.labNumber = null;
    orderContextValue.orderId = null;
    renderLayout();

    expect(screen.queryByText("Saved")).not.toBeInTheDocument();
    expect(screen.queryByText("Unsaved changes")).not.toBeInTheDocument();
  });

  it("reports unsaved changes once the user edits a new order", () => {
    orderContextValue.labNumber = null;
    orderContextValue.orderId = null;
    orderContextValue.isDirty = true;
    renderLayout();

    expect(screen.getByText("Unsaved changes")).toBeInTheDocument();
  });

  it("reports a saved order that exists", () => {
    renderLayout();

    expect(screen.getByText("Saved")).toBeInTheDocument();
  });

  it("reports a failed save on an order that does not exist yet", () => {
    orderContextValue.labNumber = null;
    orderContextValue.orderId = null;
    orderContextValue.isDirty = true;
    orderContextValue.saveStatus = "error";
    renderLayout();

    expect(screen.getByText("Save failed")).toBeInTheDocument();
  });
});

describe("the microbiology cases a saved order opened", () => {
  beforeEach(() => {
    push.mockClear();
    searchCases.mockReset();
    orderContextValue.saveStatus = "saved";
    orderContextValue.isDirty = false;
    orderContextValue.labNumber = "LAB-42";
  });

  it("names each case's lab unit and opens the case", async () => {
    searchCases.mockResolvedValue({
      rows: [{ id: "case-1", labUnit: "M4 Bacteriology" }],
    });
    renderLayout();

    await screen.findByText("Opened a microbiology case in M4 Bacteriology");
    expect(searchCases.mock.calls[0][0]).toContain("accessionNumber=LAB-42");
    await userEvent.click(screen.getByRole("button", { name: "Open case" }));
    expect(push).toHaveBeenCalledWith(
      expect.stringContaining("/Microbiology/cases/case-1"),
    );
    expect(screen.queryByText("Focus sentinel")).toBeNull();
  });

  it("ignores a late answer for the order shown before", async () => {
    let lateAnswer;
    searchCases
      .mockImplementationOnce(
        () =>
          new Promise((resolve) => {
            lateAnswer = resolve;
          }),
      )
      .mockResolvedValueOnce({
        rows: [{ id: "case-2", labUnit: "TB unit" }],
      });
    const view = renderLayout();
    orderContextValue.labNumber = "LAB-43";
    view.rerender(
      <IntlProvider locale="en" messages={messages}>
        <OrderWorkflowLayout title="order.step.enter">
          <div>form</div>
        </OrderWorkflowLayout>
      </IntlProvider>,
    );

    await screen.findByText("Opened a microbiology case in TB unit");
    await act(async () =>
      lateAnswer({ rows: [{ id: "case-1", labUnit: "M4 Bacteriology" }] }),
    );
    expect(
      screen.queryByText("Opened a microbiology case in M4 Bacteriology"),
    ).toBeNull();
    expect(
      screen.getByText("Opened a microbiology case in TB unit"),
    ).toBeInTheDocument();
  });

  it("says nothing for an order with unsaved changes", () => {
    orderContextValue.isDirty = true;
    searchCases.mockResolvedValue({
      rows: [{ id: "case-1", labUnit: "M4 Bacteriology" }],
    });
    renderLayout();

    expect(searchCases).not.toHaveBeenCalled();
    expect(screen.queryByText(/Opened a microbiology case/)).toBeNull();
  });
});

/**
 * Report NCE rendered under Back, as the last button of the page. An action
 * on the order follows the step's content and comes before the footer.
 */
describe("actions on the order", () => {
  const renderWithActions = () =>
    render(
      <IntlProvider locale="en" messages={messages}>
        <OrderWorkflowLayout
          title="order.step.sampleCheck"
          pageActions={<button>Report NCE</button>}
        >
          <div>form</div>
        </OrderWorkflowLayout>
      </IntlProvider>,
    );
  const follows = (first, second) =>
    Boolean(
      first.compareDocumentPosition(second) & Node.DOCUMENT_POSITION_FOLLOWING,
    );

  afterEach(() => {
    orderContextValue.awaitingAddressedOrder = "";
  });

  it("come after the step's content and before the footer", () => {
    renderWithActions();
    const action = screen.getByRole("button", { name: "Report NCE" });
    const footer = screen.getByTestId("order-footer");

    expect(follows(screen.getByText("form"), action)).toBe(true);
    expect(follows(action, footer)).toBe(true);
  });

  it("stay outside the content a read-only order locks", () => {
    renderWithActions();

    expect(
      screen
        .getByRole("button", { name: "Report NCE" })
        .closest(".order-content-section"),
    ).toBeNull();
  });

  it("wait for the order the address names", () => {
    orderContextValue.awaitingAddressedOrder = "DEV01260000000000394";
    renderWithActions();

    expect(screen.queryByRole("button", { name: "Report NCE" })).toBeNull();
  });
});
