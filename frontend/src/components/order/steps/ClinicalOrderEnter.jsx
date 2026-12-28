import React, { useContext, useState, useEffect, useCallback } from "react";
import { useHistory, useLocation } from "react-router-dom";
import { useIntl, FormattedMessage } from "react-intl";
import { Grid, Column, Stack, Tile } from "@carbon/react";
import OrderWorkflowLayout from "../OrderWorkflowLayout";
import SaveFailureNotice, { saveFailureMessage } from "../SaveFailureNotice";
import { useOrderContext } from "../OrderContext";
import { useNewOrderReset } from "../useNewOrderReset";
import { useExternalOrder } from "../useExternalOrder";
import { eqaFieldsForCycle } from "../eqaCyclePreset";
import { eqaReceiptNoteMissing } from "../../eqa/eqaReceipt";
import EQAEnrollmentCoverageNotice from "../../eqa/EQAEnrollmentCoverageNotice";
import { describeUnmetRequirements } from "../saveRequirements";
import { orderSavedMessage } from "../orderSavedMessage";
import { ConfigurationContext, NotificationContext } from "../../layout/Layout";
import {
  AlertDialog,
  NotificationKinds,
} from "../../common/CustomNotification";
import LabNumberField from "./sections/LabNumberField";
import EqaAndNoPatientSection from "./sections/EqaAndNoPatientSection";
import ExternalOrderSection, {
  awaitingSpecimenFieldId,
} from "./sections/ExternalOrderSection";
import OrderAttachmentsSection from "./sections/OrderAttachmentsSection";
import PatientSearchSection from "./sections/PatientSearchSection";
import ProgramSection from "./sections/ProgramSection";
import ClinicalInfoSection from "./sections/ClinicalInfoSection";
import RequesterSection from "./sections/RequesterSection";
import SampleTestSection from "./sections/SampleTestSection";
import PatientMessagesSection from "./sections/PatientMessagesSection";
import {
  asksPatientMessages,
  patientHasContact,
  patientHasPhone,
  testsOfSamples,
} from "../patientMessageChoices";
import MicroOrderPreview, {
  MicroSampleCaseNote,
  useMicroOrderPreview,
} from "./sections/MicroOrderPreview";
import "../order-workflow.scss";

/** Patient fields the patient form marks inline when the server refuses them. */
const PATIENT_INLINE_FIELDS = [
  "patientProperties.nationalId",
  "patientProperties.gender",
  "patientProperties.birthDateForDisplay",
];

const WORKFLOW_TYPE = "clinical";
const WORKFLOW_PREFIX = "/order/clinical";

