import React from "react";
import { Checkbox } from "@carbon/react";
import { useIntl } from "react-intl";

const parseChildIndices = (path) => {
  if (!path || path === "$") {
    return [];
  }
  const indices = [];
  const regex = /\.childMenus\[(\d+)\]/g;
  let match;
  while ((match = regex.exec(path)) !== null) {
    indices.push(Number(match[1]));
  }
  return indices;
};

const updateMenuAtIndices = (node, indices, updater) => {
  if (indices.length === 0) {
    return updater(node);
  }
  const [currentIndex, ...rest] = indices;
  const childMenus = node.childMenus || [];
  return {
    ...node,
    childMenus: childMenus.map((child, idx) =>
      idx === currentIndex ? updateMenuAtIndices(child, rest, updater) : child,
    ),
  };
};

export const MenuCheckBox = (props) => {
  const intl = useIntl();

  const setMenuIsActiveToValueIncludeChildren = (value, currentMenuItem) => {
    let newCurrentMenuItem = {
      ...currentMenuItem,
      menu: { ...currentMenuItem.menu },
    };
    if (newCurrentMenuItem.childMenus) {
      newCurrentMenuItem.childMenus = newCurrentMenuItem.childMenus.map(
        (childMenuItem) => {
          return setMenuIsActiveToValueIncludeChildren(value, childMenuItem);
        },
      );
    }
    newCurrentMenuItem.menu.isActive = value;
    return newCurrentMenuItem;
  };

  const createCheckBoxForMenuItem = (
    menuItem,
    curMenuItem,
    setMenuItem,
    path,
    labelKey,
    recurse,
  ) => {
    if (!curMenuItem?.menu?.elementId) {
      return <></>;
    }
    const safePath = path || "$";
    let depth = safePath.match(/\./g) ? safePath.match(/\./g).length : 0;
    return (
      <>
        <div
          className="formInlineDiv"
          style={{ marginLeft: 2 * depth + "rem" }}
        >
          <Checkbox
            id={curMenuItem?.menu.elementId + "_checkbox"}
            labelText={intl.formatMessage({
              id: labelKey
                ? labelKey
                : curMenuItem.menu.displayKey
                  ? curMenuItem.menu.displayKey
                  : "missing display key",
            })}
            disabled={curMenuItem.menu.elementId === "menu_sidenav"}
            checked={curMenuItem?.menu.isActive}
            onChange={(_, { checked }) => {
              if (path === "$" || !path) {
                if (curMenuItem.menu.elementId !== "menu_sidenav") {
                  setMenuItem({
                    ...setMenuIsActiveToValueIncludeChildren(
                      checked,
                      curMenuItem,
                    ),
                  });
                }
              } else {
                const indices = parseChildIndices(safePath);
                const newMenuItem = updateMenuAtIndices(
                  menuItem,
                  indices,
                  (node) =>
                    setMenuIsActiveToValueIncludeChildren(checked, node),
                );
                setMenuItem(newMenuItem);
              }
            }}
          />
        </div>
        {recurse &&
          curMenuItem?.childMenus?.map((childMenuItem, index) => {
            return (
              <React.Fragment key={childMenuItem.menu.elementId}>
                {createCheckBoxForMenuItem(
                  menuItem,
                  childMenuItem,
                  setMenuItem,
                  safePath + ".childMenus[" + index + "]",
                  childMenuItem.menu.displayKey,
                  true,
                )}
              </React.Fragment>
            );
          })}
      </>
    );
  };
  return (
    <>
      {createCheckBoxForMenuItem(
        props.menuItem,
        props.menuItem,
        props.setMenuItem,
        props.path,
        props.labelKey,
        props.recurse,
      )}
    </>
  );
};
