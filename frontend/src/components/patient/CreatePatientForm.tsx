import React, { useState, useRef, useEffect, useContext } from "react";
import { FormattedMessage, injectIntl, useIntl } from "react-intl";
import { useHistory } from "react-router-dom";
import "../Style.css";
import {
  getFromOpenElisServer,
  postToOpenElisServerJsonResponse,
  resolveApiErrorMessage,
} from "../utils/Utils";
import { nationalityList } from "../data/countries";
import format from "date-fns/format";
import {
  differenceInYears,
  differenceInMonths,
  differenceInDays,
  addYears,
  addMonths,
  subDays,
  subMonths,
} from "date-fns";

import {
  Heading,
  Form,
  FormLabel,
  Button,
  Section,
  Accordion,
  AccordionItem,
  Grid,
  Column,
  Toggle,
  InlineNotification,
} from "@carbon/react";

import { Formik } from "formik";
import CreatePatientFormValues from "../formModel/innitialValues/CreatePatientFormValues";
import PatientFormObserver from "./PatientFormObserver";
import { AlertDialog, NotificationKinds } from "../common/CustomNotification";
import { NotificationContext, ConfigurationContext } from "../layout/Layout";
import { createPatientValidationSchema } from "../formModel/validationSchema/CreatePatientValidationShema";
import type { AddressHierarchyLevel, PatientRecord, Nullable } from "./types";
import { labNow } from "../utils/labClock";
import { defaultPatientLayout } from "./layout/defaultLayout";
import { SectionRenderer } from "./layout/PatientLayoutRenderer";
import {
  PatientFormContextProvider,
  type PatientFormContextValue,
} from "./layout/PatientFormContext";

type ConfigurationItem = {
  id?: string;
  value?: string;
  name?: string;
  label?: string;
  [key: string]: unknown;
};

interface CreatePatientFormProps {
  selectedPatient?: PatientRecord;
  orderFormValues?: {
    patientProperties?: PatientRecord;
    [key: string]: unknown;
  };
  setOrderFormValues?: React.Dispatch<
    React.SetStateAction<Record<string, unknown>>
  >;
  /** Writes the form into the order without marking it changed (see PatientFormObserver). */
  hydrateOrderFormValues?: React.Dispatch<
    React.SetStateAction<Record<string, unknown>>
  >;
  showActionsButton?: boolean;
  showPatientSearch?: boolean;
  /** False when the host screen already renders the notification toasts. */
  renderNotifications?: boolean;
  [key: string]: unknown;
}

interface InitialFormValuesOptions {
  base: PatientRecord;
  defaultNationality: string;
  selectedPatient?: PatientRecord;
  orderFormValues?: CreatePatientFormProps["orderFormValues"];
  dateLocale?: string;
}

const configuredText = (value: unknown, fallback: string) =>
  typeof value === "string" && value.trim() ? value : fallback;

// Captured once at mount and frozen for Formik's initialValues. The parent
// remounts CreatePatientForm via a `key` prop when selectedPatient changes,
// so mount-time capture is the right re-init boundary — no enableReinitialize
// needed, and writes to Formik state after mount no longer clobber user input.
const buildInitialFormValues = ({
  base,
  defaultNationality,
  selectedPatient,
  orderFormValues,
  dateLocale,
}: InitialFormValuesOptions): PatientRecord => {
  const seed = defaultNationality
    ? { ...base, nationality: defaultNationality }
    : { ...base };

  const withAgeParts = (values) => {
    const ageParts = computeAgePartsFromDob(
      values.birthDateForDisplay,
      dateLocale,
    );
    return { ...values, ...ageParts };
  };

  if (selectedPatient?.patientPK) {
    const flattenedAddressHierarchy: Record<string, string> = {};
    if (selectedPatient.addressHierarchy) {
      Object.entries(selectedPatient.addressHierarchy).forEach(([k, v]) => {
        flattenedAddressHierarchy[k] = v || "";
      });
    }
    return withAgeParts({
      ...seed,
      ...selectedPatient,
      ...flattenedAddressHierarchy,
      patientContact: {
        ...seed.patientContact,
        ...(selectedPatient.patientContact || {}),
        person: {
          ...seed.patientContact.person,
          ...(selectedPatient.patientContact?.person || {}),
        },
      },
      // `selectedPatient.photo` is pre-fetched by usePatientDetails. Pass it
      // through rather than resetting to "" and then refetching on mount.
      photo: selectedPatient.photo || "",
      patientUpdateStatus: "NO_ACTION",
    });
  }

  const fromOrder = orderFormValues?.patientProperties;
  if (fromOrder && (fromOrder.firstName !== "" || fromOrder.guid !== "")) {
    const flattenedAddressHierarchy: Record<string, string> = {};
    if (fromOrder.addressHierarchy) {
      Object.entries(fromOrder.addressHierarchy).forEach(([k, v]) => {
        flattenedAddressHierarchy[k] = v || "";
      });
    }
    return withAgeParts({
      ...seed,
      ...fromOrder,
      ...flattenedAddressHierarchy,
    });
  }

  return seed;
};

