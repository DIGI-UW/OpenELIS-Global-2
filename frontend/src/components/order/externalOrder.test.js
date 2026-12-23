import { describe, expect, it } from "vitest";
import {
  externalOrderEntryPath,
  externalOrderParams,
  fileUnderSampleType,
  hasRequester,
  laneForDomain,
  parseExternalOrder,
  requesterOrderItems,
} from "./externalOrder";

const lookup = (order) => ({
  fieldmessage: { message: "valid", formfield: { order } },
});

// The provider answers XML that the query servlet turns into JSON: numbers
// arrive as numbers, one element as an object, several as an array, and an
// empty element as "".
const twoSampleOrder = {
  domain: "H",
  patient: { guid: "9aa567d7-ea6c-5234-873d-c05496677954" },
  requester: {
    id: 12,
    personId: 340,
    firstName: "Grace",
    lastName: "Okello",
    phone: "+256700000001",
  },
  requestingOrg: { "fhir-id": "f-1", id: 7, name: "Kasangati HC IV" },
  location: "",
  user_alert: "",
  sampleTypes: {
    sampleType: [
      {
        id: 3,
        name: "Plasma",
        panels: "",
        tests: { test: { id: 380, name: "HIV-1 Viral Load" } },
        collection: { date: "12/07/2026", time: "08:00" },
      },
      {
        id: 4,
        name: "Whole Blood",
        panels: {
          panel: {
            id: 2,
            name: "NFS",
            panelTests: {
              test: [
                { id: 387, name: "White Blood Cells" },
                { id: 401, name: "Hemoglobin" },
              ],
            },
          },
        },
        tests: { test: { id: 401, name: "Hemoglobin" } },
        collection: "",
      },
    ],
  },
  crosstests: "",
  crosspanels: "",
};

describe("externalOrderParams", () => {
  it("reads the order from ?externalOrder= and the lab number from ?labNo=", () => {
    expect(externalOrderParams("?externalOrder=ORD-1&labNo=DEV01")).toEqual({
      externalOrderId: "ORD-1",
      labNo: "DEV01",
    });
  });

  it("accepts ?ID= as the retired Add Order screen named it", () => {
    expect(externalOrderParams("?ID=ORD-2")).toEqual({
      externalOrderId: "ORD-2",
      labNo: "",
    });
  });

  it("names no order on a plain new order", () => {
    expect(externalOrderParams("")).toEqual({ externalOrderId: "", labNo: "" });
    expect(externalOrderParams("?eqa=true")).toEqual({
      externalOrderId: "",
      labNo: "",
    });
  });
});

describe("externalOrderEntryPath", () => {
  it("opens the order on the clinical Enter step with its lab number", () => {
    expect(externalOrderEntryPath("ORD 1", "DEV01")).toBe(
      "/order/clinical/enter?externalOrder=ORD+1&labNo=DEV01",
    );
  });

  it("leaves the lab number out when none was chosen", () => {
    expect(externalOrderEntryPath("ORD-1", "")).toBe(
      "/order/clinical/enter?externalOrder=ORD-1",
    );
  });

  it("opens the Enter step of the lane named", () => {
    expect(externalOrderEntryPath("ORD-1", "", "vector")).toBe(
      "/order/vector/enter?externalOrder=ORD-1",
    );
  });
});

describe("laneForDomain", () => {
  it("opens an environmental or vector order in its lane, anything else as clinical", () => {
    expect(laneForDomain("E")).toBe("environmental");
    expect(laneForDomain("V")).toBe("vector");
    expect(laneForDomain("H")).toBe("clinical");
    expect(laneForDomain(undefined)).toBe("clinical");
  });
});

