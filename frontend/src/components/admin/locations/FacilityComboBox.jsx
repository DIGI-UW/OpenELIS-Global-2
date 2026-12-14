import React from "react";
import { useIntl } from "react-intl";
import { listOrganizations, pathText } from "./locationsApi";
import SearchComboBox from "./SearchComboBox";

/**
 * OGC-1753: a typeahead over active facilities, searched by name or code (any
 * identifier) through the Organizations list, for a facility's supervising
 * facility. Each option shows the facility's code and area path, so two
 * health centres of one name are told apart. `excludeId` leaves the facility
 * being edited out: a facility cannot supervise itself. It shows the first
 * PAGE matches; when more match, the list ends with a line asking for more of
 * the name or code. One extra row is fetched so that leaving the facility
 * itself out still fills the page.
 */
export const facilityToItem = (facility) =>
  facility
    ? {
        id: facility.id,
        name: facility.name,
        code: facility.code,
        location: facility.location,
        text: facility.name,
        sub: [facility.code, pathText(facility.location)]
          .filter(Boolean)
          .join(" · "),
      }
    : null;

const PAGE = 20;

const FacilityComboBox = ({ excludeId, ...props }) => {
  const intl = useIntl();
  const search = (text) =>
    listOrganizations({
      view: "organizations",
      q: text,
      status: "active",
      pageSize: PAGE + 1,
    }).then((page) => {
      const items = (page && page.items) || [];
      const found = items.filter(
        (row) => row.kind === "facility" && row.id !== excludeId,
      );
      const others =
        ((page && page.total) || items.length) - (items.length - found.length);
      return {
        options: found.slice(0, PAGE).map(facilityToItem),
        more: others > PAGE,
      };
    });
  return (
    <SearchComboBox
      {...props}
      search={search}
      moreText={intl.formatMessage(
        { id: "label.locations.field.supervisingFacility.more" },
        { count: PAGE },
      )}
    />
  );
};

export default FacilityComboBox;
