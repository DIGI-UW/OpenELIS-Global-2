import React, { useState } from "react";
import { act, fireEvent, render, screen, within } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import userEvent from "@testing-library/user-event";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import messages from "../../../../languages/en.json";
import RequesterSection from "./RequesterSection";
import { withSavedSite } from "../../orderDataUtils";
import { ConfigurationContext } from "../../../layout/Layout";

const { getFromOpenElisServerMock, possibleMatchesMock, postFullMock } =
  vi.hoisted(() => ({
    getFromOpenElisServerMock: vi.fn(),
    possibleMatchesMock: vi.fn(),
    postFullMock: vi.fn(),
  }));

vi.mock("../../../utils/Utils", async (importOriginal) => ({
  getFromOpenElisServer: (url, callback, ...rest) =>
    url.startsWith("/rest/possible-matches/")
      ? callback(possibleMatchesMock(url))
      : getFromOpenElisServerMock(url, callback, ...rest),
  postToOpenElisServerFullResponse: (...args) => postFullMock(...args),
  toLocalIsoDate: (await importOriginal()).toLocalIsoDate,
}));

const lastOrderUpdate = (setOrderData) =>
  setOrderData.mock.calls[setOrderData.mock.calls.length - 1][0]({
    sampleOrderItems: {},
  }).sampleOrderItems;

function renderSection({
  workflowType = "clinical",
  orderData = { sampleOrderItems: {} },
  setOrderData = vi.fn(),
  isReadOnly = false,
  configurationProperties = {},
  restoreRemembered,
} = {}) {
  return render(
    <ConfigurationContext.Provider value={{ configurationProperties }}>
      <IntlProvider locale="en" messages={messages}>
        <RequesterSection
          orderData={orderData}
          setOrderData={setOrderData}
          isReadOnly={isReadOnly}
          workflowType={workflowType}
          restoreRemembered={restoreRemembered}
        />
      </IntlProvider>
    </ConfigurationContext.Provider>,
  );
}

// Wraps RequesterSection with real React state, the way its actual parent
// (OrderContext) does — needed to reproduce bugs that only appear across a
// setOrderData -> re-render cycle, like the "typing locks the field" bug.
function StatefulSection({ workflowType, initialOrderData }) {
  const [orderData, setOrderData] = useState(initialOrderData);
  return (
    <IntlProvider locale="en" messages={messages}>
      <RequesterSection
        orderData={orderData}
        setOrderData={setOrderData}
        isReadOnly={false}
        workflowType={workflowType}
      />
    </IntlProvider>
  );
}

function renderControlledRequester(initialOrderData) {
  let latestOrderData = initialOrderData;

  function ControlledRequester() {
    const [orderData, setOrderData] = useState(initialOrderData);
    latestOrderData = orderData;
    return (
      <RequesterSection
        orderData={orderData}
        setOrderData={setOrderData}
        isReadOnly={false}
        workflowType="clinical"
      />
    );
  }

  render(
    <ConfigurationContext.Provider value={{ configurationProperties: {} }}>
      <IntlProvider locale="en" messages={messages}>
        <ControlledRequester />
      </IntlProvider>
    </ConfigurationContext.Provider>,
  );

  return () => latestOrderData;
}

