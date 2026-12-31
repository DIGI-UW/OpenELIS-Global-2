import React from "react";
import { Column, Grid, Heading, Section } from "@carbon/react";
import { FormattedMessage } from "react-intl";
import PageBreadCrumb from "../../common/PageBreadCrumb";
import PrintDefaults from "./PrintDefaults";
import ReportList from "./ReportList";
import "./reportManagement.css";

const breadcrumbs = [
  { label: "home.label", link: "/" },
  { label: "breadcrums.admin.managment", link: "/MasterListsPage" },
  {
    label: "admin.reports.title",
    link: "/MasterListsPage/reportManagement",
  },
];

/**
 * Report Management (OGC-1111, Admin Redesign FRS section 13): how OpenELIS
 * prints reports for this lab. The Print defaults tile holds the settings
 * every printed report follows; the list below names the reports.
 */
export default function ReportManagement() {
  return (
    <div className="adminPageContent reportManagement">
      <PageBreadCrumb breadcrumbs={breadcrumbs} />
      <Grid fullWidth={true}>
        <Column lg={16} md={8} sm={4}>
          <Section level={1}>
            <Heading className="page-heading-05">
              <FormattedMessage id="admin.reports.title" />
            </Heading>
          </Section>
          <p className="reportManagement__subtitle">
            <FormattedMessage id="admin.reports.subtitle" />
          </p>
        </Column>
        <Column lg={16} md={8} sm={4} className="reportManagement__section">
          <PrintDefaults />
        </Column>
        <Column lg={16} md={8} sm={4} className="reportManagement__section">
          <ReportList />
        </Column>
      </Grid>
    </div>
  );
}