describe("parseExternalOrder", () => {
  it("reads the patient, requester, site and each sample with its tests and panels", () => {
    const order = parseExternalOrder(lookup(twoSampleOrder), "en-US");

    expect(order.valid).toBe(true);
    expect(order.lane).toBe("clinical");
    expect(order.patientGuid).toBe("9aa567d7-ea6c-5234-873d-c05496677954");
    expect(order.requester).toEqual({
      providerId: "12",
      providerPersonId: "340",
      firstName: "Grace",
      lastName: "Okello",
      phone: "+256700000001",
      email: "",
      fax: "",
    });
    expect(order.site).toEqual({ id: "7", name: "Kasangati HC IV" });
    expect(order.samples).toEqual([
      {
        sampleTypeId: "3",
        sampleTypeName: "Plasma",
        panels: [],
        tests: [{ id: "380", name: "HIV-1 Viral Load" }],
        collectionDate: "2026-12-07",
        collectionTime: "08:00",
      },
      {
        sampleTypeId: "4",
        sampleTypeName: "Whole Blood",
        panels: [{ id: "2", name: "NFS", testIds: "387,401" }],
        tests: [
          { id: "387", name: "White Blood Cells" },
          { id: "401", name: "Hemoglobin" },
        ],
        collectionDate: "",
        collectionTime: "",
      },
    ]);
    expect(order.awaitingSpecimen).toEqual([]);
  });

  it("reads a single sample type sent as one element", () => {
    const order = parseExternalOrder(
      lookup({
        ...twoSampleOrder,
        sampleTypes: { sampleType: twoSampleOrder.sampleTypes.sampleType[0] },
      }),
      "en-US",
    );

    expect(order.samples.map((sample) => sample.sampleTypeId)).toEqual(["3"]);
  });

  it("takes the site from the location when the order names no requesting organization", () => {
    const order = parseExternalOrder(
      lookup({
        ...twoSampleOrder,
        requestingOrg: "",
        location: { "fhir-id": "loc-1", id: 9 },
      }),
      "en-US",
    );

    expect(order.site).toEqual({ id: "9", name: "" });
  });

  it("names a requester this lab does not know by name only", () => {
    const order = parseExternalOrder(
      lookup({
        ...twoSampleOrder,
        requester: { firstName: "Grace", lastName: "Okello" },
      }),
      "en-US",
    );

    expect(order.requester.providerId).toBe("");
    expect(order.requester.providerPersonId).toBe("");
    expect(hasRequester(order.requester)).toBe(true);
  });

  it("keeps a test or panel whose sample type the message does not settle, with the types to choose from", () => {
    const order = parseExternalOrder(
      lookup({
        ...twoSampleOrder,
        sampleTypes: "",
        crosstests: {
          crosstest: {
            name: "HIV-1 Viral Load",
            crosssampletypes: {
              crosssampletype: [
                { name: "Plasma", testid: 380, id: 3 },
                { name: "Serum", testid: 380, id: 2 },
              ],
            },
          },
        },
        crosspanels: {
          crosspanel: {
            id: 2,
            name: "NFS",
            crosssampletypes: {
              crosssampletype: { name: "Whole Blood", id: 4 },
            },
          },
        },
      }),
      "en-US",
    );

    expect(order.samples).toEqual([]);
    expect(order.awaitingSpecimen).toEqual([
      {
        kind: "test",
        id: "",
        name: "HIV-1 Viral Load",
        choices: [
          { sampleTypeId: "3", sampleTypeName: "Plasma", testId: "380" },
          { sampleTypeId: "2", sampleTypeName: "Serum", testId: "380" },
        ],
      },
      {
        kind: "panel",
        id: "2",
        name: "NFS",
        choices: [
          { sampleTypeId: "4", sampleTypeName: "Whole Blood", testId: "" },
        ],
      },
    ]);
  });

  it("opens an environmental order in the environmental lane", () => {
    expect(
      parseExternalOrder(lookup({ ...twoSampleOrder, domain: "E" }), "en-US")
        .lane,
    ).toBe("environmental");
  });

  it("carries the provider's alert", () => {
    expect(
      parseExternalOrder(
        lookup({ ...twoSampleOrder, user_alert: "Patient details missing" }),
        "en-US",
      ).alert,
    ).toBe("Patient details missing");
  });

  it("reads the order's clinical findings, one or several, and none when the element is empty", () => {
    const findings = {
      finding: [
        {
          dictionaryId: 4321,
          code: 49727002,
          system: "http://snomed.info/sct",
          display: "Cough",
        },
        { display: "Tired all the time" },
      ],
    };

    expect(
      parseExternalOrder(
        lookup({ ...twoSampleOrder, clinicalFindings: findings }),
        "en-US",
      ).clinicalFindings,
    ).toEqual([
      {
        dictionaryId: "4321",
        code: "49727002",
        system: "http://snomed.info/sct",
        display: "Cough",
      },
      { dictionaryId: "", code: "", system: "", display: "Tired all the time" },
    ]);
    expect(
      parseExternalOrder(
        lookup({
          ...twoSampleOrder,
          clinicalFindings: { finding: { display: "Chest pain" } },
        }),
        "en-US",
      ).clinicalFindings,
    ).toEqual([
      { dictionaryId: "", code: "", system: "", display: "Chest pain" },
    ]);
    expect(
      parseExternalOrder(
        lookup({ ...twoSampleOrder, clinicalFindings: "" }),
        "en-US",
      ).clinicalFindings,
    ).toEqual([]);
  });

  it("reports the provider's message when the order is not found", () => {
    expect(
      parseExternalOrder(
        {
          fieldmessage: {
            message: "Order not found for providers lab number.",
            formfield: "empty",
          },
        },
        "en-US",
      ),
    ).toEqual({
      valid: false,
      message: "Order not found for providers lab number.",
    });
  });

  it("reports an answer that is not a lookup result as not valid", () => {
    expect(parseExternalOrder(undefined, "en-US")).toEqual({
      valid: false,
      message: "",
    });
  });
});