describe("RequesterSection", () => {
  beforeEach(() => {
    getFromOpenElisServerMock.mockReset();
    possibleMatchesMock.mockReset();
    possibleMatchesMock.mockReturnValue({ matches: [] });
    postFullMock.mockReset();
  });

  // Vector previously had the entire organization/site search block
  // hidden via `workflowType !== "vector"`, forcing it through Provider only.
  it("renders the Requesting Organization search for vector orders (no longer hidden)", () => {
    renderSection({ workflowType: "vector" });

    expect(
      screen.getByText("Requesting Organization Search"),
    ).toBeInTheDocument();
  });

  it("renders the Requesting Organization search for environmental orders", () => {
    renderSection({ workflowType: "environmental" });

    expect(
      screen.getByText("Requesting Organization Search"),
    ).toBeInTheDocument();
  });

  it("labels the section 'Site Search' for clinical orders", () => {
    renderSection({ workflowType: "clinical" });

    expect(screen.getByText("Site Search")).toBeInTheDocument();
    expect(
      screen.queryByText("Requesting Organization Search"),
    ).not.toBeInTheDocument();
  });

  // Provider is Clinical-only; env/vector use Requestor instead.
  it("shows Provider search for clinical orders and hides Requestor search", () => {
    renderSection({ workflowType: "clinical" });

    expect(screen.getByText("Provider Search")).toBeInTheDocument();
    expect(screen.queryByText("Requester Search")).not.toBeInTheDocument();
  });

  it("shows Requestor search for environmental/vector orders and hides Provider search", () => {
    renderSection({ workflowType: "environmental" });

    expect(screen.getByText("Requester Search")).toBeInTheDocument();
    expect(screen.queryByText("Provider Search")).not.toBeInTheDocument();
  });

  // Clinical Provider must surface Fax and Email (v1 dropped them).
  it("renders Provider Fax and Email inputs for clinical orders", () => {
    renderSection({
      workflowType: "clinical",
      configurationProperties: { SHOW_FAX_FIELDS: "true" },
    });

    expect(screen.getByLabelText("Provider Fax")).toBeInTheDocument();
    expect(screen.getByLabelText("Provider Email")).toBeInTheDocument();
  });

  it("calls setOrderData with providerFax/providerEmail on input", () => {
    const setOrderData = vi.fn();
    renderSection({
      workflowType: "clinical",
      setOrderData,
      configurationProperties: { SHOW_FAX_FIELDS: "true" },
    });

    fireEvent.change(screen.getByLabelText("Provider Fax"), {
      target: { value: "555-1234" },
    });

    expect(setOrderData).toHaveBeenCalled();
    const updater = setOrderData.mock.calls[0][0];
    const result = updater({ sampleOrderItems: {} });
    expect(result.sampleOrderItems.providerFax).toBe("555-1234");
  });

  // Search & store — Requestor uses the same type-ahead mechanism
  // as Organization/Provider, against /rest/requestor/search.
  it("searches /rest/requestor/search and lets the user select a result", async () => {
    getFromOpenElisServerMock.mockImplementation((url, callback) => {
      if (url.startsWith("/rest/requestor/search")) {
        callback({
          requestors: [
            {
              id: "77",
              personId: "77",
              firstName: "Jane",
              lastName: "Doe",
              phone: "555-0000",
              email: "jane@example.com",
              department: "Water Quality",
            },
          ],
        });
      }
    });

    const setOrderData = vi.fn();
    renderSection({ workflowType: "environmental", setOrderData });

    fireEvent.change(screen.getByLabelText("Requester Name"), {
      target: { value: "Jane" },
    });

    await waitFor(() =>
      expect(getFromOpenElisServerMock).toHaveBeenCalledWith(
        expect.stringContaining("/rest/requestor/search?search=Jane"),
        expect.any(Function),
      ),
    );

    await waitFor(() => screen.getByText("Select"));
    fireEvent.click(screen.getByText("Select"));

    const updater =
      setOrderData.mock.calls[setOrderData.mock.calls.length - 1][0];
    const result = updater({ sampleOrderItems: {} });
    expect(result.sampleOrderItems.requestorPersonId).toBe("77");
    expect(result.sampleOrderItems.requestorFirstName).toBe("Jane");
    expect(result.sampleOrderItems.requestorDepartment).toBe("Water Quality");
  });

  it("clears Requestor selection back to empty fields", () => {
    const setOrderData = vi.fn();
    renderSection({
      workflowType: "vector",
      setOrderData,
      orderData: {
        sampleOrderItems: {
          requestorPersonId: "77",
          requestorFirstName: "Jane",
          requestorLastName: "Doe",
        },
      },
    });

    // Selected-card "Clear" links render as <Link> text; the Requestor one is
    // the only Clear affordance rendered once a Requestor is pre-selected in
    // this vector-only render (no site/provider selection in this fixture).
    const clearLinks = screen.getAllByText("Clear");
    fireEvent.click(clearLinks[clearLinks.length - 1]);

    const lastCall =
      setOrderData.mock.calls[setOrderData.mock.calls.length - 1];
    const result = lastCall[0]({
      sampleOrderItems: {
        requestorPersonId: "77",
        requestorFirstName: "Jane",
        requestorLastName: "Doe",
      },
    });
    expect(result.sampleOrderItems.requestorPersonId).toBe("");
    expect(result.sampleOrderItems.requestorFirstName).toBe("");
  });

  // Requestor's data fields (First/Last/Phone/Fax/Email/Department) used to
  // disable once a Requestor was selected/loaded, matching only the search
  // box — but Organization's equivalent contact fields were always editable.
  // Aligning Requestor with that so phone/email/etc. can be corrected without
  // clearing and re-searching.
  // A Requestor loaded from an existing order (via
  // requestorPersonId) now starts read-only/locked — "Edit details" unlocks
  // it in place. Previously (pre-task-#5) these fields were always editable
  // once loaded; that behavior moved to the "Edit details" flow instead.
  it("starts Requestor fields locked/read-only after a Requestor is selected/loaded, until Edit details is clicked", () => {
    renderSection({
      workflowType: "environmental",
      orderData: {
        sampleOrderItems: {
          requestorPersonId: "77",
          requestorFirstName: "Jane",
          requestorLastName: "Doe",
          requestorPhone: "555-0000",
        },
      },
    });

    expect(screen.getByLabelText("First Name")).toBeDisabled();
    expect(screen.getByLabelText("Last Name")).toBeDisabled();
    expect(screen.getByLabelText("Phone")).toBeDisabled();
    expect(screen.getByLabelText("Fax")).toBeDisabled();
    expect(screen.getByLabelText("Email")).toBeDisabled();
    expect(screen.getByLabelText("Department")).toBeDisabled();

    fireEvent.click(screen.getByText("Edit details"));

    expect(screen.getByLabelText("First Name")).not.toBeDisabled();
    expect(screen.getByLabelText("Last Name")).not.toBeDisabled();
    expect(screen.getByLabelText("Phone")).not.toBeDisabled();
    expect(screen.getByLabelText("Fax")).not.toBeDisabled();
    expect(screen.getByLabelText("Email")).not.toBeDisabled();
    expect(screen.getByLabelText("Department")).not.toBeDisabled();
  });

  // Bug: the requestorPersonId hydration effect used to also watch
  // requestorFirstName/requestorLastName. Typing into the free-text First
  // Name field set requestorFirstName, which the effect mistook for
  // "requestor data arrived from elsewhere" and immediately locked the field
  // via setSelectedRequestor — after exactly one keystroke, since every input
  // in this subsection is disabled once selectedRequestor is truthy.
  it("typing into Requestor First Name does not lock the field after one keystroke", () => {
    render(
      <StatefulSection
        workflowType="environmental"
        initialOrderData={{ sampleOrderItems: {} }}
      />,
    );

    const firstNameInput = screen.getByLabelText("First Name");
    fireEvent.change(firstNameInput, { target: { value: "J" } });

    expect(screen.getByLabelText("First Name")).not.toBeDisabled();

    fireEvent.change(screen.getByLabelText("First Name"), {
      target: { value: "Ja" },
    });
    fireEvent.change(screen.getByLabelText("First Name"), {
      target: { value: "Jan" },
    });
    fireEvent.change(screen.getByLabelText("First Name"), {
      target: { value: "Jane" },
    });

    expect(screen.getByLabelText("First Name")).toHaveValue("Jane");
    expect(screen.getByLabelText("First Name")).not.toBeDisabled();
    // No "Selected"/"Clear" card should have appeared — the user is still
    // composing a brand-new Requestor, nothing has been "selected".
    expect(screen.queryByText("Selected")).not.toBeInTheDocument();
  });

  // Requesting Organization needs its own phone/fax/email, separate
  // from any Requestor contact person.
  it("renders Organization contact fields for environmental/vector orders", () => {
    renderSection({
      workflowType: "environmental",
      configurationProperties: { SHOW_FAX_FIELDS: "true" },
    });

    expect(screen.getByLabelText("Organization Phone")).toBeInTheDocument();
    expect(screen.getByLabelText("Organization Fax")).toBeInTheDocument();
    expect(screen.getByLabelText("Organization Email")).toBeInTheDocument();
  });

  // Bug: typing a brand-new org name with no search match previously left
  // referringSiteName/newRequesterName unset, so the org-or-requestor backend
  // validation rejected the order even though the user had filled in an
  // organization — there was no way to actually create one on the fly.
  it("offers '+ Add new organization' when no search results match, and sets newRequesterName on click", async () => {
    getFromOpenElisServerMock.mockImplementation((url, callback) => {
      if (url.startsWith("/rest/organization/search")) {
        callback({ organizations: [] });
      }
    });

    const setOrderData = vi.fn();
    renderSection({ workflowType: "clinical", setOrderData });

    fireEvent.change(screen.getByLabelText(/Site Name/), {
      target: { value: "Brand New Clinic" },
    });

    await waitFor(() =>
      expect(
        screen.getByText('+ Add new organization "Brand New Clinic"'),
      ).toBeInTheDocument(),
    );

    fireEvent.click(
      screen.getByText('+ Add new organization "Brand New Clinic"'),
    );

    await waitFor(() =>
      expect(lastOrderUpdate(setOrderData).newRequesterName).toBe(
        "Brand New Clinic",
      ),
    );
    expect(lastOrderUpdate(setOrderData).referringSiteId).toBe("");
  });

  // Provider previously had no way to create a brand-new provider on the
  // fly — the search box was pure local state that never reached orderData.
  // Mirrors the Organization "+ Add new" affordance: promote the typed
  // search text into providerFirstName/providerLastName (split on the last
  // space) so the backend's existing new-Provider creation path picks it up.
  it("offers '+ Add new provider' when no search results match, and splits the name on click", async () => {
    getFromOpenElisServerMock.mockImplementation((url, callback) => {
      if (url.startsWith("/rest/provider/search")) {
        callback({ providers: [] });
      }
    });

    const setOrderData = vi.fn();
    renderSection({ workflowType: "clinical", setOrderData });

    fireEvent.change(screen.getByLabelText("Provider Name"), {
      target: { value: "Jane Doe" },
    });

    await waitFor(() =>
      expect(
        screen.getByText('+ Add new provider "Jane Doe"'),
      ).toBeInTheDocument(),
    );

    fireEvent.click(screen.getByText('+ Add new provider "Jane Doe"'));

    await waitFor(() =>
      expect(lastOrderUpdate(setOrderData).providerFirstName).toBe("Jane"),
    );
    expect(lastOrderUpdate(setOrderData).providerLastName).toBe("Doe");
    expect(lastOrderUpdate(setOrderData).providerPersonId).toBe("");
  });

  // Requestor previously had no "no match" affordance at all — unlike
  // Organization/Provider, there was no way to tell the user their typed
  // name didn't match anything, or to explicitly promote it into a new
  // Requestor. Mirrors the Provider "+ Add new" flow exactly.
  it("offers '+ Add new requestor' when no search results match, and splits the name on click", async () => {
    getFromOpenElisServerMock.mockImplementation((url, callback) => {
      if (url.startsWith("/rest/requestor/search")) {
        callback({ requestors: [] });
      }
    });

    const setOrderData = vi.fn();
    renderSection({ workflowType: "environmental", setOrderData });

    fireEvent.change(screen.getByLabelText("Requester Name"), {
      target: { value: "Jane Doe" },
    });

    await waitFor(() =>
      expect(
        screen.getByText('+ Add new requester "Jane Doe"'),
      ).toBeInTheDocument(),
    );
    expect(
      screen.getByText("No matching requester found."),
    ).toBeInTheDocument();

    fireEvent.click(screen.getByText('+ Add new requester "Jane Doe"'));

    const updater =
      setOrderData.mock.calls[setOrderData.mock.calls.length - 1][0];
    const result = updater({ sampleOrderItems: {} });
    expect(result.sampleOrderItems.requestorFirstName).toBe("Jane");
    expect(result.sampleOrderItems.requestorLastName).toBe("Doe");
    expect(result.sampleOrderItems.requestorPersonId).toBe("");
  });

  it("leaves a brand-new requestor's fields editable immediately, tagged 'New', with no Edit details link", async () => {
    getFromOpenElisServerMock.mockImplementation((url, callback) => {
      if (url.startsWith("/rest/requestor/search")) {
        callback({ requestors: [] });
      }
    });

    renderSection({ workflowType: "environmental" });

    fireEvent.change(screen.getByLabelText("Requester Name"), {
      target: { value: "Jane Doe" },
    });

    await waitFor(() =>
      expect(
        screen.getByText('+ Add new requester "Jane Doe"'),
      ).toBeInTheDocument(),
    );
    fireEvent.click(screen.getByText('+ Add new requester "Jane Doe"'));

    expect(screen.getByLabelText("First Name")).not.toBeDisabled();
    expect(screen.queryByText("Edit details")).not.toBeInTheDocument();
    expect(screen.getByText("New")).toBeInTheDocument();
  });

  it("disables '+ Add new requestor' and shows a message when restrictFreeTextRequestorEntry is true", async () => {
    getFromOpenElisServerMock.mockImplementation((url, callback) => {
      if (url.startsWith("/rest/requestor/search")) {
        callback({ requestors: [] });
      }
    });

    renderSection({
      workflowType: "environmental",
      configurationProperties: { restrictFreeTextRequestorEntry: "true" },
    });

    fireEvent.change(screen.getByLabelText("Requester Name"), {
      target: { value: "Jane Doe" },
    });

    await waitFor(() =>
      expect(screen.getByText('+ Add new requester "Jane Doe"')).toBeDisabled(),
    );
    expect(
      screen.getByText(
        "Adding a new requester has been disabled by your administrator.",
      ),
    ).toBeInTheDocument();
  });

  it("renders editable Provider First Name/Last Name/Phone fields", () => {
    renderSection({ workflowType: "clinical" });

    expect(screen.getByLabelText("First Name")).not.toBeDisabled();
    expect(screen.getByLabelText("Last Name")).not.toBeDisabled();
    expect(screen.getByLabelText("Phone")).not.toBeDisabled();
  });

  // Same class of bug as the earlier Requestor fix: the hydration effect
  // must not react to providerFirstName/providerLastName alone, or typing
  // into the (now editable) name fields would lock them after one keystroke.
  it("typing into Provider First Name does not lock the field after one keystroke", () => {
    render(
      <StatefulSection
        workflowType="clinical"
        initialOrderData={{ sampleOrderItems: {} }}
      />,
    );

    fireEvent.change(screen.getByLabelText("First Name"), {
      target: { value: "J" },
    });

    expect(screen.getByLabelText("First Name")).not.toBeDisabled();

    fireEvent.change(screen.getByLabelText("First Name"), {
      target: { value: "Jane" },
    });

    expect(screen.getByLabelText("First Name")).toHaveValue("Jane");
    expect(screen.getByLabelText("First Name")).not.toBeDisabled();
  });

  // Admin-gated "+ Add new" affordances. All three must
  // stay VISIBLE when restricted (never silently hidden) but disabled, with
  // an explanatory message.
  describe("admin-gated add-new affordances", () => {
    it("disables '+ Add new organization' and shows a message when restrictFreeTextRefSiteEntry is true", async () => {
      getFromOpenElisServerMock.mockImplementation((url, callback) => {
        if (url.startsWith("/rest/organization/search")) {
          callback({ organizations: [] });
        }
      });

      renderSection({
        workflowType: "clinical",
        configurationProperties: { restrictFreeTextRefSiteEntry: "true" },
      });

      fireEvent.change(screen.getByLabelText(/Site Name/), {
        target: { value: "Brand New Clinic" },
      });

      await waitFor(() =>
        expect(
          screen.getByText('+ Add new organization "Brand New Clinic"'),
        ).toBeDisabled(),
      );
      expect(
        screen.getByText(
          "Adding a new organization has been disabled by your administrator.",
        ),
      ).toBeInTheDocument();
    });

    it("keeps '+ Add new organization' enabled when restrictFreeTextRefSiteEntry is false", async () => {
      getFromOpenElisServerMock.mockImplementation((url, callback) => {
        if (url.startsWith("/rest/organization/search")) {
          callback({ organizations: [] });
        }
      });

      renderSection({
        workflowType: "clinical",
        configurationProperties: { restrictFreeTextRefSiteEntry: "false" },
      });

      fireEvent.change(screen.getByLabelText(/Site Name/), {
        target: { value: "Brand New Clinic" },
      });

      await waitFor(() =>
        expect(
          screen.getByText('+ Add new organization "Brand New Clinic"'),
        ).not.toBeDisabled(),
      );
    });

    it("disables '+ Add new provider' and shows a message when restrictFreeTextProviderEntry is true", async () => {
      getFromOpenElisServerMock.mockImplementation((url, callback) => {
        if (url.startsWith("/rest/provider/search")) {
          callback({ providers: [] });
        }
      });

      renderSection({
        workflowType: "clinical",
        configurationProperties: { restrictFreeTextProviderEntry: "true" },
      });

      fireEvent.change(screen.getByLabelText("Provider Name"), {
        target: { value: "Jane Doe" },
      });

      await waitFor(() =>
        expect(
          screen.getByText('+ Add new provider "Jane Doe"'),
        ).toBeDisabled(),
      );
      expect(
        screen.getByText(
          "Adding a new provider has been disabled by your administrator.",
        ),
      ).toBeInTheDocument();
    });

    it("disables new-Requestor fields and shows a message when restrictFreeTextRequestorEntry is true, but does not affect an already-selected Requestor", () => {
      const { rerender } = render(
        <ConfigurationContext.Provider
          value={{
            configurationProperties: {
              restrictFreeTextRequestorEntry: "true",
            },
          }}
        >
          <IntlProvider locale="en" messages={messages}>
            <RequesterSection
              orderData={{ sampleOrderItems: {} }}
              setOrderData={vi.fn()}
              isReadOnly={false}
              workflowType="environmental"
            />
          </IntlProvider>
        </ConfigurationContext.Provider>,
      );

      expect(screen.getByLabelText("First Name")).toBeDisabled();
      expect(
        screen.getByText(
          "Adding a new requester has been disabled by your administrator. Search for an existing requester above.",
        ),
      ).toBeInTheDocument();

      // Now simulate an already-selected Requestor (e.g. loaded from an
      // existing order) — the restriction no longer applies since this isn't
      // "creating new" anymore. It's disabled instead by the
      // edit-lock (a loaded record starts read-only); "Edit details"
      // unlocks it, and unlocking must succeed despite the restriction flag,
      // since that flag only ever governs free-text creation of new records.
      rerender(
        <ConfigurationContext.Provider
          value={{
            configurationProperties: {
              restrictFreeTextRequestorEntry: "true",
            },
          }}
        >
          <IntlProvider locale="en" messages={messages}>
            <RequesterSection
              orderData={{
                sampleOrderItems: {
                  requestorPersonId: "77",
                  requestorFirstName: "Jane",
                  requestorLastName: "Doe",
                },
              }}
              setOrderData={vi.fn()}
              isReadOnly={false}
              workflowType="environmental"
            />
          </IntlProvider>
        </ConfigurationContext.Provider>,
      );

      expect(screen.getByLabelText("First Name")).toBeDisabled();

      fireEvent.click(screen.getByText("Edit details"));

      expect(screen.getByLabelText("First Name")).not.toBeDisabled();
    });

    it("keeps new-Requestor fields enabled when restrictFreeTextRequestorEntry is false", () => {
      renderSection({
        workflowType: "environmental",
        configurationProperties: { restrictFreeTextRequestorEntry: "false" },
      });

      expect(screen.getByLabelText("First Name")).not.toBeDisabled();
    });

    it("disables new-Organization contact fields and shows a message when restrictFreeTextRefSiteEntry is true, but does not affect an already-selected organization", async () => {
      getFromOpenElisServerMock.mockImplementation((url, callback) => {
        if (url.startsWith("/rest/organization/5")) {
          callback({
            id: "5",
            organizationName: "Existing Clinic",
          });
        }
      });

      const { rerender } = render(
        <ConfigurationContext.Provider
          value={{
            configurationProperties: { restrictFreeTextRefSiteEntry: "true" },
          }}
        >
          <IntlProvider locale="en" messages={messages}>
            <RequesterSection
              orderData={{ sampleOrderItems: {} }}
              setOrderData={vi.fn()}
              isReadOnly={false}
              workflowType="clinical"
            />
          </IntlProvider>
        </ConfigurationContext.Provider>,
      );

      expect(screen.getByLabelText("Organization Phone")).toBeDisabled();
      expect(
        screen.getByText(
          "Entering contact info for a new organization has been disabled by your administrator. Search for an existing organization above.",
        ),
      ).toBeInTheDocument();

      // Simulate an already-selected organization (e.g. loaded from an
      // existing order) — the restriction no longer applies (not "creating
      // new"), but the edit-lock now disables it instead
      // until "Edit details" is clicked; unlocking must succeed despite the
      // restriction flag, since it only ever governs new-record creation.
      rerender(
        <ConfigurationContext.Provider
          value={{
            configurationProperties: { restrictFreeTextRefSiteEntry: "true" },
          }}
        >
          <IntlProvider locale="en" messages={messages}>
            <RequesterSection
              orderData={{
                sampleOrderItems: {
                  referringSiteId: "5",
                  referringSiteName: "Existing Clinic",
                },
              }}
              setOrderData={vi.fn()}
              isReadOnly={false}
              workflowType="clinical"
            />
          </IntlProvider>
        </ConfigurationContext.Provider>,
      );

      await waitFor(() =>
        expect(screen.getByLabelText("Organization Phone")).toBeDisabled(),
      );

      fireEvent.click(screen.getByText("Edit details"));

      expect(screen.getByLabelText("Organization Phone")).not.toBeDisabled();
    });

    it("keeps new-Organization contact fields enabled when restrictFreeTextRefSiteEntry is false", () => {
      renderSection({
        workflowType: "clinical",
        configurationProperties: { restrictFreeTextRefSiteEntry: "false" },
      });

      expect(screen.getByLabelText("Organization Phone")).not.toBeDisabled();
    });

    it("disables new-Provider contact fields and shows a message when restrictFreeTextProviderEntry is true, but does not affect an already-selected provider", () => {
      const { rerender } = render(
        <ConfigurationContext.Provider
          value={{
            configurationProperties: {
              restrictFreeTextProviderEntry: "true",
            },
          }}
        >
          <IntlProvider locale="en" messages={messages}>
            <RequesterSection
              orderData={{ sampleOrderItems: {} }}
              setOrderData={vi.fn()}
              isReadOnly={false}
              workflowType="clinical"
            />
          </IntlProvider>
        </ConfigurationContext.Provider>,
      );

      expect(screen.getByLabelText("Provider Email")).toBeDisabled();
      expect(
        screen.getByText(
          "Entering contact info for a new provider has been disabled by your administrator. Search for an existing provider above.",
        ),
      ).toBeInTheDocument();

      // Simulate an already-selected provider (e.g. loaded from an existing
      // order) — the restriction no longer applies (not "creating new"),
      // but the edit-lock now disables it instead until
      // "Edit details" is clicked; unlocking must succeed despite the
      // restriction flag, since it only ever governs new-record creation.
      rerender(
        <ConfigurationContext.Provider
          value={{
            configurationProperties: {
              restrictFreeTextProviderEntry: "true",
            },
          }}
        >
          <IntlProvider locale="en" messages={messages}>
            <RequesterSection
              orderData={{
                sampleOrderItems: {
                  providerPersonId: "12",
                  providerFirstName: "Jane",
                  providerLastName: "Doe",
                },
              }}
              setOrderData={vi.fn()}
              isReadOnly={false}
              workflowType="clinical"
            />
          </IntlProvider>
        </ConfigurationContext.Provider>,
      );

      expect(screen.getByLabelText("Provider Email")).toBeDisabled();

      fireEvent.click(screen.getByText("Edit details"));

      expect(screen.getByLabelText("Provider Email")).not.toBeDisabled();
    });

    it("keeps new-Provider contact fields enabled when restrictFreeTextProviderEntry is false", () => {
      renderSection({
        workflowType: "clinical",
        configurationProperties: { restrictFreeTextProviderEntry: "false" },
      });

      expect(screen.getByLabelText("Provider Email")).not.toBeDisabled();
    });
  });

  // Edit-lock. A record pulled in from search starts
  // read-only; "Edit details" unlocks it in place. A brand-new record
  // (via "+ Add new X") starts editable immediately, since there's no
  // prior saved state to protect.
  describe("edit-lock behavior", () => {
    it("locks Organization contact fields after selecting a search result, and unlocks via Edit details", async () => {
      getFromOpenElisServerMock.mockImplementation((url, callback) => {
        if (url.startsWith("/rest/organization/search")) {
          callback({
            organizations: [
              { id: "5", organizationName: "Existing Clinic", city: "Kigali" },
            ],
          });
        }
      });

      renderSection({ workflowType: "clinical" });

      fireEvent.change(screen.getByLabelText(/Site Name/), {
        target: { value: "Existing" },
      });

      await waitFor(() => screen.getByText("Select"));
      fireEvent.click(screen.getByText("Select"));

      expect(screen.getByLabelText("Organization Phone")).toBeDisabled();

      fireEvent.click(screen.getByText("Edit details"));

      expect(screen.getByLabelText("Organization Phone")).not.toBeDisabled();
    });

    it("leaves a brand-new organization's contact fields editable immediately, with no Edit details link", async () => {
      getFromOpenElisServerMock.mockImplementation((url, callback) => {
        if (url.startsWith("/rest/organization/search")) {
          callback({ organizations: [] });
        }
      });

      renderSection({ workflowType: "clinical" });

      fireEvent.change(screen.getByLabelText(/Site Name/), {
        target: { value: "Brand New Clinic" },
      });

      await waitFor(() =>
        expect(
          screen.getByText('+ Add new organization "Brand New Clinic"'),
        ).toBeInTheDocument(),
      );
      fireEvent.click(
        screen.getByText('+ Add new organization "Brand New Clinic"'),
      );

      expect(screen.getByLabelText("Organization Phone")).not.toBeDisabled();
      expect(screen.queryByText("Edit details")).not.toBeInTheDocument();
    });

    it("locks Provider contact fields after selecting a search result, and unlocks via Edit details", async () => {
      getFromOpenElisServerMock.mockImplementation((url, callback) => {
        if (url.startsWith("/rest/provider/search")) {
          callback({
            providers: [
              {
                id: "9",
                personId: "9",
                firstName: "Jane",
                lastName: "Doe",
                phone: "555-0000",
              },
            ],
          });
        }
      });

      renderSection({ workflowType: "clinical" });

      fireEvent.change(screen.getByLabelText("Provider Name"), {
        target: { value: "Jane" },
      });

      await waitFor(() => screen.getByText("Select"));
      fireEvent.click(screen.getByText("Select"));

      expect(screen.getByLabelText("Provider Email")).toBeDisabled();

      fireEvent.click(screen.getByText("Edit details"));

      expect(screen.getByLabelText("Provider Email")).not.toBeDisabled();
    });

    it("leaves a brand-new provider's contact fields editable immediately, with no Edit details link", async () => {
      getFromOpenElisServerMock.mockImplementation((url, callback) => {
        if (url.startsWith("/rest/provider/search")) {
          callback({ providers: [] });
        }
      });

      renderSection({ workflowType: "clinical" });

      fireEvent.change(screen.getByLabelText("Provider Name"), {
        target: { value: "Jane Doe" },
      });

      await waitFor(() =>
        expect(
          screen.getByText('+ Add new provider "Jane Doe"'),
        ).toBeInTheDocument(),
      );
      fireEvent.click(screen.getByText('+ Add new provider "Jane Doe"'));

      await waitFor(() =>
        expect(screen.getByLabelText("Title")).toBeInTheDocument(),
      );
      expect(screen.getByLabelText("Provider Email")).not.toBeDisabled();
      expect(screen.queryByText("Edit details")).not.toBeInTheDocument();
    });

    it("locks Requestor fields after selecting a search result, and unlocks via Edit details", async () => {
      getFromOpenElisServerMock.mockImplementation((url, callback) => {
        if (url.startsWith("/rest/requestor/search")) {
          callback({
            requestors: [
              {
                id: "77",
                personId: "77",
                firstName: "Jane",
                lastName: "Doe",
                phone: "555-0000",
              },
            ],
          });
        }
      });

      renderSection({ workflowType: "environmental" });

      fireEvent.change(screen.getByLabelText("Requester Name"), {
        target: { value: "Jane" },
      });

      await waitFor(() => screen.getByText("Select"));
      fireEvent.click(screen.getByText("Select"));

      expect(screen.getByLabelText("First Name")).toBeDisabled();

      fireEvent.click(screen.getByText("Edit details"));

      expect(screen.getByLabelText("First Name")).not.toBeDisabled();
    });

    it("leaves the Clear affordance available while locked, resetting the lock on clear", async () => {
      getFromOpenElisServerMock.mockImplementation((url, callback) => {
        if (url.startsWith("/rest/requestor/search")) {
          callback({
            requestors: [
              { id: "77", personId: "77", firstName: "Jane", lastName: "Doe" },
            ],
          });
        }
      });

      renderSection({ workflowType: "environmental" });

      fireEvent.change(screen.getByLabelText("Requester Name"), {
        target: { value: "Jane" },
      });

      await waitFor(() => screen.getByText("Select"));
      fireEvent.click(screen.getByText("Select"));

      expect(screen.getByLabelText("First Name")).toBeDisabled();

      const clearLinks = screen.getAllByText("Clear");
      fireEvent.click(clearLinks[clearLinks.length - 1]);

      // Back to the pristine "no selection" state — fields are the
      // always-editable "new Requestor" inputs again, not locked.
      expect(screen.getByLabelText("First Name")).not.toBeDisabled();
      expect(screen.queryByText("Edit details")).not.toBeInTheDocument();
    });

    // Bug (2026-07-07): handleClearProvider reset providerSearch to
    // { lastName, firstName, phone } — but providerSearch's actual shape
    // (declared via useState({ name: "", phone: "" })) uses `name`, not
    // firstName/lastName. Clicking "Clear" on a selected provider left
    // providerSearch.name as undefined, and the very next render crashed on
    // `providerSearch.name.trim()` in the "+ Add new provider" gate below —
    // "clearing data points breaks the page".
    it("clears a selected Provider without crashing, and re-shows the search inputs", async () => {
      getFromOpenElisServerMock.mockImplementation((url, callback) => {
        if (url.startsWith("/rest/provider/search")) {
          callback({
            providers: [
              {
                id: "9",
                personId: "9",
                firstName: "Jane",
                lastName: "Doe",
                phone: "555-0000",
              },
            ],
          });
        }
      });

      renderSection({ workflowType: "clinical" });

      fireEvent.change(screen.getByLabelText("Provider Name"), {
        target: { value: "Jane" },
      });

      await waitFor(() => screen.getByText("Select"));
      fireEvent.click(screen.getByText("Select"));

      const clearLinks = screen.getAllByText("Clear");
      fireEvent.click(clearLinks[clearLinks.length - 1]);

      expect(screen.getByLabelText("Provider Name")).toHaveValue("");
      expect(screen.getByLabelText("Provider Name")).not.toBeDisabled();
      expect(screen.queryByText("Edit details")).not.toBeInTheDocument();
    });

    it("loads the selected facility departments and stores the selected unit", async () => {
      getFromOpenElisServerMock.mockImplementation((url, callback) => {
        if (url === "/rest/organization/10/summary") {
          callback({
            id: "10",
            organizationName: "Central Hospital",
            shortName: "CENTRAL",
          });
        }
        if (url === "/rest/departments-for-site?refferingSiteId=10") {
          callback([
            { id: "27", value: "Intensive Care Unit" },
            { id: "28", value: "Medical Ward" },
          ]);
        }
      });
      const getLatestOrderData = renderControlledRequester({
        sampleOrderItems: {
          referringSiteId: "10",
          referringSiteDepartmentId: "27",
          referringSiteDepartmentName: "Intensive Care Unit",
        },
      });

      expect(await screen.findByText("Central Hospital")).toBeInTheDocument();
      const department = screen.getByLabelText("Department / Ward / Unit");
      await waitFor(() => expect(department).toBeEnabled());
      expect(department).toHaveValue("27");

      const user = userEvent.setup();
      await user.selectOptions(department, "28");

      expect(getLatestOrderData().sampleOrderItems).toEqual(
        expect.objectContaining({
          referringSiteDepartmentId: "28",
          referringSiteDepartmentName: "Medical Ward",
        }),
      );
    });

    it("says an address typed for a picked site is used for this order only (OGC-1506 FR-B8)", async () => {
      getFromOpenElisServerMock.mockImplementation((url, callback) => {
        if (url === "/rest/organization/10/summary") {
          callback({
            id: "10",
            organizationName: "Central Hospital",
            email: "site@example.org",
          });
        }
        if (url.startsWith("/rest/departments-for-site")) {
          callback([]);
        }
      });
      renderControlledRequester({
        sampleOrderItems: {
          referringSiteId: "10",
          referringSiteEmail: "site@example.org",
        },
      });

      expect(await screen.findByText("Central Hospital")).toBeInTheDocument();
      expect(
        screen.queryByText(
          "Used for this order only. Change the facility's addresses in Locations & Organizations.",
        ),
      ).not.toBeInTheDocument();

      fireEvent.click(screen.getByText("Edit details"));
      const user = userEvent.setup();
      const email = screen.getByLabelText("Organization Email");
      await user.clear(email);
      await user.type(email, "order.only@example.org");
      expect(
        within(email.closest(".cds--form-item")).getByText(
          "Used for this order only. Change the facility's addresses in Locations & Organizations.",
        ),
      ).toBeInTheDocument();
      expect(
        screen.getAllByText(
          "Used for this order only. Change the facility's addresses in Locations & Organizations.",
        ),
      ).toHaveLength(1);

      await user.clear(email);
      expect(
        screen.queryByText(
          "Used for this order only. Change the facility's addresses in Locations & Organizations.",
        ),
      ).not.toBeInTheDocument();
    });

    it("takes no more of a site's phone, fax or email than the site can keep", async () => {
      getFromOpenElisServerMock.mockImplementation((url, callback) => {
        if (url === "/rest/organization/10/summary") {
          callback({ id: "10", organizationName: "Central Hospital" });
        }
        if (url.startsWith("/rest/departments-for-site")) {
          callback([]);
        }
      });
      renderControlledRequester({
        sampleOrderItems: { referringSiteId: "10" },
      });

      expect(await screen.findByText("Central Hospital")).toBeInTheDocument();
      fireEvent.click(screen.getByText("Edit details"));
      const user = userEvent.setup();
      const phone = screen.getByLabelText("Organization Phone");
      await user.type(phone, "+256 (0) 700 000 000 x12");
      expect(phone).toHaveValue("+256 (0) 700 000 000");
      expect(screen.getByLabelText("Organization Email")).toHaveAttribute(
        "maxlength",
        "255",
      );
    });

    it("says so at once for an order read again with its own site address", async () => {
      getFromOpenElisServerMock.mockImplementation((url, callback) => {
        if (url === "/rest/organization/10/summary") {
          callback({
            id: "10",
            organizationName: "Central Hospital",
            email: "site@example.org",
          });
        }
        if (url.startsWith("/rest/departments-for-site")) {
          callback([]);
        }
      });
      renderControlledRequester({
        sampleOrderItems: {
          referringSiteId: "10",
          referringSiteEmail: "order.only@example.org",
        },
      });

      expect(
        await screen.findByText(
          "Used for this order only. Change the facility's addresses in Locations & Organizations.",
        ),
      ).toBeInTheDocument();
    });

    it("shows a site added on the order as that site once a save created it, and says when its address is edited for the order", async () => {
      const note =
        "Used for this order only. Change the facility's addresses in Locations & Organizations.";
      getFromOpenElisServerMock.mockImplementation((url, callback) => {
        if (url.startsWith("/rest/organization/search")) {
          callback({ organizations: [] });
        }
        if (url === "/rest/organization/77/summary") {
          callback({
            id: "77",
            organizationName: "Brand New Clinic",
            email: "new@example.org",
          });
        }
        if (url.startsWith("/rest/departments-for-site")) {
          callback([]);
        }
      });
      let setOrderDataFromSave;
      function OrderOnTheStep() {
        const [orderData, setOrderData] = useState({ sampleOrderItems: {} });
        setOrderDataFromSave = setOrderData;
        return (
          <RequesterSection
            orderData={orderData}
            setOrderData={setOrderData}
            isReadOnly={false}
            workflowType="clinical"
          />
        );
      }
      render(
        <ConfigurationContext.Provider value={{ configurationProperties: {} }}>
          <IntlProvider locale="en" messages={messages}>
            <OrderOnTheStep />
          </IntlProvider>
        </ConfigurationContext.Provider>,
      );
      fireEvent.change(screen.getByLabelText(/Site Name/), {
        target: { value: "Brand New Clinic" },
      });
      await waitFor(() =>
        screen.getByText('+ Add new organization "Brand New Clinic"'),
      );
      fireEvent.click(
        screen.getByText('+ Add new organization "Brand New Clinic"'),
      );
      const user = userEvent.setup();
      await user.type(
        screen.getByLabelText("Organization Email"),
        "new@example.org",
      );

      act(() =>
        setOrderDataFromSave((prev) => ({
          ...prev,
          sampleOrderItems: withSavedSite(prev.sampleOrderItems, {
            referringSiteId: "77",
            referringSiteName: "Brand New Clinic",
          }),
        })),
      );

      expect(await screen.findByText("Edit details")).toBeInTheDocument();
      expect(screen.queryByText(note)).not.toBeInTheDocument();
      fireEvent.click(screen.getByText("Edit details"));
      const email = screen.getByLabelText("Organization Email");
      await user.clear(email);
      await user.type(email, "edited@example.org");
      expect(
        within(email.closest(".cds--form-item")).getByText(note),
      ).toBeInTheDocument();
    });

    it("shows a site read again from the order with its city and type, as when it was picked", async () => {
      getFromOpenElisServerMock.mockImplementation((url, callback) => {
        if (url === "/rest/organization/12/summary") {
          callback({
            id: "12",
            organizationName: "CAMES MAN",
            city: "Wewak",
            organizationType: "referring clinic",
          });
        }
        if (url === "/rest/departments-for-site?refferingSiteId=12") {
          callback([]);
        }
      });
      renderSection({
        workflowType: "clinical",
        orderData: { sampleOrderItems: { referringSiteId: "12" } },
      });

      expect(await screen.findByText("CAMES MAN")).toBeInTheDocument();
      expect(
        screen.getByText("Location: Wewak · Type: referring clinic"),
      ).toBeInTheDocument();
    });

    it("keeps the department control disabled without a facility or subunit", async () => {
      const emptyFacility = renderSection({ workflowType: "clinical" });

      expect(screen.getByLabelText("Department / Ward / Unit")).toBeDisabled();
      expect(screen.getByText("Select facility first...")).toBeInTheDocument();
      emptyFacility.unmount();

      getFromOpenElisServerMock.mockImplementation((url, callback) => {
        if (url === "/rest/organization/11/summary") {
          callback({ id: "11", organizationName: "Clinic" });
        }
        if (url === "/rest/departments-for-site?refferingSiteId=11") {
          callback([]);
        }
      });
      renderSection({
        workflowType: "clinical",
        orderData: { sampleOrderItems: { referringSiteId: "11" } },
      });

      expect(await screen.findByText("Clinic")).toBeInTheDocument();
      expect(screen.getByText("No subunits available")).toBeInTheDocument();
      expect(screen.getByLabelText("Department / Ward / Unit")).toBeDisabled();
    });
  });

  // The selected-provider card is rebuilt from the order data rather than from
  // the search result, so a title that is not carried through the order data is
  // silently dropped the moment the card re-renders (OGC-1223).
  describe("the selected provider's title", () => {
    it("shows the title on the card of a provider restored from the order", () => {
      renderSection({
        workflowType: "clinical",
        orderData: {
          sampleOrderItems: {
            providerPersonId: "37",
            providerFirstName: "Jim",
            providerLastName: "Jam",
            providerTitleAbbreviation: "Prof",
          },
        },
      });

      expect(screen.getByText("Prof Jim Jam")).toBeInTheDocument();
    });

    it("falls back to the raw code when no abbreviation was resolved", () => {
      renderSection({
        workflowType: "clinical",
        orderData: {
          sampleOrderItems: {
            providerPersonId: "37",
            providerFirstName: "Jim",
            providerLastName: "Jam",
            providerTitleCode: "HEO",
          },
        },
      });

      expect(screen.getByText("HEO Jim Jam")).toBeInTheDocument();
    });

    // The provider id and the person id differ, so after a search the card is
    // rebuilt from the order data rather than from the result that was clicked.
    // That is where the title went missing.
    it("keeps the title on the card after picking a provider from the search", async () => {
      getFromOpenElisServerMock.mockImplementation((url, callback) => {
        if (url.startsWith("/rest/provider/search")) {
          callback({
            providers: [
              {
                id: "10",
                personId: "37",
                firstName: "John",
                lastName: "Probewalker",
                titleCode: "Prof",
                titleAbbreviation: "Prof",
                name: "Probewalker, Prof John",
                displayName: "Prof John Probewalker",
                phone: "777",
              },
            ],
          });
        }
      });

      renderControlledRequester({ sampleOrderItems: {} });

      fireEvent.change(screen.getByLabelText("Provider Name"), {
        target: { value: "Probewalker" },
      });
      await waitFor(() => screen.getByText("Select"));
      fireEvent.click(screen.getByText("Select"));

      expect(await screen.findByText("Prof John Probewalker")).toBeVisible();
    });

    it("renders an untitled provider without a leading separator", () => {
      renderSection({
        workflowType: "clinical",
        orderData: {
          sampleOrderItems: {
            providerPersonId: "38",
            providerFirstName: "Optimus",
            providerLastName: "Prime",
          },
        },
      });

      expect(screen.getByText("Optimus Prime")).toBeInTheDocument();
    });
  });

  describe("selecting a site or provider (OGC-1266)", () => {
    beforeEach(() => {
      getFromOpenElisServerMock.mockReset();
      getFromOpenElisServerMock.mockImplementation((url, cb) => {
        if (url.startsWith("/rest/organization/search")) {
          cb({
            organizations: [
              { id: "3", organizationName: "REPRO Clinic", shortName: "RC" },
            ],
          });
        } else if (url.startsWith("/rest/provider/search")) {
          cb({
            providers: [
              {
                id: "13",
                personId: "44",
                name: "Doctor, Mary",
                firstName: "Mary",
                lastName: "Doctor",
                phone: "",
              },
            ],
          });
        } else {
          cb([]);
        }
      });
    });

    it("shows the chosen site's full name in Site Name, not the typed text", async () => {
      renderControlledRequester({ sampleOrderItems: {} });
      const user = userEvent.setup();

      await user.type(screen.getByLabelText(/Site Name/), "REP");
      const row = await screen.findByRole("row", { name: /REPRO Clinic/ });
      await user.click(within(row).getByRole("button", { name: "Select" }));

      expect(screen.getByLabelText(/Site Name/)).toHaveValue("REPRO Clinic");
      expect(screen.getByLabelText(/Site Name/)).toBeDisabled();
    });

    it("shows the chosen provider's name in Provider Name, not the typed text", async () => {
      renderControlledRequester({ sampleOrderItems: {} });
      const user = userEvent.setup();

      await user.type(screen.getByLabelText(/Provider Name/), "Mar");
      const row = await screen.findByRole("row", { name: /Doctor, Mary/ });
      await user.click(within(row).getByRole("button", { name: "Select" }));

      expect(screen.getByLabelText(/Provider Name/)).toHaveValue(
        "Doctor, Mary",
      );
      expect(screen.getByLabelText(/Provider Name/)).toBeDisabled();
    });
  });

  describe("OGC-1424 fax setting, possible matches and provider title", () => {
    const providerSearchMock = (providers) => (url, callback) => {
      if (url.startsWith("/rest/provider/search")) {
        callback({ providers });
      }
      if (url.startsWith("/rest/dictionary/categories/providerTitle")) {
        callback([
          { code: "Dr", label: "Doctor" },
          { code: "HEO", label: "Health Extension Officer" },
        ]);
      }
    };

    const typeProvider = async (name) => {
      fireEvent.change(screen.getByLabelText("Provider Name"), {
        target: { value: name },
      });
      await waitFor(() =>
        expect(
          screen.getByText(`+ Add new provider "${name}"`),
        ).toBeInTheDocument(),
      );
    };

    it("hides every fax field unless showFaxFields is on, keeping a saved fax on the order", () => {
      const setOrderData = vi.fn();
      renderSection({
        workflowType: "clinical",
        setOrderData,
        orderData: { sampleOrderItems: { providerFax: "675-321-0000" } },
      });

      expect(screen.queryByLabelText("Provider Fax")).toBeNull();
      expect(screen.queryByLabelText("Organization Fax")).toBeNull();
      expect(screen.getByLabelText("Provider Email")).toBeInTheDocument();
      expect(setOrderData).not.toHaveBeenCalledWith(
        expect.objectContaining({ providerFax: "" }),
      );
    });

    it("lists possible matches before adding a provider, and Use this one selects the existing provider", async () => {
      getFromOpenElisServerMock.mockImplementation(
        providerSearchMock([
          {
            id: "41",
            personId: "141",
            firstName: "Agnes",
            lastName: "Tau",
            titleAbbreviation: "Dr",
          },
        ]),
      );
      possibleMatchesMock.mockReturnValue({
        matches: [
          {
            id: "41",
            kind: "provider",
            firstName: "Agnes",
            lastName: "Tau",
            title: "Dr",
            matchedOn: ["name"],
          },
        ],
      });
      getFromOpenElisServerMock.mockImplementationOnce(providerSearchMock([]));
      const setOrderData = vi.fn();
      renderSection({ workflowType: "clinical", setOrderData });

      await typeProvider("Agnis Tau");
      fireEvent.click(screen.getByText('+ Add new provider "Agnis Tau"'));

      const dialog = await screen.findByTestId("possible-match-41");
      expect(within(dialog).getByText("Dr Agnes Tau")).toBeInTheDocument();
      expect(within(dialog).getByText("Matched on: name")).toBeInTheDocument();
      expect(possibleMatchesMock).toHaveBeenCalledWith(
        "/rest/possible-matches/provider?firstName=Agnis&lastName=Tau",
      );

      fireEvent.click(screen.getByTestId("possible-match-use-41"));

      await waitFor(() =>
        expect(lastOrderUpdate(setOrderData).providerId).toBe("41"),
      );
      expect(lastOrderUpdate(setOrderData).providerPersonId).toBe("141");
      expect(postFullMock).not.toHaveBeenCalled();
    });

    it("Create new anyway asks for confirmation, records the choice, then adds the provider", async () => {
      getFromOpenElisServerMock.mockImplementation(providerSearchMock([]));
      possibleMatchesMock.mockReturnValue({
        matches: [
          {
            id: "41",
            kind: "provider",
            firstName: "Agnes",
            lastName: "Tau",
            matchedOn: ["name"],
          },
        ],
      });
      postFullMock.mockImplementation((url, body, callback) =>
        callback({ ok: true, status: 201, json: () => Promise.resolve({}) }),
      );
      const setOrderData = vi.fn();
      renderSection({ workflowType: "clinical", setOrderData });

      await typeProvider("Agnis Tau");
      fireEvent.click(screen.getByText('+ Add new provider "Agnis Tau"'));
      await screen.findByTestId("possible-match-41");

      fireEvent.click(screen.getByText("Create new anyway"));
      expect(
        screen.getByText(
          "Create a new record even though 1 similar records exist?",
        ),
      ).toBeInTheDocument();
      expect(postFullMock).not.toHaveBeenCalled();

      fireEvent.click(screen.getByText("Create new record"));

      await waitFor(() =>
        expect(lastOrderUpdate(setOrderData).providerLastName).toBe("Tau"),
      );
      const [url, body] = postFullMock.mock.calls[0];
      expect(url).toBe("/rest/possible-matches/provider/override");
      expect(JSON.parse(body)).toEqual({
        entered: { firstName: "Agnis", lastName: "Tau" },
        matches: [{ id: "41", matchedOn: ["name"] }],
      });
    });

    it("adds nothing when the choice could not be recorded, and says so", async () => {
      getFromOpenElisServerMock.mockImplementation(providerSearchMock([]));
      possibleMatchesMock.mockReturnValue({
        matches: [
          {
            id: "41",
            kind: "provider",
            firstName: "Agnes",
            lastName: "Tau",
            matchedOn: ["name"],
          },
        ],
      });
      postFullMock.mockImplementation((url, body, callback) =>
        callback({
          ok: false,
          status: 500,
          json: () => Promise.resolve({ message: "boom" }),
        }),
      );
      const setOrderData = vi.fn();
      renderSection({ workflowType: "clinical", setOrderData });

      await typeProvider("Agnis Tau");
      fireEvent.click(screen.getByText('+ Add new provider "Agnis Tau"'));
      await screen.findByTestId("possible-match-41");
      fireEvent.click(screen.getByText("Create new anyway"));
      fireEvent.click(screen.getByText("Create new record"));

      expect(
        await screen.findByText(
          "Your choice could not be recorded, so nothing was created. Try again.",
        ),
      ).toBeInTheDocument();
      expect(
        setOrderData.mock.calls.some(
          ([updater]) =>
            typeof updater === "function" &&
            updater({ sampleOrderItems: {} }).sampleOrderItems
              .providerLastName === "Tau",
        ),
      ).toBe(false);
    });

    it("when the check cannot run it says so and still lets the user add the facility", async () => {
      getFromOpenElisServerMock.mockImplementation((url, callback) => {
        if (url.startsWith("/rest/organization/search")) {
          callback({ organizations: [] });
        }
      });
      possibleMatchesMock.mockReturnValue(undefined);
      const setOrderData = vi.fn();
      renderSection({ workflowType: "clinical", setOrderData });

      fireEvent.change(screen.getByLabelText(/Site Name/), {
        target: { value: "Tokarara Health Center" },
      });
      await waitFor(() =>
        screen.getByText('+ Add new organization "Tokarara Health Center"'),
      );
      fireEvent.click(
        screen.getByText('+ Add new organization "Tokarara Health Center"'),
      );

      expect(
        await screen.findByText(
          "Similar records could not be checked. You can still create the new record.",
        ),
      ).toBeInTheDocument();
      fireEvent.click(screen.getByText("Create new anyway"));

      await waitFor(() =>
        expect(lastOrderUpdate(setOrderData).newRequesterName).toBe(
          "Tokarara Health Center",
        ),
      );
      expect(postFullMock).not.toHaveBeenCalled();
    });

    it("a new provider takes a title from the provider title list", async () => {
      getFromOpenElisServerMock.mockImplementation(providerSearchMock([]));
      const setOrderData = vi.fn();
      renderSection({ workflowType: "clinical", setOrderData });

      await typeProvider("Jane Doe");
      fireEvent.click(screen.getByText('+ Add new provider "Jane Doe"'));

      const title = await screen.findByLabelText("Title");
      expect(within(title).getByText("Health Extension Officer")).toBeTruthy();
      fireEvent.change(title, { target: { value: "HEO" } });

      expect(lastOrderUpdate(setOrderData).providerTitleCode).toBe("HEO");
    });

    it("an inactive facility is listed as a possible match but cannot be used", async () => {
      getFromOpenElisServerMock.mockImplementation((url, callback) => {
        if (url.startsWith("/rest/organization/search")) {
          callback({ organizations: [] });
        }
      });
      possibleMatchesMock.mockReturnValue({
        matches: [
          {
            id: "70",
            kind: "facility",
            name: "Tokarara Health Centre",
            active: false,
            matchedOn: ["name"],
          },
        ],
      });
      renderSection({ workflowType: "clinical" });

      fireEvent.change(screen.getByLabelText(/Site Name/), {
        target: { value: "Tokarara Health Center" },
      });
      await waitFor(() =>
        screen.getByText('+ Add new organization "Tokarara Health Center"'),
      );
      fireEvent.click(
        screen.getByText('+ Add new organization "Tokarara Health Center"'),
      );

      const row = await screen.findByTestId("possible-match-70");
      expect(within(row).getByText("Inactive")).toBeInTheDocument();
      expect(screen.getByTestId("possible-match-use-70")).toBeDisabled();
    });
  });
});

