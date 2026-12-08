import * as Yup from "yup";

// Requester first/last name follow the same REQUESTER_REQUIRED switch as order
// entry (#4003): AddOrder marks the fields with * only when it is on, and an
// order saved without a requester must stay editable. The referring site
// follows SampleEntryReferralSiteNameRequired the same way: Enter Order saves
// an order without a site (an EQA panel has none), so Modify Order asks for one
// only where the deployment requires it, and never of an EQA panel, whose
// sender is its scheme (OGC-1239).
const createModifyOrderEntryValidationSchema = (
  configurationProperties = {},
) => {
  const requesterRequired =
    configurationProperties.REQUESTER_REQUIRED === "true";
  const siteRequired =
    configurationProperties.SampleEntryReferralSiteNameRequired === "true";
  return Yup.object().shape({
    sampleOrderItems: Yup.object()
      .shape({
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
      })
      .test(
        "referringSiteName",
        "Referring Site is required",
        function (value) {
          const { referringSiteName, referringSiteId, isEQASample } =
            value || {};
          return (
            !siteRequired ||
            isEQASample === true ||
            !!referringSiteName ||
            !!referringSiteId
          );
        },
      ),
  });
};

export default createModifyOrderEntryValidationSchema;
