import React from "react";
import { searchAreas } from "./locationsApi";
import SearchComboBox from "./SearchComboBox";

/**
 * FR-B4a / FR-C3: a typeahead over geographic areas. Each option shows the
 * area, its level and its path, so a district is told apart from a village of
 * the same name. The chosen area is returned as {id, name, levelName, path}.
 */
const areaToItem = (area, byId) => {
  const path = [];
  let current = area;
  const seen = new Set();
  while (current && current.parentId && !seen.has(current.parentId)) {
    seen.add(current.parentId);
    const parent = byId[current.parentId];
    if (!parent) break;
    path.unshift(parent.name);
    current = parent;
  }
  return {
    id: area.id,
    name: area.name,
    levelName: area.levelName,
    path: [...path, area.name],
    text: area.name,
    sub: `${area.levelName || ""}${path.length ? " · " + path.join(" / ") : ""}`,
  };
};

const searchActiveAreas = (text) =>
  searchAreas(text, "active").then((areas) => {
    const byId = {};
    (areas || []).forEach((area) => {
      byId[area.id] = area;
    });
    return (areas || [])
      .filter((area) => area.matched)
      .map((area) => areaToItem(area, byId));
  });

const LocationComboBox = (props) => (
  <SearchComboBox {...props} search={searchActiveAreas} />
);

export default LocationComboBox;