// OGC-1657 — Required By was a native date input, shown and read in the
// browser's format rather than the site's.
describe("RequesterSection — Required By follows the site date format (OGC-1657)", () => {
  const dayFirst = { DEFAULT_DATE_LOCALE: "fr-FR" };
  const field = () => document.getElementById("requiredBy");

  beforeEach(() => {
    getFromOpenElisServerMock.mockReset();
  });

  test.each([
    ["fr-FR", "dd/mm/yyyy", "30/11/2099"],
    ["en-US", "mm/dd/yyyy", "11/30/2099"],
  ])(
    "%s: the saved date and the placeholder follow the site",
    (dateLocale, placeholder, shown) => {
      renderSection({
        orderData: { sampleOrderItems: { requiredBy: "2099-11-30" } },
        configurationProperties: { DEFAULT_DATE_LOCALE: dateLocale },
      });

      expect(field()).toHaveAttribute("placeholder", placeholder);
      expect(field().value).toBe(shown);
    },
  );

  test("a date typed day first is stored as that day", () => {
    const setOrderData = vi.fn();
    renderSection({ setOrderData, configurationProperties: dayFirst });

    fireEvent.input(field(), { target: { value: "05/03/2099" } });

    expect(lastOrderUpdate(setOrderData).requiredBy).toBe("2099-03-05");
  });

  test("a past date is refused with a message", () => {
    const setOrderData = vi.fn();
    renderSection({
      orderData: { sampleOrderItems: { requiredBy: "2099-11-30" } },
      setOrderData,
      configurationProperties: dayFirst,
    });

    fireEvent.input(field(), { target: { value: "05/03/2020" } });

    expect(
      screen.getByText("The date cannot be in the past."),
    ).toBeInTheDocument();
    expect(lastOrderUpdate(setOrderData).requiredBy).toBe("");
  });
});

