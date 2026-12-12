import { Breadcrumb, BreadcrumbItem, Column, Grid } from "@carbon/react";
import React from "react";
import { useIntl } from "react-intl";
import { Link } from "react-router-dom";

// Carbon's BreadcrumbItem with an `href` prop renders a plain <a>, which
// triggers a full page reload on click. Passing a React Router <Link>
// as the BreadcrumbItem child preserves SPA navigation.
//
// Current-page semantics: each breadcrumb entry may set `isCurrentPage`
// explicitly. If no entry sets it AND there are multiple entries, the
// last one is treated as the current page for backward compatibility
// with existing callers that pass `[{Home}, {SubPage}]`. A *single* crumb
// is always rendered as a link — pages that pass just `[{Home}]` (e.g.
// reports/Index.jsx) expect that Home stays clickable.
//
// A crumb with no `link` names a menu section that has no page of its own
// (the EQA and Generic Sample groups, for instance). It renders as text
// rather than as a <Link to={undefined}>, which would navigate nowhere.
//
// `label` is a message id. Callers that already hold a literal string (a
// sample's accession number, a box label) can pass it directly: a label the
// catalogue does not hold shows as written, without asking react-intl for it,
// which logged a missing-message error on every render.
export interface BreadcrumbEntry {
  /** react-intl message id (ignored when `text` is provided) */
  label?: string;
  link?: string;
  /** Literal text, e.g. an analyzer name — not looked up as a message id */
  text?: string;
  isCurrentPage?: boolean;
}

interface PageBreadCrumbProps {
  breadcrumbs: BreadcrumbEntry[];
  /** Leave out the slash Carbon draws after the last crumb. */
  noTrailingSlash?: boolean;
}

const PageBreadCrumb = ({
  breadcrumbs,
  noTrailingSlash = false,
}: PageBreadCrumbProps) => {
  const intl = useIntl();
  const anyExplicitCurrent = breadcrumbs.some((b) => b.isCurrentPage === true);
  const lastIndex = breadcrumbs.length - 1;
  const defaultsLastAsCurrent = !anyExplicitCurrent && breadcrumbs.length > 1;

  return (
    <Grid fullWidth={true}>
      <Column lg={16} md={8} sm={4}>
        <Breadcrumb noTrailingSlash={noTrailingSlash}>
          {breadcrumbs.map((breadcrumb, index) => {
            const label =
              breadcrumb.text ??
              (breadcrumb.label !== undefined &&
              breadcrumb.label in (intl.messages || {})
                ? intl.formatMessage({ id: breadcrumb.label })
                : breadcrumb.label);
            const isCurrent =
              breadcrumb.isCurrentPage === true ||
              (defaultsLastAsCurrent && index === lastIndex);
            return (
              <BreadcrumbItem
                key={index}
                isCurrentPage={isCurrent}
                aria-current={isCurrent ? "page" : undefined}
              >
                {isCurrent || !breadcrumb.link ? (
                  <span>{label}</span>
                ) : (
                  <Link to={breadcrumb.link}>{label}</Link>
                )}
              </BreadcrumbItem>
            );
          })}
        </Breadcrumb>
      </Column>
    </Grid>
  );
};

export default PageBreadCrumb;
