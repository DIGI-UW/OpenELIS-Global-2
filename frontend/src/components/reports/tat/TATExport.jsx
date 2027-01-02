import React, { useState } from "react";
import {
  InlineNotification,
  OverflowMenu,
  OverflowMenuItem,
} from "@carbon/react";
import { Download } from "@carbon/react/icons";
import { useIntl } from "react-intl";
import config from "../../../config.json";
import { validateTatDateRange } from "./tatUtils";

function TATExport({ filters, buildQueryString }) {
  const intl = useIntl();
  const fromDate = filters?.fromDate;
  const toDate = filters?.toDate;
  const [error, setError] = useState(null);
  const [prevDates, setPrevDates] = useState({ fromDate, toDate });

  if (prevDates.fromDate !== fromDate || prevDates.toDate !== toDate) {
    setPrevDates({ fromDate, toDate });
    if (error !== null) {
      setError(null);
    }
  }

  const handleExport = (format) => {
    const errorMessageId = validateTatDateRange(fromDate, toDate);
    if (errorMessageId) {
      setError(errorMessageId);
      return;
    }

    setError(null);
    const qs = buildQueryString(filters, `&format=${format}`);
    window.open(
      `${config.serverBaseUrl}/rest/reports/tat/export?${qs}`,
      "_blank",
    );
  };

  return (
    <div>
      <OverflowMenu
        renderIcon={Download}
        aria-label={intl.formatMessage({ id: "reports.tat.export" })}
        iconDescription={intl.formatMessage({ id: "reports.tat.export" })}
        flipped
      >
        <OverflowMenuItem
          itemText={intl.formatMessage({ id: "reports.tat.exportCsv" })}
          onClick={() => handleExport("CSV")}
        />
      </OverflowMenu>
      {error && (
        <InlineNotification
          kind="error"
          lowContrast
          title={intl.formatMessage({ id: error })}
          onCloseButtonClick={() => setError(null)}
        />
      )}
    </div>
  );
}

export default TATExport;