describe("requesterOrderItems", () => {
  it("puts a known requester on the order by its ids and contact", () => {
    expect(
      requesterOrderItems({
        providerId: "12",
        providerPersonId: "340",
        firstName: "Grace",
        lastName: "Okello",
        phone: "+256700000001",
        email: "g@example.org",
        fax: "",
      }),
    ).toEqual({
      providerId: "12",
      providerPersonId: "340",
      providerFirstName: "Grace",
      providerLastName: "Okello",
      providerWorkPhone: "+256700000001",
      providerEmail: "g@example.org",
      providerFax: "",
    });
  });
});

describe("fileUnderSampleType", () => {
  const blank = (index) => ({ index, sampleTypeId: "", tests: [], panels: [] });
  const viralLoad = {
    kind: "test",
    id: "",
    name: "HIV-1 Viral Load",
    choices: [],
  };
  const plasma = { sampleTypeId: "3", sampleTypeName: "Plasma", testId: "380" };

  it("files a test on the blank sample an awaiting-specimen order opens with", () => {
    const samples = fileUnderSampleType([blank(0)], viralLoad, plasma, blank);

    expect(samples).toEqual([
      {
        index: 0,
        sampleTypeId: "3",
        sampleTypeName: "Plasma",
        tests: [{ id: "380", name: "HIV-1 Viral Load" }],
        panels: [],
      },
    ]);
  });

  it("files a test on the order's sample of the chosen type", () => {
    const held = [
      {
        index: 0,
        sampleTypeId: "4",
        tests: [{ id: "401", name: "Hemoglobin" }],
        panels: [],
      },
      { index: 1, sampleTypeId: "3", tests: [], panels: [] },
    ];
    const samples = fileUnderSampleType(held, viralLoad, plasma, blank);

    expect(samples).toHaveLength(2);
    expect(samples[1].tests).toEqual([{ id: "380", name: "HIV-1 Viral Load" }]);
    expect(held[1].tests).toEqual([]);
  });

  it("adds a sample when no sample is of the chosen type and none is blank", () => {
    const samples = fileUnderSampleType(
      [{ index: 0, sampleTypeId: "4", tests: [], panels: [] }],
      viralLoad,
      plasma,
      blank,
    );

    expect(samples).toHaveLength(2);
    expect(samples[1]).toEqual({
      index: 1,
      sampleTypeId: "3",
      sampleTypeName: "Plasma",
      tests: [{ id: "380", name: "HIV-1 Viral Load" }],
      panels: [],
    });
  });

  it("files a panel with its tests on that sample type", () => {
    const samples = fileUnderSampleType(
      [blank(0)],
      { kind: "panel", id: "2", name: "NFS", choices: [] },
      { sampleTypeId: "4", sampleTypeName: "Whole Blood", testId: "" },
      blank,
      {
        testIds: "387,401",
        tests: [
          { id: "387", name: "White Blood Cells" },
          { id: "401", name: "Hemoglobin" },
        ],
      },
    );

    expect(samples[0].panels).toEqual([
      { id: "2", name: "NFS", testIds: "387,401" },
    ]);
    expect(samples[0].tests).toEqual([
      { id: "387", name: "White Blood Cells" },
      { id: "401", name: "Hemoglobin" },
    ]);
  });

  it("does not file the same test twice", () => {
    const once = fileUnderSampleType([blank(0)], viralLoad, plasma, blank);
    const twice = fileUnderSampleType(once, viralLoad, plasma, blank);

    expect(twice[0].tests).toHaveLength(1);
  });
});
