/**
 * OGC-1111 slice 6: the Patient Status Report row of Report Management, its
 * images, header lines, accreditation line, signatures placeholder and
 * History link.
 */
import React from "react";
import { act, fireEvent, render, screen, within } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { Link, MemoryRouter, Route } from "react-router-dom";
import { beforeEach, describe, expect, it, vi } from "vitest";
import messages from "../../../../languages/en.json";
import {
  getFromOpenElisServer,
  postToOpenElisServerFormDataJsonResponse,
  postToOpenElisServerFullResponse,
} from "../../../utils/Utils";
import ReportManagement from "../ReportManagement";

vi.mock("../../../utils/Utils", async (importOriginal) => ({
  ...(await importOriginal()),
  getFromOpenElisServer: vi.fn(),
  postToOpenElisServerFullResponse: vi.fn(),
  postToOpenElisServerFormDataJsonResponse: vi.fn(),
}));

const LINES = [
  ["33", "SiteName", "Central Lab", "text", 10],
  ["108", "labDirectorName", "Dr. Amina Okello", "text", 20],
  ["109", "labDirectorTitle", "MD", "text", 30],
  ["34", "lab director", "Dr. Okello", "text", 40],
  ["57", "additional site info", "Call 0800", "freeText", 50],
];

const settingsList = (values = {}) => ({
  menuList: [
    ...LINES.map(([id, name, value, valueType, lastupdated]) => ({
      id,
      name,
      value: values[name] ?? value,
      valueType,
      lastupdated: values[`${name}@`] ?? lastupdated,
    })),
    {
      id: "176",
      name: "reportPaperSize",
      value: "A4",
      valueType: "dictionary",
      lastupdated: 200,
    },
    {
      id: "84",
      name: "headerLeftImage",
      value: "2",
      valueType: "logoUpload",
      lastupdated: 1,
    },
  ],
});

const MENU_TREE = [
  {
    menu: {
      elementId: "menu_reports",
      displayKey: "banner.menu.reports",
      isActive: true,
    },
    childMenus: [
      {
        menu: {
          elementId: "menu_reports_routine",
          displayKey: "banner.menu.reports.routine",
          isActive: true,
        },
        childMenus: [
          {
            menu: {
              elementId: "menu_reports_status_patient",
              displayKey: "openreports.patientTestStatus",
              actionURL: "/Report?type=patient&report=patientCILNSP_vreduit",
              isActive: true,
            },
            childMenus: [],
          },
          {
            menu: {
              elementId: "menu_reports_aggregate_statistics",
              displayKey: "openreports.stat.aggregate",
              actionURL: "/Report?type=indicator&report=statisticsReport",
              isActive: true,
            },
            childMenus: [],
          },
        ],
      },
    ],
  },
];

const BODIES = [
  { id: 1, name: "SANAS", active: true, status: "ACTIVE" },
  { id: 2, name: "KENAS", active: true, status: "EXPIRING" },
  { id: 3, name: "Old Body", active: true, status: "EXPIRED" },
  { id: 4, name: "Paused Body", active: false, status: "INACTIVE" },
];

const LOGO = "data:image/jpg;base64,AAAA";

let served;
let images;
let bodies;

const answer = (status, body = {}) => ({
  status,
  json: () => Promise.resolve(body),
});

const renderAndOpen = async (getUserConfirmation) => {
  render(
    <IntlProvider locale="en" messages={messages}>
      <MemoryRouter
        initialEntries={["/MasterListsPage/reportManagement"]}
        getUserConfirmation={getUserConfirmation}
      >
        <Link to="/MasterListsPage/phraseLibrary">Phrase library</Link>
        <ReportManagement />
        <Route
          path="*"
          render={({ location }) => (
            <span data-testid="location">
              {location.pathname + location.search}
            </span>
          )}
        />
      </MemoryRouter>
    </IntlProvider>,
  );
  const edit = await screen.findByRole("button", {
    name: "Edit Patient Status Report",
  });
  await act(async () => {
    fireEvent.click(edit);
  });
  return await screen.findByTestId("patient-report-settings");
};

const row = () => screen.getByTestId("patient-report-settings");
const rowSave = () => within(row()).getByRole("button", { name: "Save" });
const rowCancel = () => within(row()).getByRole("button", { name: "Cancel" });

const typeInto = (label, value) =>
  fireEvent.change(within(row()).getByLabelText(label), {
    target: { value },
  });

