import React, { useState } from "react";
import {
  Accordion,
  AccordionItem,
  Button,
  Column,
  Form,
  Grid,
  Heading,
  InlineNotification,
  Loading,
  Section,
  Select,
  SelectItem,
  Stack,
  Toggle,
} from "@carbon/react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useIntl } from "react-intl";
import { postToOpenElisServerFullResponse } from "../../utils/Utils";
import { serverQuery } from "../../utils/queryClient";
import { navigationIcons } from "../../layout/navigationIcons";
import PageBreadCrumb from "../../common/PageBreadCrumb";
import config from "../../../config.json";
import { withoutRetiredMenus } from "../../layout/retiredMenus";
import "./GlobalMenuManagement.scss";

const queryKey = ["navigation", "administration"];
const endpoint = "/rest/admin/menu";
// Switching either off removes the only way back into Admin, or the Home
// link, with no on-screen way to undo it (issue #5901). MenuServiceImpl
// refuses the save as well, so this is a UI-level guard, not the only one.
const PROTECTED_ELEMENT_IDS = new Set(["menu_administration", "menu_home"]);
const breadcrumbs = [
  { label: "home.label", link: "/" },
  { label: "breadcrums.admin.managment", link: "/MasterListsPage" },
  {
    label: "sidenav.label.admin.menu.global",
    link: "/MasterListsPage/globalMenuManagement",
  },
];
const iconLabels = {
  home: "home.label",
  order: "sidenav.workflow.orderTest",
  results: "banner.menu.results.unified",
  validation: "sidenav.workflow.resultsValidation",
  patient: "banner.menu.patient",
  reports: "sidenav.label.reports",
  settings: "sidenav.label.admin",
  workplan: "sidenav.label.workplan",
  more: "sidenav.moreTools",
};

const saveMenus = (items) =>
  new Promise((resolve, reject) => {
    postToOpenElisServerFullResponse(
      endpoint,
      JSON.stringify(items),
      async (response) => {
        if (!response?.ok) {
          reject(new Error("common.saveFailed"));
          return;
        }
        try {
          resolve(await response.json());
        } catch (error) {
          reject(error);
        }
      },
    );
  });

function MenuSettings({ item, drafts, onChange, saving, label }) {
  const { menu, childMenus = [] } = item;
  const current = drafts[menu.elementId] || menu;
  const iconNames = Object.keys(navigationIcons);
  const Icon = navigationIcons[current.icon];
  // A module's entries live only in memory and the server refuses to edit
  // them; who sees one follows from the roles that hold its permission.
  const contributed =
    (typeof menu.displayKey === "string" &&
      menu.displayKey.startsWith("mod.")) ||
    (typeof menu.id === "string" && menu.id.startsWith("module:"));
  const protectedEntry = PROTECTED_ELEMENT_IDS.has(menu.elementId);
  const locked = saving || contributed;
  return (
    <AccordionItem
      title={label(menu.displayKey || menu.elementId)}
      data-testid={`menu-settings-${menu.elementId}`}
    >
      <Stack gap={5}>
        {contributed && (
          <p
            className="menu-settings-module-note"
            data-testid={`menu-module-note-${menu.elementId}`}
          >
            {label("menu.module.managed")}
          </p>
        )}
        {protectedEntry && (
          <p
            className="menu-settings-protected-note"
            data-testid={`menu-protected-note-${menu.elementId}`}
          >
            {label("menu.protected.note")}
          </p>
        )}
        <div
          className="menu-settings-fields"
          data-testid={`menu-fields-${menu.elementId}`}
        >
          <Toggle
            id={`${menu.elementId}-active`}
            labelText={label("common.active")}
            toggled={current.isActive}
            disabled={locked || (protectedEntry && current.isActive)}
            onToggle={(value) => onChange(menu, "isActive", value)}
          />
          <Select
            id={`${menu.elementId}-style`}
            labelText={label("menu.presentation.style")}
            value={current.presentationStyle || ""}
            disabled={locked}
            helperText={
              current.presentationStyle === "section"
                ? label("menu.presentation.sectionHint")
                : undefined
            }
            onChange={(event) =>
              onChange(menu, "presentationStyle", event.target.value)
            }
          >
            <SelectItem value="" text={label("menu.presentation.item")} />
            <SelectItem
              value="section"
              text={label("menu.presentation.section")}
            />
          </Select>
          <Select
            id={`${menu.elementId}-icon`}
            labelText={label("common.icon")}
            value={current.icon || ""}
            disabled={locked || current.presentationStyle === "section"}
            helperText={
              current.presentationStyle === "section"
                ? label("menu.presentation.sectionIconHint")
                : undefined
            }
            onChange={(event) => onChange(menu, "icon", event.target.value)}
          >
            <SelectItem value="" text={label("common.none")} />
            {current.icon && !iconNames.includes(current.icon) && (
              <SelectItem value={current.icon} text={current.icon} />
            )}
            {iconNames.map((name) => (
              <SelectItem
                key={name}
                value={name}
                text={label(iconLabels[name])}
              />
            ))}
          </Select>
          {Icon && current.presentationStyle !== "section" && (
            <Icon size={24} aria-hidden="true" />
          )}
        </div>
        {childMenus.length > 0 && (
          <Accordion>
            {childMenus.map((child) => (
              <MenuSettings
                key={child.menu.elementId}
                item={child}
                drafts={drafts}
                onChange={onChange}
                saving={saving}
                label={label}
              />
            ))}
          </Accordion>
        )}
      </Stack>
    </AccordionItem>
  );
}

