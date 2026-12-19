import createModifyOrderEntryValidationSchema from "./ModifyOrderEntryValidationSchema";

// OGC-1366 walk: Modify Order demanded the requester's names on every order,
// with no * on the fields, while order entry asks for them only when
// REQUESTER_REQUIRED is on. An order saved without a requester could not be
// edited at all.
const orderWithoutRequester = () => ({
  sampleOrderItems: {
    labNo: "DEV01260000000000413",
    referringSiteId: "42",
    providerFirstName: "",
    providerLastName: "",
  },
});

const errorsFor = async (configurationProperties) => {
  try {
    await createModifyOrderEntryValidationSchema(
      configurationProperties,
    ).validate(orderWithoutRequester(), { abortEarly: false });
    return [];
  } catch (e) {
    return e.errors;
  }
};

describe("Modify Order validation — requester names (OGC-1366)", () => {
  test("are optional when REQUESTER_REQUIRED is off", async () => {
    expect(await errorsFor({ REQUESTER_REQUIRED: "false" })).toEqual([]);
  });

  test("are optional when the property is not published", async () => {
    expect(await errorsFor(undefined)).toEqual([]);
  });

  test("are required when REQUESTER_REQUIRED is on", async () => {
    expect(await errorsFor({ REQUESTER_REQUIRED: "true" })).toEqual(
      expect.arrayContaining([
        "Requester Last Name is required",
        "Requester First Name is required",
      ]),
    );
  });
});

// OGC-1239 walk: Enter Order saves an order without a referring site (the
// site setting only marks the field there, OGC-1201 K, and an EQA panel never
// has one), and Modify Order then refused every change to it until a site was
// invented, also where the deployment marks the site as required.
describe("Modify Order validation: referring site (OGC-1239)", () => {
  const orderWithoutSite = () => {
    const order = orderWithoutRequester();
    delete order.sampleOrderItems.referringSiteId;
    return order;
  };

  test("holds no save where SampleEntryReferralSiteNameRequired is on, as on Enter Order", async () => {
    await expect(
      createModifyOrderEntryValidationSchema({
        REQUESTER_REQUIRED: "false",
        SampleEntryReferralSiteNameRequired: "true",
      }).validate(orderWithoutSite()),
    ).resolves.toBeTruthy();
  });

  test("is optional where it is off", async () => {
    await expect(
      createModifyOrderEntryValidationSchema({
        SampleEntryReferralSiteNameRequired: "false",
      }).validate(orderWithoutSite()),
    ).resolves.toBeTruthy();
  });

  test("is never asked of an EQA panel, even where it is required", async () => {
    const order = orderWithoutSite();
    order.sampleOrderItems.isEQASample = true;
    await expect(
      createModifyOrderEntryValidationSchema({
        SampleEntryReferralSiteNameRequired: "true",
      }).validate(order),
    ).resolves.toBeTruthy();
  });

  test("is optional when the property is not published", async () => {
    await expect(
      createModifyOrderEntryValidationSchema(undefined).validate(
        orderWithoutSite(),
      ),
    ).resolves.toBeTruthy();
  });
});