const posted = () =>
  postToOpenElisServerFullResponse.mock.calls.map(([url, body]) => {
    const form = JSON.parse(body);
    return [url, form.value, form.lastupdated];
  });

const imagePosts = () =>
  postToOpenElisServerFormDataJsonResponse.mock.calls.map(([url, form]) => ({
    url,
    logoName: form.get("logoName"),
    removeImage: form.get("removeImage"),
    file: form.get("logoFile"),
  }));

const fileInput = (slot) =>
  screen.getByTestId(`image-${slot}`).querySelector('input[type="file"]');

const pick = async (slot, file) => {
  await act(async () => {
    fireEvent.change(fileInput(slot), { target: { files: [file] } });
  });
};

const png = (name = "logo.png", size = 2048) =>
  new File([new Uint8Array(size)], name, { type: "image/png" });

describe("Report Management: the Patient Status Report row", () => {
  beforeEach(() => {
    served = settingsList();
    images = {
      headerLeftImage: LOGO,
      headerRightImage: "",
      labDirectorSignature: "",
    };
    bodies = BODIES;
    getFromOpenElisServer.mockReset();
    postToOpenElisServerFullResponse.mockReset();
    postToOpenElisServerFormDataJsonResponse.mockReset();
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url === "/rest/PrintedReportsConfigurationMenu") {
        callback(served);
      } else if (url === "/rest/menu") {
        callback(MENU_TREE);
      } else if (url === "/rest/accreditation/bodies") {
        callback(bodies);
      } else if (url.startsWith("/dbImage/siteInformation/")) {
        const name = decodeURIComponent(url.split("/").pop());
        callback({ id: name, value: images[name] });
      } else if (url.startsWith("/rest/PrintedReportsConfiguration?ID=")) {
        const id = url.split("=")[1];
        const line = LINES.find(([lineId]) => lineId === id);
        callback(
          line
            ? { paramName: line[1], value: line[2], lastupdated: 900 }
            : {
                paramName: "reportPaperSize",
                dictionaryValues: ["A4", "Letter"],
              },
        );
      } else {
        callback(undefined);
      }
    });
    postToOpenElisServerFullResponse.mockImplementation((url, body, callback) =>
      callback(answer(200)),
    );
    postToOpenElisServerFormDataJsonResponse.mockImplementation(
      (url, form, callback) => callback({}),
    );
  });

  it("offers Edit on the patient report only and opens its sections in place", async () => {
    const opened = await renderAndOpen();

    expect(
      screen.getByRole("button", { name: "Edit Patient Status Report" }),
    ).toBeDisabled();
    fireEvent.click(
      screen.getByRole("switch", { name: "Show not configurable" }),
    );
    expect(
      screen.queryByRole("button", { name: /Edit Statistics/ }),
    ).toBeNull();

    for (const heading of [
      "Header and branding",
      "Header lines",
      "Accreditation",
      "Signatures",
    ]) {
      expect(
        within(opened).getByRole("heading", { name: heading }),
      ).toBeInTheDocument();
    }
    expect(within(opened).getByText("Left header logo")).toBeInTheDocument();
    expect(within(opened).getByText("Right header logo")).toBeInTheDocument();
    expect(
      within(opened).getByText("Lab director signature"),
    ).toBeInTheDocument();
    expect(
      within(opened).getByText(
        "Electronic signature settings will appear here.",
      ),
    ).toBeInTheDocument();
    expect(
      within(opened).getByRole("link", { name: "History" }),
    ).toHaveAttribute(
      "href",
      "/qa/qms/audit-trail?type=system&entityType=site_information",
    );
  });

  it("shows the stored header lines and keeps Save off until one changes", async () => {
    await renderAndOpen();

    expect(within(row()).getByLabelText("Lab name")).toHaveValue("Central Lab");
    expect(within(row()).getByLabelText("Lab director name")).toHaveValue(
      "Dr. Amina Okello",
    );
    expect(within(row()).getByLabelText("Lab director title")).toHaveValue(
      "MD",
    );
    expect(
      within(row()).getByLabelText("Lab director on other reports"),
    ).toHaveValue("Dr. Okello");
    expect(
      within(row()).getByLabelText("Additional site information"),
    ).toHaveValue("Call 0800");
    expect(
      within(row()).getByText(
        "Put the phone number or email address for questions about results here. It prints under the lab name.",
      ),
    ).toBeInTheDocument();
    expect(rowSave()).toBeDisabled();

    typeInto("Lab director title", "MD, PhD");
    expect(rowSave()).toBeEnabled();
    typeInto("Lab director title", "MD");
    expect(rowSave()).toBeDisabled();
  });

  it("saves only the changed lines with the version it loaded, closes the row and says how many", async () => {
    const errors = vi.spyOn(console, "error");
    await renderAndOpen();
    typeInto("Lab director title", "MD, PhD");
    typeInto("Additional site information", "Questions: lab@example.org");

    await act(async () => {
      fireEvent.click(rowSave());
    });

    expect(posted()).toEqual([
      ["/rest/PrintedReportsConfiguration?ID=109", "MD, PhD", 30],
      [
        "/rest/PrintedReportsConfiguration?ID=57",
        "Questions: lab@example.org",
        50,
      ],
    ]);
    expect(screen.queryByTestId("patient-report-settings")).toBeNull();
    expect(
      screen.getByText(
        "Saved 2 of 5 header lines. The next patient report uses them.",
      ),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("button", { name: "Edit Patient Status Report" }),
    ).toBeEnabled();
    expect(
      errors.mock.calls.filter(([message]) =>
        String(message).includes("unmounted component"),
      ),
    ).toEqual([]);
    errors.mockRestore();
  });

  it("keeps the row open with the user's values when the server refuses a line, naming it and what was saved", async () => {
    postToOpenElisServerFullResponse.mockImplementation((url, body, callback) =>
      callback(
        url.endsWith("ID=57")
          ? answer(400, {
              error:
                "Settings take plain text. Remove the markup, such as <br>, and save again.",
            })
          : answer(200),
      ),
    );
    await renderAndOpen();
    typeInto("Lab director title", "MD, PhD");
    typeInto("Additional site information", "Call<br>0800");
    served = settingsList({
      labDirectorTitle: "MD, PhD",
      "labDirectorTitle@": 31,
    });

    await act(async () => {
      fireEvent.click(rowSave());
    });

    expect(row()).toBeInTheDocument();
    expect(
      within(row()).getByText(
        "Saved Lab director title. Additional site information was not saved: Settings take plain text. Remove the markup, such as <br>, and save again.",
      ),
    ).toBeInTheDocument();
    expect(
      within(row()).getByLabelText("Additional site information"),
    ).toHaveValue("Call<br>0800");
    expect(within(row()).getByLabelText("Lab director title")).toHaveValue(
      "MD, PhD",
    );
  });

  it("keeps the typed text of a line someone else changed meanwhile, shows theirs under it, and replaces theirs only on a second Save", async () => {
    postToOpenElisServerFullResponse.mockImplementation((url, body, callback) =>
      callback(answer(409)),
    );
    await renderAndOpen();
    typeInto("Lab name", "My Lab");
    served = settingsList({ SiteName: "Their Lab", "SiteName@": 11 });

    await act(async () => {
      fireEvent.click(rowSave());
    });

    expect(
      within(row()).getByText(
        "Lab name was changed by someone else since this page loaded, so it was not saved. Your text is kept, with theirs under it: save again to replace theirs.",
      ),
    ).toBeInTheDocument();
    expect(within(row()).getByLabelText("Lab name")).toHaveValue("My Lab");
    expect(
      within(row()).getByText("Someone else saved: Their Lab"),
    ).toBeInTheDocument();
    expect(rowSave()).toBeEnabled();

    postToOpenElisServerFullResponse.mockClear();
    postToOpenElisServerFullResponse.mockImplementation((url, body, callback) =>
      callback(answer(200)),
    );
    await act(async () => {
      fireEvent.click(rowSave());
    });

    expect(posted()).toEqual([
      ["/rest/PrintedReportsConfiguration?ID=33", "My Lab", 11],
    ]);
    expect(screen.queryByTestId("patient-report-settings")).toBeNull();
  });

  it("marks every edited line someone else changed, not only the one the server refused first", async () => {
    postToOpenElisServerFullResponse.mockImplementation((url, body, callback) =>
      callback(answer(409)),
    );
    await renderAndOpen();
    typeInto("Lab director name", "Dr. Mine");
    typeInto("Lab director title", "MD, Mine");
    served = settingsList({
      labDirectorName: "Dr. Theirs",
      "labDirectorName@": 21,
      labDirectorTitle: "PhD, Theirs",
      "labDirectorTitle@": 31,
    });

    await act(async () => {
      fireEvent.click(rowSave());
    });

    expect(postToOpenElisServerFullResponse).toHaveBeenCalledTimes(1);
    expect(within(row()).getByLabelText("Lab director name")).toHaveValue(
      "Dr. Mine",
    );
    expect(within(row()).getByLabelText("Lab director title")).toHaveValue(
      "MD, Mine",
    );
    expect(
      within(row()).getByText("Someone else saved: Dr. Theirs"),
    ).toBeInTheDocument();
    expect(
      within(row()).getByText("Someone else saved: PhD, Theirs"),
    ).toBeInTheDocument();
  });

  it("marks a later line someone else changed when an earlier one is refused for markup", async () => {
    postToOpenElisServerFullResponse.mockImplementation((url, body, callback) =>
      callback(
        answer(400, {
          error:
            "Settings take plain text. Remove the markup, such as <br>, and save again.",
        }),
      ),
    );
    await renderAndOpen();
    typeInto("Lab name", "My<br>Lab");
    typeInto("Lab director title", "MD, Mine");
    served = settingsList({
      labDirectorTitle: "PhD, Theirs",
      "labDirectorTitle@": 31,
    });

    await act(async () => {
      fireEvent.click(rowSave());
    });

    expect(within(row()).getByLabelText("Lab name")).toHaveValue("My<br>Lab");
    expect(
      within(row()).queryByText(/Someone else saved: Central Lab/),
    ).toBeNull();
    expect(
      within(row()).getByText("Someone else saved: PhD, Theirs"),
    ).toBeInTheDocument();
  });

  it("says when someone else cleared a line meanwhile", async () => {
    postToOpenElisServerFullResponse.mockImplementation((url, body, callback) =>
      callback(answer(409)),
    );
    await renderAndOpen();
    typeInto("Lab director title", "MD, PhD");
    served = settingsList({ labDirectorTitle: "", "labDirectorTitle@": 31 });

    await act(async () => {
      fireEvent.click(rowSave());
    });

    expect(within(row()).getByLabelText("Lab director title")).toHaveValue(
      "MD, PhD",
    );
    expect(
      within(row()).getByText("Someone else cleared this line."),
    ).toBeInTheDocument();
  });

  it("lets the side menu take a clean row away without asking or guarding a reload", async () => {
    const confirm = vi.fn((message, callback) => callback(false));
    const added = vi.spyOn(window, "addEventListener");
    await renderAndOpen(confirm);

    await act(async () => {
      fireEvent.click(screen.getByRole("link", { name: "Phrase library" }));
    });
    expect(confirm).not.toHaveBeenCalled();
    expect(screen.getByTestId("location")).toHaveTextContent(
      "/MasterListsPage/phraseLibrary",
    );
    expect(
      added.mock.calls.filter(([type]) => type === "beforeunload"),
    ).toEqual([]);
    added.mockRestore();
  });

  it("keeps the row and its changed lines when the user stays after the side-menu question", async () => {
    const confirm = vi.fn((message, callback) => callback(false));
    const added = vi.spyOn(window, "addEventListener");
    await renderAndOpen(confirm);
    typeInto("Lab name", "My Lab");

    expect(
      added.mock.calls.filter(([type]) => type === "beforeunload"),
    ).toHaveLength(1);
    await act(async () => {
      fireEvent.click(screen.getByRole("link", { name: "Phrase library" }));
    });

    expect(confirm).toHaveBeenCalledWith(
      "The header lines you changed have not been saved.",
      expect.any(Function),
    );
    expect(screen.getByTestId("location")).toHaveTextContent(
      "/MasterListsPage/reportManagement",
    );
    expect(within(row()).getByLabelText("Lab name")).toHaveValue("My Lab");
    added.mockRestore();
  });

  it("does not ask twice when the row's own Discard dialog already agreed to leave", async () => {
    const confirm = vi.fn((message, callback) => callback(false));
    await renderAndOpen(confirm);
    typeInto("Lab director title", "MD, PhD");

    fireEvent.click(within(row()).getByRole("link", { name: "History" }));
    await act(async () => {
      fireEvent.click(
        within(
          screen.getByRole("dialog", { name: "Discard changes?" }),
        ).getByRole("button", { name: /Discard$/ }),
      );
    });

    expect(confirm).not.toHaveBeenCalled();
    expect(screen.getByTestId("location")).toHaveTextContent(
      "/qa/qms/audit-trail?type=system&entityType=site_information",
    );
  });

  it("takes at most the 200 characters a setting holds in each header line", async () => {
    await renderAndOpen();

    for (const label of [
      "Lab name",
      "Lab director name",
      "Lab director title",
      "Lab director on other reports",
      "Additional site information",
    ]) {
      expect(within(row()).getByLabelText(label)).toHaveAttribute(
        "maxlength",
        "200",
      );
    }
  });

  it("closes at once on Cancel without changes, and asks before dropping changed lines", async () => {
    await renderAndOpen();
    await act(async () => {
      fireEvent.click(rowCancel());
    });
    expect(screen.queryByTestId("patient-report-settings")).toBeNull();

    await act(async () => {
      fireEvent.click(
        screen.getByRole("button", { name: "Edit Patient Status Report" }),
      );
    });
    await screen.findByTestId("patient-report-settings");
    typeInto("Lab name", "My Lab");
    fireEvent.click(rowCancel());
    const dialog = screen.getByRole("dialog", { name: "Discard changes?" });
    fireEvent.click(
      within(dialog).getByRole("button", { name: "Keep editing" }),
    );
    expect(within(row()).getByLabelText("Lab name")).toHaveValue("My Lab");

    fireEvent.click(rowCancel());
    await act(async () => {
      fireEvent.click(
        within(
          screen.getByRole("dialog", { name: "Discard changes?" }),
        ).getByRole("button", { name: /Discard$/ }),
      );
    });
    expect(screen.queryByTestId("patient-report-settings")).toBeNull();
    expect(posted()).toEqual([]);
  });

  it("opens History at once when no line changed", async () => {
    await renderAndOpen();

    await act(async () => {
      fireEvent.click(within(row()).getByRole("link", { name: "History" }));
    });

    expect(screen.getByTestId("location")).toHaveTextContent(
      "/qa/qms/audit-trail?type=system&entityType=site_information",
    );
    expect(document.querySelector(".cds--modal.is-visible")).toBeNull();
  });

  it("asks before leaving for History or the accrediting bodies with changed lines", async () => {
    await renderAndOpen();
    typeInto("Lab director title", "MD, PhD");
    const manage = within(row()).getByRole("link", {
      name: "Manage accrediting bodies, their logos and when they print",
    });

    fireEvent.click(manage);
    fireEvent.click(
      within(
        screen.getByRole("dialog", { name: "Discard changes?" }),
      ).getByRole("button", { name: "Keep editing" }),
    );
    expect(screen.getByTestId("location")).toHaveTextContent(
      "/MasterListsPage/reportManagement",
    );
    expect(within(row()).getByLabelText("Lab director title")).toHaveValue(
      "MD, PhD",
    );

    fireEvent.click(within(row()).getByRole("link", { name: "History" }));
    await act(async () => {
      fireEvent.click(
        within(
          screen.getByRole("dialog", { name: "Discard changes?" }),
        ).getByRole("button", { name: /Discard$/ }),
      );
    });
    expect(screen.getByTestId("location")).toHaveTextContent(
      "/qa/qms/audit-trail?type=system&entityType=site_information",
    );
    expect(posted()).toEqual([]);
  });

  it("keeps the open row and its unsaved lines while the list is searched", async () => {
    await renderAndOpen();
    typeInto("Lab name", "My Lab");

    fireEvent.change(screen.getByRole("searchbox"), {
      target: { value: "rejection" },
    });

    expect(
      screen.getByTestId("report-patientCILNSP_vreduit"),
    ).toBeInTheDocument();
    expect(within(row()).getByLabelText("Lab name")).toHaveValue("My Lab");
    expect(rowSave()).toBeEnabled();
  });

  it("names the accrediting bodies in force and links to where they are managed", async () => {
    await renderAndOpen();

    expect(
      await within(row()).findByText(
        "Accrediting bodies in force: SANAS, KENAS.",
      ),
    ).toBeInTheDocument();
    expect(
      within(row()).getByRole("link", {
        name: "Manage accrediting bodies, their logos and when they print",
      }),
    ).toHaveAttribute("href", "/qa/qms/accreditation");
  });

  it("says so when no body is in force, and when the bodies cannot be read", async () => {
    bodies = [BODIES[2]];
    await renderAndOpen();
    expect(
      await within(row()).findByText("No accrediting body is in force."),
    ).toBeInTheDocument();
  });

  it("says the accrediting bodies could not be read when the server refuses them", async () => {
    bodies = undefined;
    await renderAndOpen();
    expect(
      await within(row()).findByText(
        "The accrediting bodies could not be read.",
      ),
    ).toBeInTheDocument();
  });

  it("shows each stored image, or that there is none, in the shape it prints", async () => {
    await renderAndOpen();

    const left = screen.getByTestId("image-headerLeftImage");
    expect(
      await within(left).findByRole("img", {
        name: "Left header logo as stored",
      }),
    ).toHaveAttribute("src", LOGO);
    expect(
      left.querySelector(".reportManagement__thumb--square"),
    ).not.toBeNull();
    expect(within(left).getByRole("button", { name: "Remove" })).toBeEnabled();

    const signature = screen.getByTestId("image-labDirectorSignature");
    expect(await within(signature).findByText("No image")).toBeInTheDocument();
    expect(
      signature.querySelector(".reportManagement__thumb--wide"),
    ).not.toBeNull();
    expect(
      within(signature).queryByRole("button", { name: "Remove" }),
    ).toBeNull();
  });

  it("says a stored image could not be loaded, rather than that there is none", async () => {
    const served = getFromOpenElisServer.getMockImplementation();
    getFromOpenElisServer.mockImplementation((url, callback) =>
      url === "/dbImage/siteInformation/headerLeftImage"
        ? callback(undefined)
        : served(url, callback),
    );
    await renderAndOpen();

    const left = screen.getByTestId("image-headerLeftImage");
    expect(
      await within(left).findByText("The stored image could not be loaded."),
    ).toBeInTheDocument();
    expect(within(left).queryByText("No image")).toBeNull();
    expect(within(left).queryByRole("img")).toBeNull();
    expect(within(left).getByRole("button", { name: "Replace" })).toBeEnabled();
  });

  it("replaces an image at once and shows the stored one", async () => {
    await renderAndOpen();
    const right = screen.getByTestId("image-headerRightImage");
    await within(right).findByText("No image");
    const file = png();
    images.headerRightImage = "data:image/jpg;base64,BBBB";

    await pick("headerRightImage", file);

    expect(imagePosts()).toEqual([
      {
        url: "/rest/logoUpload",
        logoName: "headerRightImage",
        removeImage: "false",
        file,
      },
    ]);
    expect(
      await within(right).findByRole("img", {
        name: "Right header logo as stored",
      }),
    ).toHaveAttribute("src", "data:image/jpg;base64,BBBB");
    expect(
      within(right).getByText(
        "Right header logo saved. The next report uses it.",
      ),
    ).toBeInTheDocument();
  });

  it("refuses a file that is not a PNG or JPEG, or is too large, and sends nothing", async () => {
    await renderAndOpen();
    const left = screen.getByTestId("image-headerLeftImage");
    await within(left).findByRole("img");

    await pick(
      "headerLeftImage",
      new File(["%PDF"], "letterhead.pdf", { type: "application/pdf" }),
    );
    expect(
      within(left).getByText("Choose a PNG or JPEG image."),
    ).toBeInTheDocument();
    expect(
      left.querySelector(".cds--file__selected-file--invalid"),
    ).not.toBeNull();

    await pick("headerLeftImage", png("big.png", 500 * 1024 + 1));
    expect(
      within(left).getByText("The image is larger than 500 KB."),
    ).toBeInTheDocument();

    expect(imagePosts()).toEqual([]);
    expect(within(left).getByRole("img")).toHaveAttribute("src", LOGO);
  });

  it("shows the server's reason for an image it refuses and keeps the stored one", async () => {
    postToOpenElisServerFormDataJsonResponse.mockImplementation(
      (url, form, callback) =>
        callback({
          error: "invalidFile",
          message: "Logo must be at least 64×64 pixels",
          status: 400,
        }),
    );
    await renderAndOpen();
    const left = screen.getByTestId("image-headerLeftImage");
    await within(left).findByRole("img");

    await pick("headerLeftImage", png("tiny.png"));

    expect(
      within(left).getByText(
        "The image was not saved: Logo must be at least 64×64 pixels",
      ),
    ).toBeInTheDocument();
    expect(within(left).getByRole("img")).toHaveAttribute("src", LOGO);
  });

  it("removes an image at once", async () => {
    await renderAndOpen();
    const left = screen.getByTestId("image-headerLeftImage");
    await within(left).findByRole("img");
    images.headerLeftImage = "";

    await act(async () => {
      fireEvent.click(within(left).getByRole("button", { name: "Remove" }));
    });

    expect(imagePosts()).toEqual([
      {
        url: "/rest/logoUpload",
        logoName: "headerLeftImage",
        removeImage: "true",
        file: null,
      },
    ]);
    expect(await within(left).findByText("No image")).toBeInTheDocument();
    expect(
      within(left).getByText(
        "Left header logo removed. The next report prints without it.",
      ),
    ).toBeInTheDocument();
  });
});