export const computeDobFromFormatter = (
  { years, months, days }: { years?: string; months?: string; days?: string },
  dateLocale?: string,
) => {
  // Take the whole years and months off in one step so the day stays inside
  // a shorter month (31 March - 1 month = 28 February), then the days.
  const totalMonths = (Number(years) || 0) * 12 + (Number(months) || 0);
  const pastDate = subDays(subMonths(labNow(), totalMonths), Number(days) || 0);
  return format(pastDate, dateLocale === "fr-FR" ? "dd/MM/yyyy" : "MM/dd/yyyy");
};

// Derive {years, months, days} from a displayed DOB string. Returns empty
// strings for an absent or unparseable DOB so the field defaults remain
// blank rather than "NaN".
const computeAgePartsFromDob = (dob?: string, dateLocale?: string) => {
  if (!dob || dob === "") return { years: "", months: "", days: "" };
  const parts = dob.split("/");
  if (parts.length !== 3) return { years: "", months: "", days: "" };
  let yy;
  let mm;
  let dd;
  if (dateLocale === "fr-FR") {
    yy = parseInt(parts[2]);
    mm = parseInt(parts[1]);
    dd = parseInt(parts[0]);
  } else {
    yy = parseInt(parts[2]);
    mm = parseInt(parts[0]);
    dd = parseInt(parts[1]);
  }
  const birthDate = new Date(mm + "/" + dd + "/" + yy);
  if (Number.isNaN(birthDate.getTime())) {
    return { years: "", months: "", days: "" };
  }
  const now = labNow();
  if (birthDate > now) return { years: "", months: "", days: "" };
  const years = differenceInYears(now, birthDate);
  const months = differenceInMonths(now, addYears(birthDate, years));
  const days = differenceInDays(
    now,
    addMonths(addYears(birthDate, years), months),
  );
  return { years, months, days };
};

