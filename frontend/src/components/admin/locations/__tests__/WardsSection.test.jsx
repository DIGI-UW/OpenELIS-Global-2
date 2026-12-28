import React from "react";
import { fireEvent, render, screen } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import messages from "../../../../languages/en.json";

/**
 * OGC-1420 (5f), FR-D2: new wards are saved one at a time. When one fails, the
 * user is told which, and Save again sends only the wards still waiting, so
 * the one that saved is never created twice.
 */
const { api, notify } = vi.hoisted(() => ({
  api: {
    createWard: vi.fn(),
    listOrganizations: vi.fn(),
    listWards: vi.fn(),
    moveWard: vi.fn(),
    updateWard: vi.fn(),
  },
  notify: vi.fn(),
}));

vi.mock("../locationsApi", () => api);

import WardsSection from "../WardsSection";
import { LocationsContext } from "../LocationsPage";

const LISTS = { serviceTypes: [{ id: "OUTPATIENT", label: "Outpatient" }] };
const ORGANIZATION = {
  row: { id: "4", name: "Health Services Inc" },
  wards: [],
  gpsLatitude: null,
};

const addDraft = (index, name) => {
  fireEvent.click(screen.getByTestId("locations-add-ward"));
  fireEvent.change(document.getElementById(`new-ward-name-${index}`), {
    target: { value: name },
  });
  fireEvent.change(document.getElementById(`new-ward-service-${index}`), {
    target: { value: "OUTPATIENT" },
  });
};

describe("WardsSection new wards (OGC-1420 5f)", () => {
  beforeEach(() => {
    Object.values(api).forEach((fn) => fn.mockReset());
    notify.mockReset();
    api.listWards.mockResolvedValue([]);
  });

  it("names the ward that failed and does not send the saved one again", async () => {
    api.createWard
      .mockResolvedValueOnce({ id: "201" })
      .mockRejectedValueOnce(
        Object.assign(new Error("The ward was not saved"), {
          status: 422,
          fieldErrors: {
            identifiers: "Code OPD is already used by Eye Clinic",
          },
        }),
      )
      .mockResolvedValueOnce({ id: "202" });
    const onDraftsChange = vi.fn();
    render(
      <IntlProvider locale="en" messages={messages}>
        <LocationsContext.Provider value={{ notify }}>
          <WardsSection
            organization={ORGANIZATION}
            lists={LISTS}
            sectionId="wards"
            onDraftsChange={onDraftsChange}
          />
        </LocationsContext.Provider>
      </IntlProvider>,
    );
    addDraft(0, "Maternity");
    addDraft(1, "Outpatients");
    expect(onDraftsChange).toHaveBeenLastCalledWith(2);

    fireEvent.click(screen.getByTestId("locations-save-wards"));
    await waitFor(() =>
      expect(notify).toHaveBeenCalledWith(
        "Outpatients was not saved: Code OPD is already used by Eye Clinic",
        "error",
        null,
        "record-4",
      ),
    );
    expect(screen.getAllByTestId("locations-ward-draft")).toHaveLength(1);
    expect(onDraftsChange).toHaveBeenLastCalledWith(1);

    fireEvent.click(screen.getByTestId("locations-save-wards"));
    await waitFor(() => expect(api.createWard).toHaveBeenCalledTimes(3));
    expect(api.createWard.mock.calls.map(([, body]) => body.name)).toEqual([
      "Maternity",
      "Outpatients",
      "Outpatients",
    ]);
  });
});

describe("WardsSection report email (OGC-1506 FR-B1)", () => {
  const WARD = {
    id: "301",
    name: "Maternity",
    code: "MAT",
    serviceType: "OUTPATIENT",
    active: true,
    lastupdated: 5000,
    gpsLatitude: null,
    gpsLongitude: null,
    reportEmails: ["maternity@hsi.example.org", "ward.head@hsi.example.org"],
  };
  const renderWards = (wards) =>
    render(
      <IntlProvider locale="en" messages={messages}>
        <LocationsContext.Provider value={{ notify }}>
          <WardsSection
            organization={{ ...ORGANIZATION, wards }}
            lists={LISTS}
            sectionId="wards"
          />
        </LocationsContext.Provider>
      </IntlProvider>,
    );

  beforeEach(() => {
    Object.values(api).forEach((fn) => fn.mockReset());
    notify.mockReset();
    api.listWards.mockResolvedValue([]);
  });

  it("lists a ward's report addresses, or says the facility's addresses alone are used", () => {
    renderWards([
      WARD,
      { ...WARD, id: "302", name: "Outpatients", reportEmails: [] },
    ]);

    expect(
      screen.getByText(messages["admin.locations.delivery.ward.emails"]),
    ).toBeInTheDocument();
    expect(screen.getByTestId("locations-ward-report-301")).toHaveTextContent(
      "maternity@hsi.example.org; ward.head@hsi.example.org",
    );
    expect(screen.getByTestId("locations-ward-report-302")).toHaveTextContent(
      messages["admin.locations.delivery.ward.facilityOnly"],
    );
  });

  it("edits the addresses in one box and sends them as a list", async () => {
    api.updateWard.mockResolvedValue({ ...WARD });
    renderWards([WARD]);

    fireEvent.click(screen.getByRole("button", { name: "Edit Maternity" }));
    const box = screen.getByLabelText(
      `${messages["admin.locations.delivery.ward.emails"]}, Maternity`,
    );
    expect(box).toHaveValue(
      "maternity@hsi.example.org; ward.head@hsi.example.org",
    );
    fireEvent.change(box, {
      target: {
        value: "maternity@hsi.example.org, night.shift@hsi.example.org",
      },
    });
    fireEvent.click(screen.getByRole("button", { name: "Save" }));

    await waitFor(() => expect(api.updateWard).toHaveBeenCalled());
    const [, wardId, body] = api.updateWard.mock.calls[0];
    expect(wardId).toBe("301");
    expect(body.reportEmails).toEqual([
      "maternity@hsi.example.org",
      "night.shift@hsi.example.org",
    ]);
  });

  it("sends a new ward's report addresses with it", async () => {
    api.createWard.mockResolvedValue({ id: "303" });
    renderWards([]);

    addDraft(0, "Theatre");
    fireEvent.change(document.getElementById("new-ward-reportEmailText-0"), {
      target: { value: "theatre@hsi.example.org" },
    });
    fireEvent.click(screen.getByTestId("locations-save-wards"));

    await waitFor(() => expect(api.createWard).toHaveBeenCalled());
    expect(api.createWard.mock.calls[0][1].reportEmails).toEqual([
      "theatre@hsi.example.org",
    ]);
  });
});
