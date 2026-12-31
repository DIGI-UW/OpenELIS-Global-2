export const nceLink = (values) =>
  `/ReportNonConformingEvent?${new URLSearchParams(
    Object.entries(values).filter(([, value]) => value),
  )}`;