function CreatePatientForm(props: CreatePatientFormProps) {
  const componentMounted = useRef(false);
  const history = useHistory();

  const { notificationVisible, setNotificationVisible, addNotification } =
    useContext(NotificationContext);
  const { configurationProperties } = useContext(ConfigurationContext);

  const intl = useIntl();
  const validationText = (message) =>
    message && intl.messages?.[message]
      ? intl.formatMessage({ id: message })
      : message;
  const aliasLabel = configuredText(
    configurationProperties.PATIENT_ALIAS_LABEL,
    intl.formatMessage({ id: "patient.alias", defaultMessage: "Alias" }),
  );
  const validationSchema = createPatientValidationSchema(
    configurationProperties,
  );

  const defaultNationality =
    configurationProperties.DEFAULT_NATIONALITY &&
    nationalityList.some(
      (n) => n.value === configurationProperties.DEFAULT_NATIONALITY,
    )
      ? configurationProperties.DEFAULT_NATIONALITY
      : "";

  // Frozen at mount. CreatePatientForm is keyed on selectedPatient.patientPK
  // in the parent so a different patient remounts the form rather than
  // reinitializing Formik — that means writes to Formik state after mount
  // (photo arrival, hierarchy defaults, DOB derivation) no longer race
  // against user typing.
  const [initialValues] = useState(() =>
    buildInitialFormValues({
      base: CreatePatientFormValues,
      defaultNationality,
      selectedPatient: props.selectedPatient,
      orderFormValues: props.orderFormValues,
      dateLocale: configurationProperties.DEFAULT_DATE_LOCALE,
    }),
  );
  // Bridge so async callbacks (photo fetch, hierarchy defaults) can write
  // into Formik state without going through `initialValues`. Set via
  // <Formik innerRef={formikRef}>.
  const formikRef =
    useRef<
      Nullable<{ setFieldValue: (field: string, value: unknown) => void }>
    >(null);
  const [healthRegions, setHealthRegions] = useState<ConfigurationItem[]>([]);
  const [healthDistricts, setHealthDistricts] = useState<ConfigurationItem[]>(
    [],
  );
  const [addressHierarchyLevels, setAddressHierarchyLevels] = useState<
    AddressHierarchyLevel[]
  >([]);
  const [addressHierarchyValues, setAddressHierarchyValues] = useState<
    Record<string, AddressHierarchyLevel[]>
  >({});
  const [addressHierarchyInitialized, setAddressHierarchyInitialized] =
    useState(null); // Track which patient's hierarchy is initialized
  const [educationList, setEducationList] = useState<ConfigurationItem[]>([]);
  const [maritalStatuses, setMaritalStatuses] = useState<ConfigurationItem[]>(
    [],
  );
  const [, setDiseaseProgrammes] = useState<ConfigurationItem[]>([]);
  const [formAction, setFormAction] = useState("ADD");
  // Read-only-by-default for existing patients. The Edit toggle flips this
  // on; saving flips it back. The parent keys this component on patientPK,
  // so loading a different patient remounts (no need for a separate reset).
  const [isEditing, setIsEditing] = useState(false);
  const [staleSave, setStaleSave] = useState<string | null>(null);
  const isExistingPatient = !!props.selectedPatient?.patientPK;
  const isReadOnly = isExistingPatient && !isEditing;
  const [phoneValidation, setPhoneValidation] = useState({
    primaryPhone: { body: "", status: true },
    contactPhone: { body: "", status: true },
  });
  const [saveAttempted, setSaveAttempted] = useState(false);

  const handlePhotoChange = (photo, setFieldValue) => {
    if (setFieldValue) {
      setFieldValue("photo", photo);
    }
  };

  const handleDatePickerChange = (
    setFieldValue,
    date,
    values,
    validateForm,
  ) => {
    const ageParts = computeAgePartsFromDob(
      date,
      configurationProperties.DEFAULT_DATE_LOCALE,
    );
    setFieldValue("birthDateForDisplay", date, false);
    setFieldValue("years", ageParts.years, false);
    setFieldValue("months", ageParts.months, false);
    setFieldValue("days", ageParts.days, false);
    if (saveAttempted && validateForm) {
      validateForm({ ...values, birthDateForDisplay: date, ...ageParts });
    }
  };

  // Single age-part change handler. Years/months/days live in Formik state;
  // typing into any of them writes that field and re-derives birthDateForDisplay
  // from the trio. Other parts remain whatever the user already typed.
  const handleAgePartChange = (
    field,
    e,
    values,
    setFieldValue,
    validateForm,
  ) => {
    e.stopPropagation();
    const next = Math.max(0, Number(e.target.value));
    const dob = computeDobFromFormatter(
      {
        years: field === "years" ? next : values.years || 0,
        months: field === "months" ? next : values.months || 0,
        days: field === "days" ? next : values.days || 0,
      },
      configurationProperties.DEFAULT_DATE_LOCALE,
    );
    setFieldValue(field, next, false);
    setFieldValue("birthDateForDisplay", dob, false);
    if (saveAttempted && validateForm) {
      validateForm({ ...values, [field]: next, birthDateForDisplay: dob });
    }
  };
  const handleRegionSelection = (e, values) => {
    const patient = values;
    patient.healthDistrict = "";
    const { value } = e.target;
    getFromOpenElisServer(
      "/rest/health-districts-for-region?regionId=" + value,
      fetchHeathDistricts,
    );
  };

  const handleAddressHierarchySelection = (
    levelIndex,
    selectedId,
    setFieldValue,
  ) => {
    // Clear all child levels
    const clearedValues = { ...addressHierarchyValues };
    for (let i = levelIndex + 1; i < addressHierarchyLevels.length; i++) {
      clearedValues[i] = [];
      setFieldValue(`addressHierarchy_${i}`, "");
    }
    setAddressHierarchyValues(clearedValues);

    // Fetch children for the selected value
    if (selectedId && levelIndex < addressHierarchyLevels.length - 1) {
      getFromOpenElisServer(
        `/rest/address-hierarchy/children?parentId=${selectedId}`,
        (children) => {
          if (componentMounted.current) {
            setAddressHierarchyValues((prev) => ({
              ...prev,
              [levelIndex + 1]: children,
            }));
          }
        },
      );
    }
  };

  /**
   * Handle address selection from the search component.
   * Auto-populates all hierarchy level fields and fetches child options for each level.
   */
  const handleAddressSearchSelect = (hierarchyLevels, setFieldValue) => {
    if (!hierarchyLevels || hierarchyLevels.length === 0) return;

    // Set field values for each level
    hierarchyLevels.forEach((level) => {
      const levelIndex = level.level - 1; // Convert 1-based to 0-based index
      setFieldValue(`addressHierarchy_${levelIndex}`, level.id);

      // For backward compatibility
      if (levelIndex === 0) {
        setFieldValue("healthRegion", level.id);
      } else if (levelIndex === 1) {
        setFieldValue("healthDistrict", level.id);
      }
    });

    // Fetch child options for each level to populate the dropdowns
    const fetchChildrenForLevels = (levelIndex) => {
      if (levelIndex >= hierarchyLevels.length) return;

      const level = hierarchyLevels[levelIndex];
      const nextLevelIndex = levelIndex + 1;

      // Fetch children for next dropdown
      if (nextLevelIndex < addressHierarchyLevels.length) {
        getFromOpenElisServer(
          `/rest/address-hierarchy/children?parentId=${level.id}`,
          (children) => {
            if (componentMounted.current && children) {
              setAddressHierarchyValues((prev) => ({
                ...prev,
                [nextLevelIndex]: children,
              }));
              // Continue to next level
              fetchChildrenForLevels(nextLevelIndex);
            }
          },
        );
      }
    };

    // Start from the first level to populate all dropdowns
    fetchChildrenForLevels(0);
  };

  const fetchAddressHierarchyLevels = (levels) => {
    if (componentMounted.current && levels && levels.length > 0) {
      setAddressHierarchyLevels(levels);
      // Fetch top level values
      getFromOpenElisServer(`/rest/address-hierarchy/level/1`, (values) => {
        if (componentMounted.current) {
          setAddressHierarchyValues({ 0: values });
          // Also populate healthRegions for backward compatibility
          setHealthRegions(Array.isArray(values) ? values : []);

          // Check if any level has defaults configured
          const hasDefaults = levels.some((lvl) => lvl.defaultId);

          // Apply defaults for new patients only
          if (!props.selectedPatient?.patientPK && hasDefaults) {
            applyAddressHierarchyDefaults(levels);
          }
        }
      });
    }
  };

  const applyAddressHierarchyDefaults = (levels) => {
    // Build the defaults object and fetch child values for each level
    const defaults = {};
    const fetchChildrenForDefaultLevel = (levelIndex) => {
      if (levelIndex >= levels.length) {
        // All defaults applied, flush them into Formik via the bridged ref.
        if (Object.keys(defaults).length > 0 && formikRef.current) {
          Object.entries(defaults).forEach(([key, value]) => {
            formikRef.current.setFieldValue(key, value);
          });
        }
        return;
      }

      const level = levels[levelIndex];
      if (level.defaultId) {
        defaults[`addressHierarchy_${levelIndex}`] = level.defaultId;

        // Fetch children for next level if this level has a default
        if (levelIndex < levels.length - 1) {
          getFromOpenElisServer(
            `/rest/address-hierarchy/children?parentId=${level.defaultId}`,
            (children) => {
              if (componentMounted.current && children) {
                setAddressHierarchyValues((prev) => ({
                  ...prev,
                  [levelIndex + 1]: children,
                }));
                fetchChildrenForDefaultLevel(levelIndex + 1);
              }
            },
          );
        } else {
          fetchChildrenForDefaultLevel(levelIndex + 1);
        }
      } else {
        // No default for this level, stop cascading
        if (Object.keys(defaults).length > 0 && formikRef.current) {
          Object.entries(defaults).forEach(([key, value]) => {
            formikRef.current.setFieldValue(key, value);
          });
        }
      }
    };

    fetchChildrenForDefaultLevel(0);
  };

  const getAddressLevelLabel = (level) =>
    level.displayKey
      ? intl.formatMessage({
          id: level.displayKey,
          defaultMessage: level.typeName,
        })
      : level.typeName;

  const getAddressLevelIndex = (level) => {
    const index = addressHierarchyLevels.findIndex(
      (configuredLevel) => configuredLevel.level === level.level,
    );
    return index >= 0 ? index : level.level - 1;
  };

  const getAddressRenderLevels = () =>
    [...addressHierarchyLevels].sort((left, right) => {
      const leftOrder = left.sortOrder ?? left.level;
      const rightOrder = right.sortOrder ?? right.level;
      if (leftOrder !== rightOrder) {
        return leftOrder - rightOrder;
      }
      return left.level - right.level;
    });

  const handlePhoneValidation = (e) => {
    const { id, value } = e.target;
    getFromOpenElisServer(
      "/rest/PhoneNumberValidationProvider?fieldId=patientPhone&value=" +
        encodeURIComponent(value),
      (resp) => {
        const validation = { ...phoneValidation };
        validation[id] = resp;
        setPhoneValidation(validation);
      },
    );
  };

  useEffect(() => {
    if (typeof props.setPhoneValidation === "function") {
      props.setPhoneValidation(phoneValidation);
    }
  }, [phoneValidation]);
  // Reject characters that don't match the configured name regex BEFORE the
  // change bubbles to Formik's form-level onChange. Mutating
  // event.target.value to the last accepted value lets the form-level
  // handler write the cleaned value back to Formik in the same event tick.
  // The "last accepted value" is whatever Formik currently holds for the
  // field — no parallel `prev*Name` mirror needed.
  //
  // Empty is always allowed (the user clearing the field). The configured
  // name regex is `^[A-Za-z...]+$` which requires at least one character,
  // but rejecting a clear would be hostile UX.
  const blockInvalidName = (regexSource, currentValue) => (event) => {
    if (event.target.value === "") return;
    const regex = new RegExp(regexSource, "iu");
    if (!regex.test(event.target.value)) {
      event.target.value = currentValue || "";
    }
  };

  function fetchHealthDistrictsCallback(res) {
    setHealthDistricts(Array.isArray(res) ? res : []);
  }

  // Edit-flow side effects: fetch health-districts cascade for the patient's
  // region, derive the years/months/days display state, and stream the
  // photo into Formik when it arrives. The form's initial Formik values
  // were already seeded from `selectedPatient` at mount via
  // buildInitialFormValues; this effect only owns post-mount fetches.
  useEffect(() => {
    if (!props.selectedPatient?.patientPK) return;

    if (props.selectedPatient.healthRegion != null) {
      getFromOpenElisServer(
        "/rest/health-districts-for-region?regionId=" +
          props.selectedPatient.healthRegion,
        fetchHealthDistrictsCallback,
      );
    } else {
      setHealthDistricts([]);
    }

    setFormAction("NO_ACTION");
    // Photo arrives via usePatientDetails → selectedPatient.photo →
    // buildInitialFormValues. No separate fetch from the form is needed.
  }, [props.selectedPatient?.patientPK]);

  useEffect(() => {
    componentMounted.current = true;
    getFromOpenElisServer(
      "/rest/displayList/PATIENT_HEALTH_REGIONS",
      fetchHeathRegions,
    );
    getFromOpenElisServer(
      "/rest/displayList/PATIENT_EDUCATION",
      fetchEducationList,
    );
    getFromOpenElisServer(
      "/rest/displayList/PATIENT_MARITAL_STATUS",
      fetchMaritalStatuses,
    );
    getFromOpenElisServer(
      "/rest/displayList/PATIENT_DISEASE_PROGRAMME",
      (list) => {
        if (componentMounted.current) {
          setDiseaseProgrammes(list || []);
        }
      },
    );
    return () => {
      componentMounted.current = false;
    };
  }, []);

  // Fetch address hierarchy levels when configurationProperties changes
  useEffect(() => {
    if (
      configurationProperties.USE_NEW_ADDRESS_HIERARCHY === "true" &&
      componentMounted.current
    ) {
      getFromOpenElisServer(
        "/rest/address-hierarchy/levels",
        fetchAddressHierarchyLevels,
      );
    }
  }, [configurationProperties.USE_NEW_ADDRESS_HIERARCHY]);

  // Initialize address hierarchy values when editing a patient
  useEffect(() => {
    const patientPK = props.selectedPatient?.patientPK;
    const addressHierarchy = props.selectedPatient?.addressHierarchy;

    // Skip if already initialized for this patient
    if (addressHierarchyInitialized === patientPK) {
      return;
    }

    if (
      configurationProperties.USE_NEW_ADDRESS_HIERARCHY === "true" &&
      patientPK &&
      addressHierarchy &&
      Object.keys(addressHierarchy).length > 0 &&
      addressHierarchyLevels.length > 0 &&
      addressHierarchyValues[0] &&
      addressHierarchyValues[0].length > 0
    ) {
      // Mark as initialized for this patient to prevent re-running
      setAddressHierarchyInitialized(patientPK);

      // For each saved level, fetch the children to populate the next dropdown
      const fetchChildrenForLevel = (levelIndex) => {
        if (levelIndex >= addressHierarchyLevels.length - 1) {
          return;
        }
        const value = addressHierarchy[`addressHierarchy_${levelIndex}`];
        if (value) {
          getFromOpenElisServer(
            `/rest/address-hierarchy/children?parentId=${value}`,
            (children) => {
              if (componentMounted.current && children) {
                setAddressHierarchyValues((prev) => ({
                  ...prev,
                  [levelIndex + 1]: children,
                }));
                // Continue to next level after state update
                setTimeout(() => {
                  fetchChildrenForLevel(levelIndex + 1);
                }, 100);
              }
            },
          );
        }
      };

      fetchChildrenForLevel(0);
    }
  }, [
    props.selectedPatient?.patientPK,
    props.selectedPatient?.addressHierarchy,
    addressHierarchyLevels,
    addressHierarchyValues[0],
    configurationProperties.USE_NEW_ADDRESS_HIERARCHY,
    addressHierarchyInitialized,
  ]);

  const fetchHeathRegions = (regions) => {
    if (componentMounted.current) {
      setHealthRegions(Array.isArray(regions) ? regions : []);
    }
  };

  const accessionNumberValidationResponse = (res, numberType, numberValue) => {
    let error;
    // Suppress the "already in use" notification when the patient hasn't
    // actually changed the id since loading — a freshly-loaded patient
    // legitimately matches its own existing record. Read current Formik
    // values via the bridge ref to avoid mirroring nationalId/subjectNumber
    // into local state.
    const currentValues = formikRef.current?.values || {};
    if (
      res.status === false &&
      (props.selectedPatient.nationalId !== currentValues.nationalId ||
        props.selectedPatient.subjectNumber !== currentValues.subjectNumber)
    ) {
      setNotificationVisible(true);
      addNotification({
        kind: NotificationKinds.error,
        title: intl.formatMessage({ id: "notification.title" }),
        message: numberType + ":" + numberValue + " Already in use",
      });
      error = "duplicate";
    }
    return error;
  };

  const handleSubjectNoValidation = async (
    numberType,
    fieldId,
    numberValue,
  ) => {
    let error;
    if (numberValue !== "") {
      error = getFromOpenElisServer(
        `/rest/subjectNumberValidationProvider?fieldId=${fieldId}&numberType=${numberType}&subjectNumber=${numberValue}`,
        (response) =>
          accessionNumberValidationResponse(response, numberType, numberValue),
      );
    }
    return error;
  };

  const fetchMaritalStatuses = (statuses) => {
    if (componentMounted.current) {
      setMaritalStatuses(Array.isArray(statuses) ? statuses : []);
    }
  };

  const fetchEducationList = (eductationList) => {
    if (componentMounted.current) {
      setEducationList(Array.isArray(eductationList) ? eductationList : []);
    }
  };

  const fetchHeathDistricts = (districts) => {
    setHealthDistricts(Array.isArray(districts) ? districts : []);
  };

  const handleSubmit = (values, formikBag) => {
    // Strip display-only age parts before they reach the wire — the backend
    // only knows birthDateForDisplay.
    const payload = { ...values };
    delete payload.years;
    delete payload.months;
    delete payload.days;

    postToOpenElisServerJsonResponse(
      "/rest/PatientManagement",
      JSON.stringify(payload),
      (response) => {
        setNotificationVisible(true);
        formikBag.setSubmitting(false);

        const isSuccess = !response?.error && !(response?.statusCode >= 400);
        if (isSuccess) {
          addNotification({
            title: intl.formatMessage({ id: "notification.title" }),
            message: intl.formatMessage({ id: "success.save.patient" }),
            kind: NotificationKinds.success,
          });
          // Reseed Formik so `dirty` clears, then drop edit mode so the
          // form re-locks. Same-URL history.push wouldn't remount the
          // component, so this is the only way the saved state shows.
          // The versions the save produced replace the loaded ones, or the
          // next save from this screen would be refused as stale.
          setSaveAttempted(false);
          formikBag.resetForm({
            values: {
              ...values,
              patientLastUpdated:
                response?.patientLastUpdated ?? values.patientLastUpdated,
              personLastUpdated:
                response?.personLastUpdated ?? values.personLastUpdated,
            },
          });
          setIsEditing(false);
          const savedId =
            props.selectedPatient?.patientPK ||
            response?.patientId ||
            response?.patientPK;
          history.push(
            savedId ? `/PatientManagement/${savedId}` : "/PatientManagement",
          );
          return;
        }

        if (
          response?.statusCode === 409 &&
          response?.messageKey === "error.patient.staleSave"
        ) {
          setNotificationVisible(false);
          setStaleSave(
            resolveApiErrorMessage(intl, response, "error.save.patient"),
          );
          return;
        }
        // Surface the backend's actual error message rather than a generic
        // "save failed" — recognises messageKey/errorKey for i18n, plain
        // message/error strings, and Spring fieldErrors arrays.
        const message = resolveApiErrorMessage(
          intl,
          response,
          "error.save.patient",
        );
        addNotification({
          title: intl.formatMessage({ id: "notification.title" }),
          message,
          kind: NotificationKinds.error,
        });
      },
    );
  };

  const mergedIntoLabel =
    props.selectedPatient?.mergedIntoNationalId ||
    props.selectedPatient?.mergedIntoPatientId;

  // An order screen shows the shared notifications itself; a second dialog
  // here showed every message twice.
  const embeddedInOrder = Boolean(props.orderFormValues);

  // OGC-1144 slice 1: the form shape is now data. Today's layout mirrors the
  // former inline JSX bit-for-bit; later slices will persist admin edits of
  // this same object. Pure derivation from config — safe to recompute every
  // render (cheap, no state).
  const layout = defaultPatientLayout(configurationProperties);
  const sectionById = (id: string) => layout.sections.find((s) => s.id === id)!;
  const identitySection = sectionById("identity");
  const emergencyContactSection = sectionById("emergencyContact");
  const additionalInfoSection = sectionById("additionalInfo");
  const identificationDocumentsSection = sectionById("identificationDocuments");

  const formContextValue: PatientFormContextValue = {
    configurationProperties,
    selectedPatient: props.selectedPatient,
    parentDisabled: !!props.disabled,
    isReadOnly,
    propError: props.error as PatientFormContextValue["propError"],
    validationText,
    blockInvalidName,
    aliasLabel,
    handleSubjectNoValidation,
    handlePhotoChange,
    handleDatePickerChange,
    handleAgePartChange,
    phoneValidation,
    handlePhoneValidation,
    healthRegions,
    healthDistricts,
    handleRegionSelection,
    addressHierarchyLevels,
    addressHierarchyValues,
    handleAddressHierarchySelection,
    handleAddressSearchSelect,
    getAddressLevelLabel,
    getAddressLevelIndex,
    getAddressRenderLevels,
    educationList,
    maritalStatuses,
    defaultNationality,
  };

  return (
    <>
      {notificationVisible === true &&
      !embeddedInOrder &&
      props.renderNotifications !== false ? (
        <AlertDialog />
      ) : (
        ""
      )}
      {props.selectedPatient?.isMerged === true && (
        <InlineNotification
          kind="warning"
          lowContrast
          hideCloseButton
          title={intl.formatMessage({
            id: "patient.merged.banner.title",
            defaultMessage: "This patient record was merged",
          })}
          subtitle={
            mergedIntoLabel
              ? intl.formatMessage(
                  {
                    id: "patient.merged.banner.subtitle",
                    defaultMessage:
                      "Active records are kept on Patient {target}.",
                  },
                  { target: mergedIntoLabel },
                )
              : intl.formatMessage({
                  id: "patient.merged.banner.subtitle.noTarget",
                  defaultMessage:
                    "This record has been merged into another patient.",
                })
          }
        />
      )}
      <PatientFormContextProvider value={formContextValue}>
        <Formik
          initialValues={initialValues}
          innerRef={formikRef}
          validationSchema={validationSchema}
          validateOnChange={saveAttempted}
          validateOnBlur={true}
          onSubmit={handleSubmit}
        >
          {({
            resetForm,
            handleChange,
            handleBlur,
            submitForm,
            isSubmitting,
          }) => (
            <Form
              onSubmit={(e) => e.preventDefault()}
              onChange={handleChange}
              onBlur={handleBlur}
            >
              {props.orderFormValues && (
                <PatientFormObserver
                  orderFormValues={props.orderFormValues}
                  setOrderFormValues={props.setOrderFormValues}
                  hydrateOrderFormValues={props.hydrateOrderFormValues}
                  formAction={formAction}
                  selectedPatient={props.selectedPatient}
                />
              )}
              {/* Heading + Edit toggle live OUTSIDE the disabled fieldset so the
                toggle stays clickable when the form is read-only.
                The Toggle must also be OUTSIDE FormLabel — FormLabel renders
                as <label>, which captures clicks and redirects them to its
                associated form control, preventing the Toggle from flipping. */}
              <Grid>
                <Column lg={16} md={8} sm={4}>
                  <div
                    style={{
                      display: "flex",
                      alignItems: "center",
                      gap: "1rem",
                    }}
                  >
                    <FormLabel>
                      <Section>
                        <Section>
                          <Section>
                            <Heading>
                              <FormattedMessage id="patient.label.info" />
                            </Heading>
                          </Section>
                        </Section>
                      </Section>
                    </FormLabel>
                    {isExistingPatient && (
                      <Toggle
                        id="patient-edit-toggle"
                        size="sm"
                        labelText=""
                        labelA={intl.formatMessage({
                          id: "label.button.edit",
                          defaultMessage: "Edit",
                        })}
                        labelB={intl.formatMessage({
                          id: "label.editing",
                          defaultMessage: "Editing",
                        })}
                        toggled={isEditing}
                        onToggle={(checked) => setIsEditing(checked)}
                      />
                    )}
                  </div>
                </Column>
              </Grid>
              {/* Outer fieldset handles only the explicit `props.disabled` case
                (parent locks the whole form, accordions included). Read-only
                mode (toggle off for an existing patient) is applied via inner
                fieldsets — placed inside each AccordionItem and around the
                pre-accordion section — so the accordion headers themselves
                remain clickable and users can still expand sections to view
                the data. */}
              <fieldset disabled={!!props.disabled} className="fieldset-reset">
                <Grid>
                  {/* Read-only fieldset for pre-accordion fields. `display:
                    contents` keeps it out of the Grid layout while still
                    propagating the disabled attribute to its descendants. */}
                  <fieldset
                    disabled={isReadOnly}
                    className="fieldset-reset-contents"
                  >
                    <SectionRenderer section={identitySection} />
                  </fieldset>
                  <Column lg={16} md={8} sm={4}>
                    <Accordion>
                      <AccordionItem
                        title={intl.formatMessage({
                          id: emergencyContactSection.titleKey as string,
                        })}
                      >
                        <fieldset
                          disabled={isReadOnly}
                          className="fieldset-reset"
                        >
                          <Grid>
                            <SectionRenderer
                              section={emergencyContactSection}
                            />
                          </Grid>
                        </fieldset>
                      </AccordionItem>
                      <AccordionItem
                        title={intl.formatMessage({
                          id: additionalInfoSection.titleKey as string,
                        })}
                      >
                        <fieldset
                          disabled={isReadOnly}
                          className="fieldset-reset"
                        >
                          <Grid>
                            <SectionRenderer section={additionalInfoSection} />
                          </Grid>
                        </fieldset>
                      </AccordionItem>
                      <AccordionItem
                        title={
                          identificationDocumentsSection.titleOverride ??
                          intl.formatMessage({
                            id: identificationDocumentsSection.titleKey as string,
                          })
                        }
                      >
                        <fieldset
                          disabled={isReadOnly}
                          className="fieldset-reset"
                        >
                          <SectionRenderer
                            section={identificationDocumentsSection}
                            renderWrappers="none"
                          />
                        </fieldset>
                      </AccordionItem>
                    </Accordion>
                  </Column>
                  <Column lg={16} md={8} sm={4}>
                    {" "}
                    <br></br>
                  </Column>
                  {props.showActionsButton && !isReadOnly && staleSave && (
                    <Column lg={16} md={8} sm={4}>
                      <div data-testid="patient-stale-save">
                        <InlineNotification
                          kind="error"
                          lowContrast
                          hideCloseButton
                          title={intl.formatMessage({ id: "error.title" })}
                          subtitle={staleSave}
                        />
                        <Button
                          kind="secondary"
                          size="sm"
                          onClick={() => window.location.reload()}
                        >
                          <FormattedMessage id="label.results.refresh" />
                        </Button>
                      </div>
                    </Column>
                  )}
                  {props.showActionsButton && !isReadOnly && (
                    <>
                      <Column lg={4} md={4} sm={4}>
                        <Button
                          type="button"
                          id="submit"
                          disabled={
                            isSubmitting ||
                            Boolean(staleSave) ||
                            Object.values(phoneValidation).some(
                              (item) => item.status === false,
                            )
                          }
                          onClick={() => {
                            setSaveAttempted(true);
                            submitForm();
                          }}
                        >
                          <FormattedMessage id="label.button.save" />
                        </Button>
                      </Column>
                      <Column lg={4} md={4} sm={4}>
                        <Button
                          id="clear"
                          kind="danger"
                          disabled={isSubmitting}
                          onClick={() => {
                            // resetForm resets years/months/days alongside
                            // birthDateForDisplay — they're real Formik fields
                            // now, no parallel state to reset.
                            setSaveAttempted(false);
                            resetForm({
                              values: defaultNationality
                                ? {
                                    ...CreatePatientFormValues,
                                    nationality: defaultNationality,
                                  }
                                : CreatePatientFormValues,
                            });
                            setHealthDistricts([]);
                            props.onClear?.();
                          }}
                        >
                          <FormattedMessage id="label.button.clear" />
                        </Button>
                      </Column>
                    </>
                  )}
                </Grid>
              </fieldset>
            </Form>
          )}
        </Formik>
      </PatientFormContextProvider>
    </>
  );
}

export default injectIntl(CreatePatientForm);
