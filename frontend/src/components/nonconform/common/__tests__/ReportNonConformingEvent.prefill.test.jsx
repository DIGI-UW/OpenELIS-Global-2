import React from "react";
import { act, render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { MemoryRouter } from "react-router-dom";
import messages from "../../../../languages/en.json";
import { ReportNonConformingEvent } from "../ReportNonConformingEvent";
import { NotificationContext } from "../../../layout/Layout";
import { getFromOpenElisServer } from "../../../utils/Utils";

vi.mock("../../../utils/Utils", async (importOriginal) => {
  const actual = await importOriginal();
  return {
    ...actual,
    getFromOpenElisServer: vi.fn(),
    postToOpenElisServerJsonResponse: vi.fn(),
    postToOpenElisServerFormData: vi.fn(),
  };
});

const renderAt = async (url) => {
  await act(async () =>
    render(
      <IntlProvider locale="en" messages={messages}>
        <NotificationContext.Provider
          value={{
            notificationVisible: false,
            setNotificationVisible: vi.fn(),
            addNotification: vi.fn(),
          }}
        >
          <MemoryRouter initialEntries={[url]}>
            <ReportNonConformingEvent />
          </MemoryRouter>
        </NotificationContext.Provider>
      </IntlProvider>,
    ),
  );
};

describe("ReportNonConformingEvent pre-fill", () => {
  beforeEach(() => {
    getFromOpenElisServer.mockReset();
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url.startsWith("/rest/nonconformevents?")) {
        callback([
          {
            id: "1",
            labOrderNumber: "DEV01",
            sampleItems: [{ id: "5", number: "1", type: "Serum" }],
          },
        ]);
      } else if (url === "/rest/nce/categories") {
        callback([
          {
            id: "3",
            name: "Sample",
            displayKey: "nce.category.sample",
            types: [],
          },
          {
            id: "4",
            name: "Analysis",
            displayKey: "nce.category.analysis",
            types: [],
          },
        ]);
      } else if (url === "/rest/nce/generate-number") {
        callback({ nceNumber: "NCE-1" });
      } else {
        callback([]);
      }
    });
  });

  it("searches the order and drafts the description from the link", async () => {
    await renderAt(
      "/ReportNonConformingEvent?labNumber=DEV01&description=Patient%20sex%20not%20recorded",
    );
    expect(getFromOpenElisServer).toHaveBeenCalledWith(
      "/rest/nonconformevents?labNumber=DEV01",
      expect.any(Function),
    );
    expect(screen.getByDisplayValue("Patient sex not recorded")).toBeVisible();
    expect(screen.getByText("Serum (DEV01-1)")).toBeInTheDocument();
  });

  it("chooses the category and drafts the title from the link", async () => {
    await renderAt(
      "/ReportNonConformingEvent?labNumber=DEV01&category=nce.category.analysis&title=Referral%20discrepancy",
    );
    expect(screen.getByLabelText(/Category/)).toHaveValue("4");
    expect(screen.getByDisplayValue("Referral discrepancy")).toBeVisible();
  });

  it("leaves the category unchosen without a link, even for a category with no display key", async () => {
    getFromOpenElisServer.mockImplementation((url, callback) =>
      callback(
        url === "/rest/nce/categories"
          ? [{ id: "9", name: "Site category", displayKey: null, types: [] }]
          : [],
      ),
    );
    await renderAt("/ReportNonConformingEvent");
    expect(screen.getByLabelText(/Category/)).toHaveValue("");
  });

  it("opens empty without a link", async () => {
    await renderAt("/ReportNonConformingEvent");
    expect(getFromOpenElisServer).not.toHaveBeenCalledWith(
      expect.stringMatching(/^\/rest\/nonconformevents\?/),
      expect.any(Function),
    );
  });
});