// OGC-1239 A1: a new order starts from the remembered site and requester; an
// order opened from an electronic order carries its own.
describe("RequesterSection remembered site and requester", () => {
  const remembered = {
    referringSiteId: "7",
    referringSiteName: "Kasangati HC IV",
    providerFirstName: "Remembered",
    providerLastName: "Requester",
  };

  beforeEach(() => {
    window.localStorage.setItem(
      "openelis.order.rememberedRequester",
      JSON.stringify(remembered),
    );
    getFromOpenElisServerMock.mockReset();
  });

  afterEach(() => {
    window.localStorage.removeItem("openelis.order.rememberedRequester");
  });

  it("puts the remembered site and requester on a new order", () => {
    const setOrderData = vi.fn();
    renderSection({ setOrderData });

    expect(lastOrderUpdate(setOrderData)).toEqual(
      expect.objectContaining(remembered),
    );
  });

  it("leaves them off an order that carries its own", () => {
    const setOrderData = vi.fn();
    renderSection({
      setOrderData,
      restoreRemembered: false,
      orderData: {
        sampleOrderItems: {
          providerFirstName: "Grace",
          providerLastName: "Okello",
        },
      },
    });

    expect(setOrderData).not.toHaveBeenCalled();
  });

  it("puts the remembered requestor on a new environmental order and shows it", () => {
    window.localStorage.setItem(
      "openelis.order.rememberedRequester",
      JSON.stringify({
        referringSiteId: "12",
        referringSiteName: "Lake Water Board",
        requestorPersonId: "55",
        requestorFirstName: "Amina",
        requestorLastName: "Wanjiru",
        providerPersonId: "31",
        providerLastName: "Okello",
      }),
    );
    render(
      <ConfigurationContext.Provider value={{ configurationProperties: {} }}>
        <StatefulSection
          workflowType="environmental"
          initialOrderData={{ sampleOrderItems: {} }}
        />
      </ConfigurationContext.Provider>,
    );

    expect(screen.getByLabelText("First Name")).toHaveValue("Amina");
    expect(screen.getByLabelText("Last Name")).toHaveValue("Wanjiru");
    expect(screen.getByLabelText("First Name")).toBeDisabled();
  });

  it("puts no requestor on a new clinical order, whose form has none", () => {
    window.localStorage.setItem(
      "openelis.order.rememberedRequester",
      JSON.stringify({
        ...remembered,
        requestorPersonId: "55",
        requestorFirstName: "Amina",
      }),
    );
    const setOrderData = vi.fn();
    renderSection({ setOrderData });

    const restored = lastOrderUpdate(setOrderData);
    expect(restored).toEqual(expect.objectContaining(remembered));
    expect(restored.requestorPersonId).toBeUndefined();
    expect(restored.requestorFirstName).toBeUndefined();
  });

  it("puts no provider on a new vector order, whose form has none", () => {
    const setOrderData = vi.fn();
    renderSection({ workflowType: "vector", setOrderData });

    const restored = lastOrderUpdate(setOrderData);
    expect(restored.referringSiteId).toBe("7");
    expect(restored.providerFirstName).toBeUndefined();
    expect(restored.providerLastName).toBeUndefined();
  });

  it("leaves an order that already names its requestor as it is, site or not", () => {
    window.localStorage.setItem(
      "openelis.order.rememberedRequester",
      JSON.stringify({
        referringSiteId: "9000100",
        referringSiteName: "CAMES MAN",
        requestorPersonId: "928",
        requestorFirstName: "Rina",
        requestorLastName: "Walkroundfour",
      }),
    );
    const held = {
      sampleOrderItems: {
        requestorPersonId: "929",
        requestorFirstName: "Tomas",
        requestorLastName: "Walkvector",
      },
    };
    const setOrderData = vi.fn();
    renderSection({ workflowType: "vector", orderData: held, setOrderData });

    setOrderData.mock.calls.forEach(([update]) => {
      const next = typeof update === "function" ? update(held) : update;
      expect(next.sampleOrderItems).toEqual(held.sampleOrderItems);
      expect(next.rememberSiteAndRequester).toBeUndefined();
    });
  });

  it("leaves an order that already names its provider as it is, site or not", () => {
    const held = {
      sampleOrderItems: {
        providerPersonId: "31",
        providerFirstName: "Grace",
        providerLastName: "Okello",
      },
    };
    const setOrderData = vi.fn();
    renderSection({ orderData: held, setOrderData });

    setOrderData.mock.calls.forEach(([update]) => {
      const next = typeof update === "function" ? update(held) : update;
      expect(next.sampleOrderItems).toEqual(held.sampleOrderItems);
    });
  });

  it("remembers the requestor of an environmental order when Remember is ticked", () => {
    window.localStorage.removeItem("openelis.order.rememberedRequester");
    render(
      <ConfigurationContext.Provider value={{ configurationProperties: {} }}>
        <StatefulSection
          workflowType="environmental"
          initialOrderData={{
            sampleOrderItems: {
              referringSiteId: "12",
              requestorPersonId: "55",
              requestorFirstName: "Amina",
              requestorLastName: "Wanjiru",
            },
          }}
        />
      </ConfigurationContext.Provider>,
    );

    fireEvent.click(
      screen.getByLabelText(
        "Remember this site and requester for my next order",
      ),
    );

    expect(
      JSON.parse(
        window.localStorage.getItem("openelis.order.rememberedRequester"),
      ),
    ).toEqual({
      referringSiteId: "12",
      requestorPersonId: "55",
      requestorFirstName: "Amina",
      requestorLastName: "Wanjiru",
    });
  });

  it("keeps the remembered site and requester as they were when an existing order is opened", () => {
    function ExistingOrder() {
      const [orderData, setOrderData] = useState({
        sampleOrderItems: {
          providerFirstName: "Grace",
          providerLastName: "Okello",
          providerWorkPhone: "0772000111",
        },
      });
      return (
        <RequesterSection
          orderData={orderData}
          setOrderData={setOrderData}
          isReadOnly={false}
          workflowType="clinical"
          restoreRemembered={false}
        />
      );
    }

    render(
      <ConfigurationContext.Provider value={{ configurationProperties: {} }}>
        <IntlProvider locale="en" messages={messages}>
          <ExistingOrder />
        </IntlProvider>
      </ConfigurationContext.Provider>,
    );

    expect(
      JSON.parse(
        window.localStorage.getItem("openelis.order.rememberedRequester"),
      ),
    ).toEqual(remembered);
    expect(screen.queryByDisplayValue("Remembered")).not.toBeInTheDocument();
  });
});

