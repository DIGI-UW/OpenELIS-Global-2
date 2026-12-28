import React from "react";
import { vi } from "vitest";
import { render, screen, fireEvent } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import messages from "../../../languages/en.json";
import AddDeviceModal from "./AddDeviceModal";

const LOCATIONS = [{ id: 7, name: "Cold Room" }];

const renderModal = (onSubmit, editingDevice = null) =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <AddDeviceModal
        isOpen={true}
        onClose={vi.fn()}
        onSubmit={onSubmit}
        locations={LOCATIONS}
        editingDevice={editingDevice}
      />
    </IntlProvider>,
  );

const fillRequiredFields = () => {
  fireEvent.change(screen.getByLabelText("Device Name *"), {
    target: { value: "Ultra-low 1" },
  });
  fireEvent.change(screen.getByLabelText("Room/Facility *"), {
    target: { value: "7" },
  });
  fireEvent.change(screen.getByLabelText("IP Address/Host *"), {
    target: { value: "10.0.0.9" },
  });
};

const submit = () =>
  fireEvent.click(screen.getByRole("button", { name: /Create|Update/ }));

/**
 * Humidity is an optional second Modbus register. Sending 0 for a device that
 * has no humidity probe makes the backend read register 0 twice and publish the
 * temperature register's raw contents as a humidity percentage, which the
 * dashboard, the trends chart and the FREEZER_HUMIDITY alert all then treat as
 * real.
 */
describe("AddDeviceModal humidity register", () => {
  it("leaves humidityRegister unset on a new device", () => {
    const onSubmit = vi.fn();
    renderModal(onSubmit);

    expect(screen.getByLabelText("Humidity Register")).toHaveValue(null);

    fillRequiredFields();
    submit();

    expect(onSubmit).toHaveBeenCalledTimes(1);
    expect(onSubmit.mock.calls[0][0].humidityRegister).toBeNull();
  });

  it("leaves humidityRegister unset when editing a device whose JSON omits it", () => {
    const onSubmit = vi.fn();
    // Shaped as GET /rest/coldstorage/devices returns it: Include.NON_NULL drops
    // a null humidityRegister, so the spread over INITIAL_FORM_DATA cannot
    // restore it and the default is what ships.
    renderModal(onSubmit, {
      id: 3,
      name: "Ultra-low 1",
      roomId: "7",
      protocol: "TCP",
      host: "10.0.0.9",
      temperatureRegister: 0,
      temperatureScale: 0.1,
      temperatureOffset: -80.0,
    });

    submit();

    expect(onSubmit).toHaveBeenCalledTimes(1);
    expect(onSubmit.mock.calls[0][0].humidityRegister).toBeNull();
  });

  it("still sends a humidity register that was typed in", () => {
    const onSubmit = vi.fn();
    renderModal(onSubmit);

    fillRequiredFields();
    fireEvent.change(screen.getByLabelText("Humidity Register"), {
      target: { value: "4" },
    });
    submit();

    expect(onSubmit.mock.calls[0][0].humidityRegister).toBe(4);
  });

  it("unsets a humidity register that is cleared again", () => {
    const onSubmit = vi.fn();
    renderModal(onSubmit);

    fillRequiredFields();
    const field = screen.getByLabelText("Humidity Register");
    fireEvent.change(field, { target: { value: "4" } });
    fireEvent.change(field, { target: { value: "" } });
    submit();

    expect(onSubmit.mock.calls[0][0].humidityRegister).toBeNull();
  });

  it("unsets a second temperature probe register that is cleared again", () => {
    const onSubmit = vi.fn();
    renderModal(onSubmit);

    fillRequiredFields();
    const field = screen.getByLabelText(
      messages["coldStorage.device.secondProbe.register"],
    );
    fireEvent.change(field, { target: { value: "2" } });
    fireEvent.change(field, { target: { value: "" } });
    submit();

    expect(onSubmit.mock.calls[0][0].temperatureRegister2).toBeNull();
  });
});

/**
 * Every user-facing string in the modal resolves through React Intl, so a
 * non-English locale sees translated text. Each message below is replaced with
 * a sentinel, so a string that is still hardcoded English shows up as the old
 * English text instead of the sentinel.
 */
const FORM_MESSAGE_IDS = [
  "coldStorage.addNewDevice",
  "coldStorage.room.addNew",
  "button.cancel",
  "button.update",
  "label.button.create",
  ...Object.keys(messages).filter((id) =>
    id.startsWith("coldStorage.device.form."),
  ),
];

const translatedMessages = {
  ...messages,
  ...Object.fromEntries(
    FORM_MESSAGE_IDS.map((id) => [id, `[xx] ${messages[id]}`]),
  ),
};

const t = (id) => translatedMessages[id];

const renderTranslated = (props = {}) =>
  render(
    <IntlProvider locale="en" messages={translatedMessages}>
      <AddDeviceModal
        isOpen={true}
        onClose={vi.fn()}
        onSubmit={vi.fn()}
        locations={LOCATIONS}
        {...props}
      />
    </IntlProvider>,
  );

const selectProtocol = (value) =>
  fireEvent.change(
    screen.getByLabelText(t("coldStorage.device.form.protocol.label")),
    {
      target: { value },
    },
  );

