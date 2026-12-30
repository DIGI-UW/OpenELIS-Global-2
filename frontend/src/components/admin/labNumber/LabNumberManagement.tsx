import React, { useContext, useState, useEffect, useRef } from "react";
import type { ChangeEvent, FormEvent } from "react";
import {
  Form,
  Heading,
  Checkbox,
  TextInput,
  Select,
  SelectItem,
  Button,
  Loading,
  Grid,
  Column,
  Section,
} from "@carbon/react";
import LabNumberFormValues, {
  DEFAULT_LAB_NUMBER_TEMPLATE,
} from "./LabNumberFormValues";
import type { LabNumberFormValues as LabNumberValues } from "./LabNumberFormValues";
import {
  getFromOpenElisServer,
  postToOpenElisServerFullResponse,
  convertAlphaNumLabNumForDisplay,
} from "../../utils/Utils";
import { NotificationContext } from "../../layout/Layout";
import {
  AlertDialog,
  NotificationKinds,
} from "../../common/CustomNotification";
import { FormattedMessage, useIntl } from "react-intl";
import { ConfigurationContext } from "../../layout/Layout";
import { jpSet } from "../../utils/JsonPath";
import PageBreadCrumb from "../../common/PageBreadCrumb";
import { labNow } from "../../utils/labClock";

