export const refusalMessage = (intl, body, fallbackId) =>
  body?.messageKey && intl.messages[body.messageKey]
    ? intl.formatMessage({ id: body.messageKey }, body.messageArgs)
    : intl.formatMessage({ id: fallbackId }, body?.messageArgs);
