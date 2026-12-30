import * as Yup from "yup";

// Requester first/last name follow the same REQUESTER_REQUIRED switch as order
// entry (#4003): AddOrder marks the fields with * only when it is on, and an
// order saved without a requester must stay editable. The referring site
// follows Enter Order, where SampleEntryReferralSiteNameRequired only marks the
// field (OGC-1201 K): Enter saves an order without a site, so Modify Order
// holds no save for one either, and every order Enter saved stays editable
// (OGC-1239).
const createModifyOrderEntryValidationSchema = (
  configurationProperties = {},
) => {
  const requesterRequired =
    configurationProperties.REQUESTER_REQUIRED === "true";
  return Yup.object().shape({
    sampleOrderItems: Yup.object().shape({
      labNo: Yup.string().required("Sample Lab Number is required"),
      referringSiteName: Yup.string(),
      referringSiteId: Yup.string(),
      providerLastName: requesterRequired
        ? Yup.string().required("Requester Last Name is required")
        : Yup.string(),
      providerFirstName: requesterRequired
        ? Yup.string().required("Requester First Name is required")
        : Yup.string(),
      providerEmail: Yup.string().email("Invalid Email"),
    }),
  });
};

export default createModifyOrderEntryValidationSchema;
