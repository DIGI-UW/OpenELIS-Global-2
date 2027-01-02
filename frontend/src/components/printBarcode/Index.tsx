import React from "react";
import { FormattedMessage } from "react-intl";
import { Column, Grid, Heading, Section } from "@carbon/react";
import ExistingOrder from "./ExistingOrder";
import PrePrint from "./PrePrint";
import PageBreadCrumb, { type BreadcrumbEntry } from "../common/PageBreadCrumb";

const breadcrumbs: BreadcrumbEntry[] = [
  { label: "home.label", link: "/" },
  { label: "barcode.print.title", link: "/PrintBarcode" },
];
const PrintBarcode = () => {
  return (
    <div>
      <PageBreadCrumb breadcrumbs={breadcrumbs} />
      <Grid fullWidth={true}>
        <Column lg={16} md={8} sm={4}>
          <Section>
            <Section>
              <Heading>
                <FormattedMessage id="barcode.print.title" />
              </Heading>
            </Section>
          </Section>
        </Column>
      </Grid>
      <PrePrint />
      <ExistingOrder />
    </div>
  );
};
export default PrintBarcode;