export default function GlobalMenuManagement() {
  const intl = useIntl();
  const label = (id) => intl.formatMessage({ id, defaultMessage: id });
  const queryClient = useQueryClient();
  const query = useQuery(serverQuery(queryKey, endpoint));
  const [drafts, setDrafts] = useState({});
  const mutation = useMutation({
    mutationFn: saveMenus,
    onSuccess: (items) => {
      queryClient.setQueryData(queryKey, items);
      setDrafts({});
    },
  });
  const change = (menu, field, value) => {
    mutation.reset();
    setDrafts((previous) => ({
      ...previous,
      [menu.elementId]: {
        ...(previous[menu.elementId] || menu),
        [field]: value,
      },
    }));
  };
  const submit = (event) => {
    event.preventDefault();
    mutation.mutate(
      Object.values(drafts).map((menu) => ({ menu, childMenus: [] })),
    );
  };
  return (
    <div className="adminPageContent">
      <PageBreadCrumb breadcrumbs={breadcrumbs} />
      <Grid fullWidth>
        <Column sm={4} md={8} lg={16}>
          <Section>
            <Heading>{label("menu.global.title")}</Heading>
          </Section>
          <Form
            onSubmit={submit}
            className="menu-settings-form"
            aria-label={label("menu.global.title")}
          >
            <Stack gap={6}>
              <p>{label("menu.configuration.description")}</p>
              {query.isLoading && (
                <Loading
                  withOverlay={false}
                  description={label("common.loading")}
                />
              )}
              {query.isError && (
                <>
                  <InlineNotification
                    kind="error"
                    title={label("menu.configuration.loadError")}
                    hideCloseButton
                  />
                  <Button kind="tertiary" onClick={() => query.refetch()}>
                    {label("common.retry")}
                  </Button>
                </>
              )}
              {mutation.isError && (
                <InlineNotification
                  kind="error"
                  title={label("common.saveFailed")}
                  hideCloseButton
                />
              )}
              {mutation.isSuccess && (
                <InlineNotification
                  kind="success"
                  title={label("menu.configuration.saved")}
                  hideCloseButton
                />
              )}
              {query.data && (
                <Accordion>
                  {withoutRetiredMenus(query.data).map((item) => (
                    <MenuSettings
                      key={item.menu.elementId}
                      item={item}
                      drafts={drafts}
                      onChange={change}
                      saving={mutation.isLoading}
                      label={label}
                    />
                  ))}
                </Accordion>
              )}
              <div className="menu-settings-actions">
                <Button
                  type="submit"
                  disabled={!Object.keys(drafts).length || mutation.isLoading}
                >
                  {label("common.save")}
                </Button>
                <Button
                  kind="tertiary"
                  href={`${config.serverBaseUrl}${endpoint}/configuration`}
                  data-testid="menu-configuration-export"
                >
                  {label("menu.configuration.export")}
                </Button>
              </div>
            </Stack>
          </Form>
        </Column>
      </Grid>
    </div>
  );
}
