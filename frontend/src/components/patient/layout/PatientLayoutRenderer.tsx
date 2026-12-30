import React from "react";
import { Column } from "@carbon/react";
import type { LayoutItem, LayoutSection } from "./types";
import { fieldComponents } from "./fieldRegistry";

// Emits a flat list of <Column>-wrapped items for one section. Does NOT add a
// <Grid> wrapper — callers that need one (emergency contact, additional info)
// wrap this in their own <Grid>; the identity section renders directly into
// the outer <Grid> via a display:contents fieldset, and identification
// documents is single-item with no grid at all.
//
// `renderWrappers: "none"` drops the <Column> wrappers too, for sections like
// identification documents whose composite child already fills its parent and
// whose original DOM had no column wrapper.
export function SectionRenderer({
  section,
  renderWrappers = "columns",
}: {
  section: LayoutSection;
  renderWrappers?: "columns" | "none";
}) {
  if (!section.visible) return null;
  return (
    <>
      {section.items.map((item, idx) => (
        <RenderedItem
          key={itemKey(item, idx)}
          item={item}
          renderWrappers={renderWrappers}
        />
      ))}
    </>
  );
}

/**
 * A field is keyed by its id, which is unique in a section, so a block that
 * appears later (GPS once its setting loads) does not remount the fields after
 * it. Row-breaks hold no state, so their position is enough.
 */
function itemKey(item: LayoutItem, idx: number): string {
  if (item.kind === "rowBreak") return `br-${idx}`;
  return item.id;
}

function RenderedItem({
  item,
  renderWrappers,
}: {
  item: LayoutItem;
  renderWrappers: "columns" | "none";
}) {
  if (item.kind === "rowBreak") {
    // Row-break matches the original explicit <br> dividers so the layout
    // forces a fresh row even when the preceding items didn't fill the grid.
    if (!item.visible) return null;
    return (
      <Column lg={16} md={8} sm={4}>
        {" "}
        <br />
      </Column>
    );
  }
  if (!item.visible) return null;

  const FieldComponent = fieldComponents[item.id];
  if (!FieldComponent) {
    // Fail loud in dev; silent skip would mask a missing registry entry.
    throw new Error(`No field component registered for "${item.id}"`);
  }

  const rendered = <FieldComponent item={item} />;
  if (renderWrappers === "none" || item.bare) return rendered;
  return (
    <Column
      lg={item.columnWidth.lg}
      md={item.columnWidth.md}
      sm={item.columnWidth.sm}
    >
      {rendered}
    </Column>
  );
}
