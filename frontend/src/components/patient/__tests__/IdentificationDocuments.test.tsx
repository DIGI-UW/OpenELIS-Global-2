import React from "react";
import { fireEvent, render, screen, within } from "@testing-library/react";
import { IntlProvider } from "react-intl";
import { beforeEach, describe, expect, it, vi } from "vitest";

import IdentificationDocuments from "../IdentificationDocuments";
import {
  getFromOpenElisServer,
  putToOpenElisServer,
  deleteFromOpenElisServer,
} from "../../utils/Utils";
import messages from "../../../languages/en.json";

vi.mock("../../utils/Utils", () => ({
  getFromOpenElisServer: vi.fn(),
  putToOpenElisServer: vi.fn(),
  deleteFromOpenElisServer: vi.fn(),
}));

vi.mock("../photoManagement/uploadPhoto/ImagePreviewModal", () => ({
  default: () => null,
}));

const patientDocument = {
  id: "doc-1",
  category: "NATIONAL_ID",
  description: "Test document",
  thumbnail: "data:image/png;base64,test",
};

const renderComponent = () =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <IdentificationDocuments
        patientId="patient-1"
        onDocumentsChange={vi.fn()}
      />
    </IntlProvider>,
  );

const cardButton = (name: string) => {
  const card = screen.getByText("Test document").closest(".id-document-card");

  return within(card as HTMLElement).getByRole("button", { name });
};

const getVisibleModal = (heading: string) => {
  const headingElement = screen.getByText(heading);
  const modal = headingElement.closest(".cds--modal");

  expect(modal).toBeInTheDocument();
  expect(modal).toHaveClass("is-visible");

  return within(modal as HTMLElement);
};

describe("IdentificationDocuments", () => {
  beforeEach(() => {
    vi.clearAllMocks();

    vi.mocked(getFromOpenElisServer).mockImplementation((_url, callback) =>
      callback([patientDocument]),
    );
  });

  describe("Save document", () => {
    const openEditModal = () => {
      renderComponent();
      fireEvent.click(cardButton("Edit"));

      return getVisibleModal("Edit Document");
    };

    it("keeps the edit window open and shows an error when saving returns 404", () => {
      const editWindow = openEditModal();

      vi.mocked(putToOpenElisServer).mockImplementation(
        (_url, _body, callback) => callback(404),
      );

      fireEvent.click(editWindow.getByRole("button", { name: "Save" }));

      const updatedEditWindow = getVisibleModal("Edit Document");

      expect(
        updatedEditWindow.getByText("Error While saving"),
      ).toBeInTheDocument();
    });

    it("closes the edit window when saving returns 200", () => {
      const editWindow = openEditModal();

      vi.mocked(putToOpenElisServer).mockImplementation(
        (_url, _body, callback) => callback(200),
      );

      fireEvent.click(editWindow.getByRole("button", { name: "Save" }));

      expect(
        document.querySelector(".cds--modal.is-visible"),
      ).not.toBeInTheDocument();
    });
  });

  describe("Delete document", () => {
    const openDeleteModal = () => {
      renderComponent();
      fireEvent.click(cardButton("Delete"));

      return getVisibleModal("Delete Document");
    };

    it("keeps the delete window open and shows an error when deleting returns 404", () => {
      const deleteWindow = openDeleteModal();

      vi.mocked(deleteFromOpenElisServer).mockImplementation((_url, callback) =>
        callback(404),
      );

      fireEvent.click(
        deleteWindow.getByRole("button", { name: "danger Delete" }),
      );

      const updatedDeleteWindow = getVisibleModal("Delete Document");

      expect(
        updatedDeleteWindow.getByText("Error while Deleting"),
      ).toBeInTheDocument();
    });

    it("keeps the delete window open and shows an error when deleting returns 0", () => {
      const deleteWindow = openDeleteModal();

      vi.mocked(deleteFromOpenElisServer).mockImplementation((_url, callback) =>
        callback(0),
      );

      fireEvent.click(
        deleteWindow.getByRole("button", { name: "danger Delete" }),
      );

      const updatedDeleteWindow = getVisibleModal("Delete Document");

      expect(
        updatedDeleteWindow.getByText("Error while Deleting"),
      ).toBeInTheDocument();
    });

    it("closes the delete window when deleting returns 200", () => {
      const deleteWindow = openDeleteModal();

      vi.mocked(deleteFromOpenElisServer).mockImplementation((_url, callback) =>
        callback(200),
      );

      fireEvent.click(
        deleteWindow.getByRole("button", { name: "danger Delete" }),
      );

      expect(
        document.querySelector(".cds--modal.is-visible"),
      ).not.toBeInTheDocument();
    });
  });
});
