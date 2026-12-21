import React, { useContext, useState, useEffect } from "react";
import type { ChangeEvent, MouseEvent } from "react";
import {
  Heading,
  TextInput,
  Button,
  Grid,
  Column,
  Section,
  RadioButton,
  Loading,
} from "@carbon/react";
import { postToOpenElisServerJsonResponse } from "../../utils/Utils";
import {
  useInvalidateServerData,
  useServerData,
} from "../../utils/useServerData";
import {
  NotificationContext,
  type NotificationContextValue,
} from "../../layout/contexts";
import {
  AlertDialog,
  NotificationKinds,
} from "../../common/CustomNotification";
import { FormattedMessage, injectIntl, useIntl } from "react-intl";
import PageBreadCrumb from "../../common/PageBreadCrumb";
import type { BreadcrumbEntry } from "../../common/PageBreadCrumb";

const REPORTING_ENDPOINT = "/rest/ResultReportingConfiguration";

const breadcrumbs: BreadcrumbEntry[] = [
  { label: "home.label", link: "/" },
  { label: "breadcrums.admin.managment", link: "/MasterListsPage" },
  {
    label: "resultreporting.browse.title",
    link: "/MasterListsPage/resultReportingConfiguration",
  },
];

type ReportEnabledState = "enable" | "disable";

interface ReportItem {
  title: string;
  enabled: string;
  url?: string;
  backlogSize?: string;
  [key: string]: unknown;
}

interface IdValuePair {
  id: string;
  value: string;
}

interface ResultReportingFormFields {
  cancelMethod?: string;
  cancelAction?: string;
  formMethod?: string;
  formName?: string;
}

/** Response of GET /rest/ResultReportingConfiguration. */
interface ResultReportingResponse extends ResultReportingFormFields {
  reports?: ReportItem[];
  hourList?: IdValuePair[];
  minList?: IdValuePair[];
}

/** Body posted back to /rest/ResultReportingConfiguration. */
interface ResultReportingPayload extends ResultReportingFormFields {
  reports?: ReportItem[];
  hourList?: IdValuePair[];
  minList?: IdValuePair[];
}