// eslint-disable-next-line prefer-const -- preserve the original JavaScript runtime declaration
let breadcrumbs = [
  { label: "home.label", link: "/" },
  { label: "breadcrums.admin.managment", link: "/MasterListsPage" },
  {
    label: "sidenav.label.admin.labNumber",
    link: "/MasterListsPage/labNumber",
  },
];
function LabNumberManagement() {
  const intl = useIntl();

  const componentMounted = useRef(false);

  const { configurationProperties, reloadConfiguration } =
    useContext(ConfigurationContext);
  const { notificationVisible, setNotificationVisible, addNotification } =
    useContext(NotificationContext);

  const [currentLabNumForDisplay, setCurrentLabNumForDisplay] = useState(
    convertAlphaNumLabNumForDisplay("23000000"),
  );
  const [sampleLabNumForDisplay, setSampleLabNumForDisplay] = useState(
    convertAlphaNumLabNumForDisplay("23000000"),
  );
  const [loading, setLoading] = useState(true);
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [labNumberValues, setLabNumberValues] =
    useState<LabNumberValues>(LabNumberFormValues);
  // Why the backend refused the typed template, or "" while it is valid.
  const [templateError, setTemplateError] = useState("");
  // Each template preview request takes the next number; only the answer to
  // the latest is shown, so a slow reply cannot replace a newer one.
  const latestTemplatePreview = useRef(0);
  // Alpha Numeric and Custom lab numbers (through {PREFIX}) use the prefix. It
  // may hold only letters and digits: other characters give numbers the lab
  // number check refuses or URLs cut short.
  const prefixInvalid =
    (labNumberValues.labNumberType === "ALPHANUM" ||
      labNumberValues.labNumberType === "CUSTOM") &&
    labNumberValues.usePrefix &&
    !/^[A-Za-z0-9]*$/.test((labNumberValues.alphanumPrefix || "").trim());

  useEffect(() => {
    componentMounted.current = true;
    loadValues();
    return () => {
      componentMounted.current = false;
    };
  }, []);

  useEffect(() => {
    fetchCurrentLabNumberNoIncrement();
  }, [configurationProperties]);

  useEffect(() => {
    if (labNumberValues.labNumberType === "CUSTOM") {
      fetchTemplatePreview();
      return;
    }
    setTemplateError("");
    if (!(labNumberValues.labNumberType === "ALPHANUM")) {
      fetchLegacyLabNumNoIncrement();
    }
    generateSampleLabNum();
  }, [labNumberValues]);

  const handleFieldChange = (
    e: ChangeEvent<HTMLInputElement | HTMLSelectElement>,
  ) => {
    const { name, value } = e.target;
    const updatedValues = { ...labNumberValues };
    jpSet(updatedValues, name, value);
    setLabNumberValues(updatedValues);
  };

  async function displayStatus(res: Response) {
    setNotificationVisible(true);
    setIsSubmitting(false);
    if (res.status == "200") {
      addNotification({
        kind: NotificationKinds.success,
        title: intl.formatMessage({ id: "notification.title" }),
        message: intl.formatMessage({ id: "success.add.edited.msg" }),
      });
      // eslint-disable-next-line no-var -- preserve the original JavaScript declaration
      var body = await res.json();
      setLabNumberValues(withTemplate({ ...LabNumberFormValues, ...body }));
    } else {
      addNotification({
        kind: NotificationKinds.error,
        title: intl.formatMessage({ id: "notification.title" }),
        message: intl.formatMessage({ id: "error.add.edited.msg" }),
      });
    }
    reloadConfiguration();
  }

  const loadValues = () => {
    getFromOpenElisServer(
      "/rest/labnumbermanagement",
      (body: Partial<LabNumberValues>) => {
        setLabNumberValues(withTemplate({ ...LabNumberFormValues, ...body }));
        setLoading(false);
      },
    );
  };

  const handleSubmit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    setIsSubmitting(true);
    // Send the prefix trimmed as the check above sees it: the server's trim
    // keeps characters such as a non-breaking space, which it then refuses.
    // eslint-disable-next-line no-var -- preserve the original JavaScript declaration
    var submitValues = {
      ...labNumberValues,
      alphanumPrefix: (labNumberValues.alphanumPrefix || "").trim(),
    };
    postToOpenElisServerFullResponse(
      "/rest/labnumbermanagement",
      JSON.stringify(submitValues),
      displayStatus,
    );
  };

  const fetchCurrentLabNumberNoIncrement = () => {
    getFromOpenElisServer(
      "/rest/SampleEntryGenerateScanProvider?noIncrement=true",
      (res: { status?: boolean; body: string } | undefined) => {
        if (res?.status) {
          if (configurationProperties.AccessionFormat != "ALPHANUM") {
            setCurrentLabNumForDisplay(res.body);
          } else {
            setCurrentLabNumForDisplay(
              convertAlphaNumLabNumForDisplay(res.body),
            );
          }
        }
      },
    );
  };

  const generateSampleLabNum = () => {
    // eslint-disable-next-line prefer-const -- preserve the original JavaScript declaration
    let dateDigits = labNow().getFullYear() % 100;
    let labNumber = "" + dateDigits;
    if (labNumberValues.usePrefix && labNumberValues.alphanumPrefix) {
      labNumber = labNumber + labNumberValues.alphanumPrefix;
    }
    labNumber = labNumber + "000000";
    setSampleLabNumForDisplay(convertAlphaNumLabNumForDisplay(labNumber));
  };

  // A site that never saved a template starts from the default one.
  const withTemplate = (values: LabNumberValues): LabNumberValues =>
    values.labNumberTemplate
      ? values
      : { ...values, labNumberTemplate: DEFAULT_LAB_NUMBER_TEMPLATE };

  const fetchTemplatePreview = () => {
    const request = ++latestTemplatePreview.current;
    const prefix =
      labNumberValues.usePrefix && labNumberValues.alphanumPrefix
        ? labNumberValues.alphanumPrefix
        : "";
    getFromOpenElisServer(
      "/rest/labnumbermanagement/preview?template=" +
        encodeURIComponent(labNumberValues.labNumberTemplate || "") +
        "&prefix=" +
        encodeURIComponent(prefix),
      (res: { example?: string; error?: string } | undefined) => {
        if (!res || request !== latestTemplatePreview.current) {
          return;
        }
        if (res.error) {
          setTemplateError(res.error);
          setSampleLabNumForDisplay("");
        } else {
          setTemplateError("");
          setSampleLabNumForDisplay(res.example || "");
        }
      },
    );
  };

  const fetchLegacyLabNumNoIncrement = () => {
    getFromOpenElisServer(
      "/rest/SampleEntryGenerateScanProvider?noIncrement=true&format=SITEYEARNUM",
      (res: { status?: boolean; body: string } | undefined) => {
        if (res?.status) {
          setSampleLabNumForDisplay(res.body);
        }
      },
    );
  };

  return (
    <>
      {notificationVisible === true ? <AlertDialog /> : ""}
      {loading && <Loading />}
      <div className="adminPageContent">
        <PageBreadCrumb breadcrumbs={breadcrumbs} />
        <Grid fullWidth={true}>
          <Column lg={16} md={8} sm={4}>
            <Section>
              <Heading>
                <FormattedMessage id="configure.labNumber.title" />
              </Heading>
            </Section>
          </Column>
        </Grid>
        <div className="orderLegendBody">
          <Form onSubmit={handleSubmit}>
            <Grid fullWidth={true}>
              <Column lg={8} md={4} sm={2}>
                <Select
                  id="lab_number_type"
                  labelText={intl.formatMessage({ id: "labNumber.type" })}
                  name="labNumberType"
                  value={labNumberValues.labNumberType}
                  onChange={handleFieldChange}
                >
                  <SelectItem
                    value="ALPHANUM"
                    text={intl.formatMessage({
                      id: "labNumber.type.alphaNumeric",
                    })}
                  />
                  <SelectItem
                    value="SITEYEARNUM"
                    text={intl.formatMessage({ id: "labNumber.type.legacy" })}
                  />
                  <SelectItem
                    value="CUSTOM"
                    text={intl.formatMessage({ id: "labNumber.type.custom" })}
                  />
                </Select>
              </Column>
              <Column lg={8} md={4} sm={2}></Column>
              <Column lg={16} md={8} sm={4}>
                {" "}
                <br></br>
              </Column>
              {labNumberValues.labNumberType === "CUSTOM" && (
                <>
                  <Column lg={8} md={4} sm={2}>
                    <TextInput
                      type="text"
                      name="labNumberTemplate"
                      id="labNumberTemplate"
                      labelText={intl.formatMessage({
                        id: "labNumber.template",
                      })}
                      helperText={intl.formatMessage({
                        id: "labNumber.template.help",
                      })}
                      value={labNumberValues.labNumberTemplate}
                      onChange={handleFieldChange}
                      invalid={templateError !== ""}
                      invalidText={intl.formatMessage(
                        { id: "labNumber.template.invalid" },
                        { reason: templateError },
                      )}
                      enableCounter={true}
                      maxCount={50}
                    />
                  </Column>
                  <Column lg={8} md={4} sm={2}></Column>
                  <Column lg={16} md={8} sm={4}>
                    <br></br>
                  </Column>
                </>
              )}
              {(labNumberValues.labNumberType === "ALPHANUM" ||
                labNumberValues.labNumberType === "CUSTOM") && (
                <>
                  <Column lg={8} md={4} sm={2}>
                    <TextInput
                      type="text"
                      name="alphanumPrefix"
                      id="alphanumPrefix"
                      labelText={intl.formatMessage({ id: "labNumber.prefix" })}
                      disabled={!labNumberValues.usePrefix}
                      value={labNumberValues.alphanumPrefix}
                      onChange={handleFieldChange}
                      enableCounter={true}
                      maxCount={5}
                      invalid={prefixInvalid}
                      invalidText={intl.formatMessage({
                        id: "labNumber.prefix.invalid",
                      })}
                    />
                  </Column>
                  <Column lg={8} md={4} sm={2}>
                    <span className="middleAlignVertical">
                      <Checkbox
                        type="checkbox"
                        name="usePrefix"
                        id="usePrefix"
                        labelText={intl.formatMessage({
                          id: "labNumber.usePrefix",
                        })}
                        checked={labNumberValues.usePrefix}
                        onClick={() => {
                          const updatedValues = { ...labNumberValues };
                          updatedValues.usePrefix = !labNumberValues.usePrefix;
                          setLabNumberValues(updatedValues);
                        }}
                      />
                    </span>
                  </Column>
                </>
              )}
              <br></br>
              <Column lg={16} md={8} sm={4}>
                <FormattedMessage id="labNumber.format.current" />:{" "}
                {currentLabNumForDisplay}
              </Column>
              <br></br>
              <Column lg={16} md={8} sm={4}>
                <FormattedMessage id="labNumber.format.new" />:{" "}
                {sampleLabNumForDisplay}
              </Column>
              <br></br>
              <Column lg={16} md={8} sm={4}>
                <Button
                  type="submit"
                  data-testid="submit-button"
                  disabled={
                    prefixInvalid ||
                    (labNumberValues.labNumberType === "CUSTOM" &&
                      templateError !== "")
                  }
                >
                  <FormattedMessage id="label.button.submit" />
                  {isSubmitting && <Loading small={true} />}
                </Button>
              </Column>
            </Grid>
          </Form>
        </div>
      </div>
    </>
  );
}

export default LabNumberManagement;