// Enter Order mounts its sections again when the user comes back to it from
// another step of the same order, so what the order holds is shown from the
// order itself, not from what the section remembered while it was open.
describe("RequesterSection when Enter Order opens again on the same order", () => {
  beforeEach(() => {
    getFromOpenElisServerMock.mockReset();
  });

  it("shows the new organization the order will create", () => {
    renderSection({
      orderData: { sampleOrderItems: { newRequesterName: "Zebra Clinic" } },
    });

    expect(screen.getByRole("heading", { name: "Zebra Clinic" })).toBeVisible();
    expect(
      screen.getByText(
        "Will be created as a new organization when this order is saved.",
      ),
    ).toBeInTheDocument();
    expect(screen.getByLabelText(/Site Name/)).toHaveValue("Zebra Clinic");
  });

  it("names the selected site in the site box", async () => {
    getFromOpenElisServerMock.mockImplementation((url, callback) => {
      if (url === "/rest/organization/47/summary") {
        callback({ id: "47", organizationName: "Walk Health Centre" });
      }
    });
    renderSection({
      orderData: {
        sampleOrderItems: {
          referringSiteId: "47",
          referringSiteName: "Walk Health Centre",
        },
      },
    });

    await waitFor(() =>
      expect(screen.getByLabelText(/Site Name/)).toHaveValue(
        "Walk Health Centre",
      ),
    );
    expect(screen.getByLabelText(/Site Name/)).toBeDisabled();
  });
});