describe("AddDeviceModal translated text", () => {
  it("defines the form messages in en.json", () => {
    expect(FORM_MESSAGE_IDS.filter((id) => messages[id] === undefined)).toEqual(
      [],
    );
    expect(FORM_MESSAGE_IDS.length).toBeGreaterThan(30);
  });

  it("translates the add heading, buttons and basic fields", () => {
    renderTranslated({ onAddRoom: vi.fn() });

    [
      t("coldStorage.addNewDevice"),
      t("label.button.create"),
      t("button.cancel"),
      t("coldStorage.room.addNew"),
      t("coldStorage.device.form.section.basic"),
      t("coldStorage.device.form.section.connection"),
      t("coldStorage.device.form.section.modbus"),
      t("coldStorage.device.form.section.modbus.description"),
      t("coldStorage.device.form.section.temperature"),
      t("coldStorage.device.form.section.humidity"),
    ].forEach((text) => expect(screen.getByText(text)).toBeInTheDocument());

    [
      "name",
      "type",
      "room",
      "protocol",
      "host",
      "port",
      "slaveId",
      "temperatureRegister",
      "temperatureScale",
      "temperatureOffset",
      "humidityRegister",
      "humidityScale",
      "humidityOffset",
    ].forEach((field) =>
      expect(
        screen.getByLabelText(t(`coldStorage.device.form.${field}.label`)),
      ).toBeInTheDocument(),
    );

    expect(
      screen.getByPlaceholderText(
        t("coldStorage.device.form.name.placeholder"),
      ),
    ).toBeInTheDocument();
  });

  it("translates the helper texts", () => {
    renderTranslated();

    [
      "temperatureScale",
      "temperatureOffset",
      "humidityRegister",
      "humidityScale",
      "humidityOffset",
    ].forEach((field) =>
      expect(
        screen.getAllByText(t(`coldStorage.device.form.${field}.help`)).length,
      ).toBeGreaterThan(0),
    );
  });

  it("translates the device type options", () => {
    renderTranslated();

    ["freezer", "refrigerator", "cabinet", "other"].forEach((type) =>
      expect(
        screen.getByRole("option", {
          name: t(`coldStorage.device.form.type.${type}`),
        }),
      ).toBeInTheDocument(),
    );
  });

  it("translates the room placeholder with and without rooms", () => {
    const { unmount } = renderTranslated();
    expect(
      screen.getByRole("option", {
        name: t("coldStorage.device.form.room.select"),
      }),
    ).toBeInTheDocument();
    unmount();

    renderTranslated({ locations: [] });
    expect(
      screen.getByRole("option", {
        name: t("coldStorage.device.form.room.none"),
      }),
    ).toBeInTheDocument();
  });

  it("translates the editing heading and the update button", () => {
    renderTranslated({
      editingDevice: { id: 3, name: "Ultra-low 1", roomId: "7", host: "h" },
    });

    expect(
      screen.getByText(t("coldStorage.device.form.title.edit")),
    ).toBeInTheDocument();
    expect(screen.getByText(t("button.update"))).toBeInTheDocument();
  });

  it("translates the serial connection fields and parity options", () => {
    renderTranslated();
    selectProtocol("RTU");

    ["serialPort", "baudRate", "dataBits", "stopBits", "parity"].forEach(
      (field) =>
        expect(
          screen.getByLabelText(t(`coldStorage.device.form.${field}.label`)),
        ).toBeInTheDocument(),
    );
    ["none", "even", "odd", "mark", "space"].forEach((parity) =>
      expect(
        screen.getByRole("option", {
          name: t(`coldStorage.device.form.parity.${parity}`),
        }),
      ).toBeInTheDocument(),
    );
  });

  it("keeps no hardcoded English once every message is translated", () => {
    renderTranslated({ onAddRoom: vi.fn() });
    const english = [
      "Add New Device",
      "Create",
      "Cancel",
      "Add New Room",
      "Basic Information",
      "Connection Settings",
      "Modbus Configuration",
      "Temperature Configuration",
      "Humidity Configuration (Optional)",
      "Select a room",
      "Freezer",
      "Refrigerator",
    ];
    english.forEach((text) => expect(screen.queryByText(text)).toBeNull());
    expect(screen.queryByLabelText("Device Name *")).toBeNull();
    expect(screen.queryByLabelText("Slave ID *")).toBeNull();
    expect(screen.queryByPlaceholderText("Enter device name")).toBeNull();
  });

  it("shows the same English text as before in the en locale", () => {
    renderModal(vi.fn());

    [
      "Add New Device",
      "Basic Information",
      "Connection Settings",
      "Modbus Configuration",
      "Configure register mappings and data scaling for sensor readings",
      "Temperature Configuration",
      "Humidity Configuration (Optional)",
    ].forEach((text) => expect(screen.getByText(text)).toBeInTheDocument());
    expect(screen.getByLabelText("Device Name *")).toBeInTheDocument();
    expect(screen.getByLabelText("Room/Facility *")).toBeInTheDocument();
    expect(screen.getByLabelText("Protocol *")).toBeInTheDocument();
    expect(screen.getByLabelText("Slave ID *")).toBeInTheDocument();
    expect(screen.getByText("Select a room")).toBeInTheDocument();
  });
});