const ClinicalOrderEnter = () => {
  const intl = useIntl();
  const history = useHistory();
  const location = useLocation();
  const {
    orderData,
    setOrderData,
    seedOrderData,
    samples,
    setSamples,
    labNumber,
    saveOrderEntry,
    fieldErrors,
    markStepComplete,
    isReadOnly,
    isEditMode,
  } = useOrderContext();
  const { notificationVisible, setNotificationVisible, addNotification } =
    useContext(NotificationContext);

  const { configurationProperties = {} } =
    useContext(ConfigurationContext) || {};
  const patientRequired = configurationProperties.PatientRequired !== "false";
  const siteRequired =
    configurationProperties.SampleEntryReferralSiteNameRequired === "true";
  const providerRequired =
    configurationProperties.REQUESTER_REQUIRED === "true";
  const nationalIdRequired =
    configurationProperties.PATIENT_NATIONAL_ID_REQUIRED !== "false";
  const patientSexRequired =
    configurationProperties.PATIENT_SEX_REQUIRED !== "false";
  const patientAgeRequired =
    configurationProperties.PATIENT_AGE_REQUIRED !== "false";

  const isNewOrder = useNewOrderReset(WORKFLOW_PREFIX);
  const externalOrder = useExternalOrder({
    workflowType: WORKFLOW_TYPE,
    isNewOrder,
  });
  const microPreview = useMicroOrderPreview({
    samples,
    savedOrder: isReadOnly || isEditMode,
  });

  // Initialise empty — populated by the sync effect below after the mount
  // reset runs, preventing stale cross-domain lab numbers from bleeding in.
  const [localLabNumber, setLocalLabNumber] = useState("");
  const [phoneValidation, setPhoneValidation] = useState({
    primaryPhone: { body: "", status: true },
    contactPhone: { body: "", status: true },
  });

  // A caller can pre-set the EQA control, which is what makes the override a
  // recorded decision rather than something only a human click can produce:
  // the EQA worklist links straight in here with it already on, and My Cycles
  // also names the cycle whose panel arrived, so its scheme and cycle are set.
  useEffect(() => {
    if (!isNewOrder) {
      return;
    }
    const params = new URLSearchParams(location.search);
    if (params.get("eqa") !== "true") {
      return;
    }
    seedOrderData((prev) => ({
      ...prev,
      sampleOrderItems: {
        ...prev.sampleOrderItems,
        isEQASample: true,
        noPatientOverride: true,
        noPatientReasonCode: "EQA",
      },
    }));
  }, []); // eslint-disable-line react-hooks/exhaustive-deps

  const dateLocale = configurationProperties.DEFAULT_DATE_LOCALE;
  useEffect(() => {
    if (!isNewOrder || dateLocale === undefined) {
      return;
    }
    const params = new URLSearchParams(location.search);
    if (params.get("eqa") !== "true") {
      return;
    }
    eqaFieldsForCycle(params.get("cycleId"), dateLocale).then((fields) => {
      if (!fields) {
        return;
      }
      seedOrderData((prev) =>
        prev.sampleOrderItems?.isEQASample &&
        !prev.sampleOrderItems?.eqaProgramId
          ? {
              ...prev,
              sampleOrderItems: { ...prev.sampleOrderItems, ...fields },
            }
          : prev,
      );
    });
  }, [dateLocale]); // eslint-disable-line react-hooks/exhaustive-deps

  // Seed workflowType into orderData on mount (or when editing an existing order
  // that already has a workflowType — keep it so it is not reset on re-render).
  useEffect(() => {
    const current =
      orderData?.sampleOrderItems?.environmentalFields?.workflowType;
    if (current !== WORKFLOW_TYPE) {
      seedOrderData((prev) => ({
        ...prev,
        patientUpdateStatus:
          prev.patientUpdateStatus !== undefined
            ? prev.patientUpdateStatus
            : "ADD",
        sampleOrderItems: {
          ...prev.sampleOrderItems,
          environmentalFields: {
            ...prev.sampleOrderItems?.environmentalFields,
            workflowType: WORKFLOW_TYPE,
          },
        },
      }));
    }
  }, []); // eslint-disable-line react-hooks/exhaustive-deps

  // Sync local lab number when context changes (e.g., order loaded from dashboard)
  useEffect(() => {
    const contextLabNo = labNumber || orderData?.sampleOrderItems?.labNo;
    const pathMatchesWorkflow = location.pathname.startsWith(WORKFLOW_PREFIX);
    if (!pathMatchesWorkflow) return;
    if (contextLabNo && contextLabNo !== localLabNumber) {
      setLocalLabNumber(contextLabNo);
    } else if (!contextLabNo && localLabNumber) {
      setLocalLabNumber("");
    }
  }, [labNumber, orderData?.sampleOrderItems?.labNo, location.pathname]);

  // A generated lab number is a default the form set for itself, not a change
  // the user made, so it does not mark the order dirty.
  const handleLabNumberChange = useCallback(
    (newLabNo, { generated = false } = {}) => {
      setLocalLabNumber(newLabNo);
      (generated ? seedOrderData : setOrderData)((prev) => ({
        ...prev,
        sampleOrderItems: {
          ...prev.sampleOrderItems,
          labNo: newLabNo,
        },
      }));
    },
    [setOrderData, seedOrderData],
  );

  const hasPatient = !!(
    orderData?.patientProperties?.lastName ||
    orderData?.patientProperties?.nationalId
  );
  // A recorded decision, not a silent fallthrough: an order may go without a
  // patient when the user (or EQA) has said so and why.
  const noPatientOverride = Boolean(
    orderData?.sampleOrderItems?.noPatientOverride,
  );
  const hasSampleTypes = samples.some((s) => s.sampleTypeId);
  const isEqa = Boolean(orderData?.sampleOrderItems?.isEQASample);
  const patientMessageTests = testsOfSamples(samples);
  const patientValue = (field) =>
    String(orderData?.patientProperties?.[field] ?? "").trim() !== "";
  const patientFieldTarget = (fieldId) => [
    fieldId,
    "patient-edit-toggle",
    "patient-edit-details",
  ];
  const patientFieldRequirements =
    hasPatient && !isEqa
      ? [
          {
            met: !nationalIdRequired || patientValue("nationalId"),
            labelId: "order.save.requirement.nationalId",
            itemId: "order.continue.item.nationalId",
            targetId: patientFieldTarget("nationalId"),
          },
          {
            met: !patientSexRequired || patientValue("gender"),
            labelId: "order.save.requirement.patientSex",
            itemId: "order.continue.item.patientSex",
            targetId: patientFieldTarget("create_patient_gender"),
          },
          {
            met: !patientAgeRequired || patientValue("birthDateForDisplay"),
            labelId: "order.save.requirement.patientBirthDate",
            itemId: "order.continue.item.birthDate",
            targetId: patientFieldTarget("date-picker-default-id"),
          },
        ]
      : [];
  const hasProvider = Boolean(
    orderData?.sampleOrderItems?.providerPersonId ||
    orderData?.sampleOrderItems?.providerId,
  );
  // Two levels of required (FR-A7, FR-B13). Save and exit needs the save
  // level: a lab number, a patient (or the recorded no-patient decision) and
  // a sample type. Save and next needs the complete level as well: the
  // provider where the deployment requires one. The site setting only marks
  // the field (OGC-1201 K: no server validation reads it), so it never holds
  // the step. Each missing item is listed in the To continue checklist with a
  // link to its field.
  const saveRequirements = [
    {
      met: Boolean(localLabNumber),
      labelId: "order.save.requirement.labNumber",
      itemId: "order.continue.item.labNumber",
      targetId: "labNumber",
    },
    {
      met: hasPatient || noPatientOverride || isEqa || !patientRequired,
      labelId: "order.save.requirement.patient",
      itemId: "order.continue.item.patient",
      targetId: "order-patient-search-lastName",
    },
    {
      met: !isEqa || Boolean(orderData?.sampleOrderItems?.eqaProgramId),
      labelId: "order.save.requirement.eqaScheme",
      itemId: "order.continue.item.eqaScheme",
      targetId: "eqaProgramId",
    },
    {
      met: !eqaReceiptNoteMissing(orderData),
      labelId: "order.save.requirement.eqaReceiptNote",
      itemId: "order.continue.item.eqaReceiptNote",
      targetId: "eqaIntegrityNotes",
    },
    ...patientFieldRequirements,
    {
      met: hasSampleTypes,
      labelId: "order.save.requirement.sampleType",
      itemId: "order.continue.item.sampleType",
      targetId: "sampleType-0",
    },
  ];
  const completeRequirements = [
    {
      met: hasProvider || !providerRequired,
      labelId: "order.save.requirement.provider",
      itemId: "order.continue.item.provider",
      targetId: "providerName",
    },
    ...samples
      .map((sample, index) => ({ sample, index }))
      .filter(
        ({ sample }) =>
          sample.sampleTypeId &&
          !sample.tests?.length &&
          !sample.panels?.length,
      )
      .map(({ index }) => ({
        met: false,
        key: `order.continue.item.noTests-${index}`,
        itemId: "order.continue.item.noTests",
        values: { number: index + 1 },
        targetId: `testSearch-${index}`,
      })),
    ...externalOrder.awaitingSpecimen.map((item, index) => ({
      met: false,
      key: `order.continue.item.awaitingSpecimen-${index}`,
      itemId: "order.continue.item.awaitingSpecimen",
      values: { name: item.name },
      targetId: awaitingSpecimenFieldId(index),
    })),
  ];
  const canSave = saveRequirements.every((requirement) => requirement.met);
  const toContinue = [...saveRequirements, ...completeRequirements]
    .filter((requirement) => !requirement.met)
    .map((requirement) => ({
      id: requirement.key || requirement.itemId,
      label: intl.formatMessage({ id: requirement.itemId }, requirement.values),
      targetId: requirement.targetId,
    }));

  const canProceed =
    canSave &&
    completeRequirements.every((requirement) => requirement.met) &&
    Object.values(phoneValidation).every((item) => item.status !== false);

  const handleSave = async () => {
    if (!canSave) {
      addNotification({
        kind: NotificationKinds.error,
        title: intl.formatMessage({ id: "notification.title" }),
        message: describeUnmetRequirements(intl, saveRequirements),
      });
      setNotificationVisible(true);
      return false;
    }
    try {
      await saveOrderEntry();
      addNotification({
        kind: NotificationKinds.success,
        title: intl.formatMessage({ id: "notification.title" }),
        message: orderSavedMessage(
          intl,
          labNumber || orderData?.sampleOrderItems?.labNo || localLabNumber,
        ),
      });
      setNotificationVisible(true);
      return true;
    } catch (error) {
      addNotification({
        kind: NotificationKinds.error,
        title: intl.formatMessage({ id: "notification.title" }),
        message: saveFailureMessage(intl, error),
      });
      setNotificationVisible(true);
      return false;
    }
  };

  const handleSaveAndNext = async () => {
    if (!canSave) return;
    try {
      await saveOrderEntry();
      markStepComplete("enter");
      const savedLabNumber =
        labNumber || orderData?.sampleOrderItems?.labNo || "";
      history.push(
        savedLabNumber
          ? `/order/clinical/collect?order=${encodeURIComponent(savedLabNumber)}`
          : "/order/clinical/collect",
      );
    } catch (error) {
      addNotification({
        kind: NotificationKinds.error,
        title: intl.formatMessage({ id: "notification.title" }),
        message: saveFailureMessage(intl, error),
      });
      setNotificationVisible(true);
    }
  };

  if (externalOrder.holdsForm) {
    return (
      <OrderWorkflowLayout
        title="order.step.enter"
        canProceed={false}
        canSave={false}
        onSave={handleSave}
        onSaveAndNext={handleSaveAndNext}
      >
        <ExternalOrderSection externalOrder={externalOrder} />
      </OrderWorkflowLayout>
    );
  }

  return (
    <OrderWorkflowLayout
      title="order.step.enter"
      canProceed={canProceed}
      canSave={canSave}
      onSave={handleSave}
      onSaveAndNext={handleSaveAndNext}
      toContinue={toContinue}
    >
      {notificationVisible && <AlertDialog />}
      <SaveFailureNotice
        inlineFields={[
          "sampleOrderItems.labNo",
          "sampleOrderItems.eqaProgramId",
          "sampleOrderItems.eqaCycleId",
          ...PATIENT_INLINE_FIELDS,
        ]}
      />

      <Stack gap={7}>
        <ExternalOrderSection
          externalOrder={externalOrder}
          isReadOnly={isReadOnly && !isEditMode}
        />
        {/* 1. Order: the lab number, with the EQA and no-patient decisions
            (FR-B1, FR-B3). The dead Print Labels accordion is gone; labels
            print from Prepare Samples. */}
        <Tile className="order-section">
          <h4 className="section-title">
            <FormattedMessage
              id="order.labNumber"
              defaultMessage="Lab Number"
            />
          </h4>

          <Grid>
            <Column lg={12} md={6} sm={4}>
              <LabNumberField
                value={localLabNumber}
                onLabNumberChange={handleLabNumberChange}
                disabled={isReadOnly && !isEditMode}
                autoGenerate={isNewOrder && !externalOrder.labNo}
                invalid={Boolean(fieldErrors?.["sampleOrderItems.labNo"])}
                invalidText={fieldErrors?.["sampleOrderItems.labNo"]}
              />
            </Column>
          </Grid>
        </Tile>

        {/* AL and W: the two adjacent decisions — EQA, and no patient. */}
        <EqaAndNoPatientSection
          orderData={orderData}
          setOrderData={setOrderData}
          isReadOnly={isReadOnly && !isEditMode}
          patientRequired={patientRequired}
          fieldErrors={fieldErrors}
        />

        {/* 2. Patient. A proficiency sample has none (OGC-1483). */}
        {!isEqa && (
          <PatientSearchSection
            orderData={orderData}
            setOrderData={setOrderData}
            setPhoneValidation={setPhoneValidation}
            isReadOnly={isReadOnly && !isEditMode}
            required={patientRequired && !noPatientOverride}
            fieldErrors={fieldErrors}
          />
        )}

        {/* 3. Requester, before the request details, as on the paper form */}
        <RequesterSection
          orderData={orderData}
          setOrderData={setOrderData}
          seedOrderData={seedOrderData}
          isReadOnly={isReadOnly && !isEditMode}
          workflowType={WORKFLOW_TYPE}
          siteRequired={siteRequired}
          providerRequired={providerRequired}
          restoreRemembered={isNewOrder && !externalOrder.loaded}
        />

        {/* 4. Request details: program, then clinical information */}
        <ProgramSection
          orderData={orderData}
          setOrderData={setOrderData}
          seedOrderData={seedOrderData}
          isReadOnly={isReadOnly && !isEditMode}
          domain="CLINICAL"
        />

        <ClinicalInfoSection
          orderData={orderData}
          setOrderData={setOrderData}
          isReadOnly={isReadOnly && !isEditMode}
        />

        {/* 5. Tests */}
        {isEqa && (
          <EQAEnrollmentCoverageNotice
            enrollmentId={orderData?.sampleOrderItems?.eqaProgramId}
            samples={samples}
          />
        )}
        <SampleTestSection
          samples={samples}
          setSamples={setSamples}
          orderData={orderData}
          setOrderData={setOrderData}
          isReadOnly={isReadOnly && !isEditMode}
          workflowType={WORKFLOW_TYPE}
          renderSampleNote={(index) => (
            <MicroSampleCaseNote preview={microPreview} sampleIndex={index} />
          )}
        />
        <MicroOrderPreview preview={microPreview} />
        {asksPatientMessages(orderData, WORKFLOW_TYPE) &&
          patientMessageTests.length > 0 && (
            <Tile className="order-section">
              <PatientMessagesSection
                tests={patientMessageTests}
                choices={orderData?.patientMessageChoices || []}
                onChange={(patientMessageChoices) =>
                  setOrderData((prev) => ({ ...prev, patientMessageChoices }))
                }
                hasContact={patientHasContact(orderData?.patientProperties)}
                hasPhone={patientHasPhone(orderData?.patientProperties)}
                isReadOnly={isReadOnly && !isEditMode}
              />
            </Tile>
          )}
        {/* T: order attachments existed on the legacy screen with an
            unchanged REST API; only the new lanes had no way in. */}
        <OrderAttachmentsSection
          labNumber={localLabNumber}
          isReadOnly={isReadOnly && !isEditMode}
        />
      </Stack>
    </OrderWorkflowLayout>
  );
};

export default ClinicalOrderEnter;
