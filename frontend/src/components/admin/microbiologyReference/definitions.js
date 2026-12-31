const option = (value, label) => ({ value, label });

export const REFERENCE_DEFINITIONS = {
  "culture-purposes": {
    resource: "culture-purposes",
    title: "microbiology.admin.culturePurposes.title",
    description: "microbiology.admin.culturePurposes.description",
    addLabel: "microbiology.admin.culturePurposes.add",
    editTitle: "microbiology.admin.culturePurposes.edit",
    columns: [
      { key: "code", label: "microbiology.admin.field.code" },
      { key: "displayName", label: "microbiology.admin.field.name" },
      {
        key: "environmental",
        label: "microbiology.admin.culturePurposes.kind",
      },
      {
        key: "surveillanceUse",
        label: "microbiology.admin.field.surveillanceUse",
      },
    ],
    fields: [
      {
        key: "code",
        label: "microbiology.admin.field.code",
        required: true,
        disabledOnEdit: true,
      },
      {
        key: "displayName",
        label: "microbiology.admin.field.name",
        required: true,
      },
      {
        key: "environmental",
        label: "microbiology.admin.culturePurposes.kind",
        type: "select",
        defaultValue: "false",
        options: [
          option("false", "microbiology.admin.culturePurposes.kind.clinical"),
          option(
            "true",
            "microbiology.admin.culturePurposes.kind.environmental",
          ),
        ],
      },
      {
        key: "surveillanceUse",
        label: "microbiology.admin.field.surveillanceUse",
        type: "select",
        required: true,
        options: [
          "INCLUDE",
          "INCLUDE_TAGGED",
          "SCREENING",
          "SURVEY",
          "EXCLUDE",
        ].map((value) =>
          option(value, `microbiology.admin.surveillanceUse.${value}`),
        ),
      },
      {
        key: "sortOrder",
        label: "microbiology.admin.field.sortOrder",
        type: "number",
        defaultValue: 100,
      },
      {
        key: "active",
        label: "microbiology.admin.field.active",
        type: "checkbox",
      },
    ],
  },
  "patient-origins": {
    resource: "patient-origins",
    title: "microbiology.admin.patientOrigins.title",
    description: "microbiology.admin.patientOrigins.description",
    readOnly: true,
    columns: [
      { key: "code", label: "microbiology.admin.field.code" },
      { key: "displayName", label: "microbiology.admin.field.name" },
      { key: "whonetCode", label: "microbiology.admin.field.whonetCode" },
    ],
    fields: [],
  },
  organisms: {
    resource: "organisms",
    title: "microbiology.admin.organisms.title",
    description: "microbiology.admin.organisms.description",
    addLabel: "microbiology.admin.organisms.add",
    editTitle: "microbiology.admin.organisms.edit",
    columns: [
      { key: "displayName", label: "microbiology.admin.field.name" },
      { key: "whonetCode", label: "microbiology.admin.field.whonetCode" },
      { key: "organismGroup", label: "microbiology.admin.field.group" },
      { key: "labGroups", label: "microbiology.admin.field.labGroups" },
      {
        key: "initialSignificance",
        label: "microbiology.admin.field.significance",
      },
      {
        key: "defaultAstPanelName",
        label: "microbiology.admin.field.defaultPanel",
      },
    ],
    fields: [
      {
        key: "displayName",
        label: "microbiology.admin.field.name",
        required: true,
      },
      {
        key: "shortName",
        label: "microbiology.admin.field.shortName",
      },
      {
        key: "whonetCode",
        label: "microbiology.admin.field.whonetCode",
        required: (stored) => !stored.id || Boolean(stored.whonetCode),
      },
      { key: "oclCode", label: "microbiology.admin.field.oclCode" },
      { key: "organismGroup", label: "microbiology.admin.field.group" },
      {
        key: "susceptibilityProtocol",
        label: "microbiology.m6.protocol",
        type: "select",
        required: true,
        defaultValue: "GENERAL",
        options: ["GENERAL", "TB", "NTM"].map((value) =>
          option(value, `microbiology.m6.protocol.${value}`),
        ),
      },
      { key: "gramStain", label: "microbiology.admin.field.gramStain" },
      {
        key: "initialSignificance",
        label: "microbiology.admin.field.significance",
        type: "select",
        options: [
          option("USUALLY", "microbiology.admin.significance.usually"),
          option("POSSIBLE", "microbiology.admin.significance.possible"),
          option("RARE", "microbiology.admin.significance.rare"),
        ],
      },
      {
        key: "defaultAstPanelId",
        label: "microbiology.admin.field.defaultPanel",
        type: "dynamic-select",
        optionsResource: "ast-panels",
      },
      {
        key: "notes",
        label: "microbiology.admin.field.notes",
        type: "textarea",
      },
      {
        key: "active",
        label: "microbiology.admin.field.active",
        type: "checkbox",
      },
    ],
  },
  antibiotics: {
    resource: "antibiotics",
    title: "microbiology.admin.antibiotics.title",
    description: "microbiology.admin.antibiotics.description",
    addLabel: "microbiology.admin.antibiotics.add",
    editTitle: "microbiology.admin.antibiotics.edit",
    columns: [
      { key: "displayName", label: "microbiology.admin.field.name" },
      { key: "whonetCode", label: "microbiology.admin.field.whonetCode" },
      { key: "antibioticClass", label: "microbiology.admin.field.class" },
      { key: "route", label: "microbiology.admin.field.route" },
    ],
    fields: [
      {
        key: "displayName",
        label: "microbiology.admin.field.name",
        required: true,
      },
      {
        key: "whonetCode",
        label: "microbiology.admin.field.whonetCode",
        required: true,
      },
      {
        key: "antibioticClass",
        label: "microbiology.admin.field.class",
      },
      {
        key: "resistanceRole",
        label: "microbiology.m6.resistanceRole",
        type: "select",
        defaultValue: "NONE",
        options: [
          "NONE",
          "RIFAMPICIN",
          "ISONIAZID",
          "OTHER_FIRST_LINE",
          "FLUOROQUINOLONE",
          "XDR_GROUP_A",
        ].map((value) => option(value, `microbiology.m6.role.${value}`)),
      },
      {
        key: "route",
        label: "microbiology.admin.field.route",
        type: "select",
        options: [
          option("ORAL", "microbiology.admin.route.oral"),
          option("IV", "microbiology.admin.route.iv"),
          option("BOTH", "microbiology.admin.route.both"),
          option("TOPICAL", "microbiology.admin.route.topical"),
        ],
      },
      {
        key: "notes",
        label: "microbiology.admin.field.notes",
        type: "textarea",
      },
      {
        key: "active",
        label: "microbiology.admin.field.active",
        type: "checkbox",
      },
    ],
  },
};
