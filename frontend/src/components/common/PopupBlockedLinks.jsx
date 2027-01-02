import React from "react";
import { InlineNotification, Link } from "@carbon/react";
import { FormattedMessage, useIntl } from "react-intl";

export const PopupBlockedLinks = ({ items }) => {
  const intl = useIntl();
  if (items.length === 0) return null;
  return (
    <div>
      <InlineNotification
        kind="error"
        lowContrast
        hideCloseButton
        title={intl.formatMessage({ id: "popup.blocked.message" })}
      />
      {items.map(({ url, label }) => (
        <div key={url}>
          <Link href={url} target="_blank" rel="noreferrer">
            <FormattedMessage id="popup.blocked.openDirectly" />
            {label ? ` (${label})` : ""}
          </Link>
        </div>
      ))}
    </div>
  );
};