function ResultReportingConfiguration() {
  const { notificationVisible, setNotificationVisible, addNotification } =
    useContext(NotificationContext) as NotificationContextValue;

  const intl = useIntl();

  const [loading, setLoading] = useState<boolean>(false);
  const { data: reportsResp } =
    useServerData<ResultReportingResponse>(REPORTING_ENDPOINT);
  const invalidateServerData = useInvalidateServerData();
  const [reportsRespPost, setReportsRespPost] =
    useState<ResultReportingPayload>({});
  const [saveButton, setSaveButton] = useState<boolean>(true);
  const [reportsShow, setReportsShow] = useState<ReportItem[]>([]);
  const [reportsShowMinList, setReportsShowMinList] = useState<IdValuePair[]>(
    [],
  );
  const [reportsShowHourList, setReportsShowHourList] = useState<IdValuePair[]>(
    [],
  );

  useEffect(() => {
    if (
      reportsResp &&
      reportsResp.reports &&
      reportsResp.hourList &&
      reportsResp.minList
    ) {
      setReportsShow(reportsResp.reports);
      setReportsShowHourList(reportsResp.hourList);
      setReportsShowMinList(reportsResp.minList);

      const postObject: ResultReportingPayload = {
        cancelMethod: reportsResp.cancelMethod,
        cancelAction: reportsResp.cancelAction,
        formMethod: reportsResp.formMethod,
        formName: reportsResp.formName,
        reports: reportsResp.reports,
        hourList: reportsResp.hourList,
        minList: reportsResp.minList,
      };
      setReportsRespPost(postObject);
    }
  }, [reportsResp]);

  useEffect(() => {
    setReportsRespPost((prevState) => ({
      ...prevState,
      reports: reportsShow,
      hourList: reportsShowHourList,
      minList: reportsShowMinList,
    }));
  }, [reportsShow, reportsShowHourList, reportsShowMinList]);

  async function displayStatus(res: unknown) {
    setNotificationVisible(true);
    if (res) {
      addNotification({
        kind: NotificationKinds.success,
        title: intl.formatMessage({ id: "notification.title" }),
        message: intl.formatMessage({ id: "save.config.success.msg" }),
      });
      setSaveButton(true);
      invalidateServerData();
    } else {
      addNotification({
        kind: NotificationKinds.error,
        title: intl.formatMessage({ id: "notification.title" }),
        message: intl.formatMessage({ id: "server.error.msg" }),
      });
    }
    setLoading(false);
  }

  function handleSubmit(event: MouseEvent<HTMLButtonElement>) {
    event.preventDefault();
    setLoading(true);
    postToOpenElisServerJsonResponse(
      REPORTING_ENDPOINT,
      JSON.stringify(reportsRespPost),
      (res) => {
        displayStatus(res);
      },
    );
  }

  const handleRadioChange = (index: number, value: ReportEnabledState) => {
    const updatedReports = reportsShow.map((report, i) =>
      i === index ? { ...report, enabled: value } : report,
    );
    setReportsShow(updatedReports);
    setSaveButton(false);
  };

  const handleUrlChange = (index: number, e: ChangeEvent<HTMLInputElement>) => {
    const value = e.target.value.trim();
    const urlPattern =
      /^(https?:\/\/)?(www\.)?[\w-]+\.[a-z]{2,}(\.[a-z]{2,})?$/i;

    if (value && !urlPattern.test(value)) {
      if (!notificationVisible) {
        setNotificationVisible(true);
        addNotification({
          title: intl.formatMessage({
            id: "notification.title",
          }),
          message: intl.formatMessage({
            id: "notification.organization.post.internetAddress",
          }),
          kind: NotificationKinds.info,
        });
      }
    } else {
      setNotificationVisible(false);
    }

    const updatedReports = reportsShow.map((report, i) =>
      i === index ? { ...report, url: e.target.value } : report,
    );
    setReportsShow(updatedReports);
    setSaveButton(false);
  };

  const resetToDefault = () => {
    // Non-null assertions keep the original runtime behaviour if the data has not loaded.
    setReportsShow(reportsResp!.reports!);
    setReportsShowHourList(reportsResp!.hourList!);
    setReportsShowMinList(reportsResp!.minList!);
    setSaveButton(true);
  };

  return (
    <>
      {/* {notificationVisible === true ? <AlertDialog /> : ""} */}
      {loading && <Loading />}
      {notificationVisible && <AlertDialog />}
      <div className="adminPageContent">
        <PageBreadCrumb breadcrumbs={breadcrumbs} />
        <Grid fullWidth={true}>
          <Column lg={16} md={8} sm={4}>
            <Section>
              <Heading>
                <FormattedMessage id="resultreporting.browse.title" />
              </Heading>
            </Section>
          </Column>
        </Grid>
        <div className="orderLegendBody">
          {reportsShow &&
            reportsShow.map((report, index) => (
              <div key={index}>
                <Section>
                  <Section>
                    <Section>
                      <Heading>
                        <FormattedMessage id={report.title} />
                      </Heading>
                    </Section>
                  </Section>
                </Section>
                <hr />
                <br />
                <div style={{ display: "flex", alignItems: "center" }}>
                  <RadioButton
                    id={`enabled-${index}-yes`}
                    labelText={intl.formatMessage({ id: "label.enabled" })}
                    value="enable"
                    checked={report.enabled === "enable"}
                    onChange={() => handleRadioChange(index, "enable")}
                  />
                  <RadioButton
                    id={`enabled-${index}-no`}
                    labelText={intl.formatMessage({ id: "label.disabled" })}
                    value="disable"
                    checked={report.enabled === "disable"}
                    onChange={() => handleRadioChange(index, "disable")}
                  />
                </div>
                <br />
                <div>
                  <FormattedMessage id="resultreporting.config.url" />
                </div>
                <br />
                <Grid fullWidth={true}>
                  <Column lg={16} md={8} sm={4}>
                    <TextInput
                      id={`url-${index}`}
                      className="default"
                      type="text"
                      labelText=""
                      placeholder={intl.formatMessage({
                        id: "resultreporting.config.url.placeholder",
                      })}
                      required={true}
                      value={report.url || ""}
                      onChange={(e) => handleUrlChange(index, e)}
                    />
                  </Column>
                </Grid>
                <br />
                <div>
                  <FormattedMessage id="testnotification.patiententry.info" />
                </div>
                <br />
                <div>
                  <span>
                    <FormattedMessage id="result.report.queue.size" />{" "}
                    {report.backlogSize}
                  </span>
                </div>
                <hr />
                <br />
                <br />
              </div>
            ))}
          <Grid fullWidth={true}>
            <Column lg={16} md={8} sm={4}>
              <Button
                data-cy="saveButton"
                disabled={saveButton}
                onClick={handleSubmit}
                type="button"
              >
                <FormattedMessage id="label.button.save" />
              </Button>{" "}
              <Button
                data-cy="cancelButton"
                onClick={resetToDefault}
                kind="tertiary"
                type="button"
              >
                <FormattedMessage id="label.button.cancel" />
              </Button>
            </Column>
          </Grid>
        </div>
      </div>
    </>
  );
}

export default injectIntl(ResultReportingConfiguration);
