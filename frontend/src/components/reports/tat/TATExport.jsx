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
  const [error, setError] = useState(null);

  const visibleError =
    error &&
    error.fromDate === filters?.fromDate &&
    error.toDate === filters?.toDate
      ? error.messageId
      : null;

  const handleExport = (format) => {
    const errorMessageId = validateTatDateRange(
      filters?.fromDate,
      filters?.toDate,
    );
    if (errorMessageId) {
      setError({
        fromDate: filters?.fromDate,
        toDate: filters?.toDate,
        messageId: errorMessageId,
      });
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
      {visibleError && (
        <InlineNotification
          kind="error"
          lowContrast
          title={intl.formatMessage({ id: visibleError })}
          onCloseButtonClick={() => setError(null)}
        />
      )}
    </div>
  );
}

export default TATExport;
