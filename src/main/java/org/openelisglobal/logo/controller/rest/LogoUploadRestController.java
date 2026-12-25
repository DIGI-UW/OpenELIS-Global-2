/**
 * The contents of this file are subject to the Mozilla Public License Version 1.1 (the "License");
 * you may not use this file except in compliance with the License. You may obtain a copy of the
 * License at http://www.mozilla.org/MPL/
 *
 * <p>Software distributed under the License is distributed on an "AS IS" basis, WITHOUT WARRANTY OF
 * ANY KIND, either express or implied. See the License for the specific language governing rights
 * and limitations under the License.
 *
 * <p>The Original Code is OpenELIS code.
 *
 * <p>Copyright (C) ITECH, University of Washington, Seattle WA. All Rights Reserved.
 */
package org.openelisglobal.logo.controller.rest;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.apache.commons.validator.GenericValidator;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.service.servlet.reports.LogoUploadService;
import org.openelisglobal.image.service.ImageService;
import org.openelisglobal.image.valueholder.Image;
import org.openelisglobal.logo.form.LogoUploadForm;
import org.openelisglobal.siteinformation.service.SiteInformationService;
import org.openelisglobal.siteinformation.valueholder.SiteInformation;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.multipart.MultipartFile;

@Controller
@RequestMapping("/rest/logoUpload")
@PreAuthorize("hasRole('ADMIN')")
public class LogoUploadRestController {

    static final long serialVersionUID = 1L;

    @Autowired
    private ImageService imageService;
    @Autowired
    private SiteInformationService siteInformationService;
    @Autowired
    private LogoUploadService logoUploadService;

    private static final String[] ALLOWED_FIELDS = new String[] { "logoFile", "removeImage", "logoName" };

    @InitBinder
    public void initBinder(WebDataBinder binder) {
        binder.setAllowedFields(ALLOWED_FIELDS);
    }

    @PostMapping
    protected ResponseEntity<?> doPost(HttpServletRequest request,
            @ModelAttribute("logoUploadform") LogoUploadForm form) throws ServletException, IOException {
        String whichLogo = form.getLogoName();
        boolean removeImage = "true".equals(request.getParameter("removeImage"));

        return removeImage ? removeImage(whichLogo) : updateImage(form.getLogoFile(), whichLogo);
    }

    private ResponseEntity<?> removeImage(String logoName) {
        File previewFile = resolvePreviewFile(logoName);
        if (previewFile == null) {
            return ResponseEntity.badRequest().body(Map.of("error", "invalidPath"));
        }

        SiteInformation logoInformation = siteInformationService.getSiteInformationByName(logoName);
        if (logoInformation == null) {
            return ResponseEntity.status(404).body(Map.of("error", "logoNotFound"));
        }

        if (previewFile.exists() && !previewFile.delete()) {
            LogEvent.logError(this.getClass().getSimpleName(), "removeImage", "could not delete preview file");
        }

        String imageId = logoInformation.getValue();
        if (!GenericValidator.isBlankOrNull(imageId)) {
            Image image = imageService.get(imageId);

            try {
                logoUploadService.removeImage(image, logoInformation);
            } catch (LIMSRuntimeException e) {
                LogEvent.logError(e);
                return ResponseEntity.internalServerError().body(Map.of("error", "saveFailed"));
            }
        }
        return ResponseEntity.ok().build();
    }

    private ResponseEntity<?> updateImage(MultipartFile logoFile, String whichLogo) throws ServletException {
        try {
            logoUploadService.validateLogo(logoFile);
        } catch (IllegalArgumentException e) {
            LogEvent.logWarn(this.getClass().getName(), "updateImage", "Logo rejected: " + e.getMessage());
            String message = e.getMessage() != null ? e.getMessage() : "Invalid logo file";
            return ResponseEntity.badRequest().body(Map.of("error", "invalidFile", "message", message));
        }

        File previewFile = resolvePreviewFile(whichLogo);
        if (previewFile == null) {
            return ResponseEntity.badRequest().body(Map.of("error", "invalidPath"));
        }

        SiteInformation logoInformation = siteInformationService.getSiteInformationByName(whichLogo);
        if (logoInformation == null) {
            return ResponseEntity.status(404).body(Map.of("error", "logoNotFound"));
        }

        try {
            logoFile.transferTo(previewFile);
        } catch (IOException | IllegalStateException e) {
            throw new ServletException(e);
        }

        byte[] imageData;
        try {
            imageData = Files.readAllBytes(previewFile.toPath());
        } catch (IOException e) {
            LogEvent.logError(e);
            return ResponseEntity.internalServerError().body(Map.of("error", "readFailed"));
        }

        Image image = new Image();
        image.setImage(imageData);
        image.setDescription(whichLogo);

        String imageId = logoInformation.getValue();
        boolean newImage = GenericValidator.isBlankOrNull(imageId);
        try {
            logoUploadService.saveImage(image, newImage, imageId, logoInformation);
        } catch (LIMSRuntimeException e) {
            LogEvent.logError(e);
            return ResponseEntity.internalServerError().body(Map.of("error", "saveFailed"));
        }
        return ResponseEntity.ok().build();
    }

    private File resolvePreviewFile(String logoName) {
        String relativePath = imageService.getImageNameFilePath(logoName);
        if (GenericValidator.isBlankOrNull(relativePath)) {
            return null;
        }
        File previewFile = new File(imageService.getFullPreviewPath() + relativePath);
        return fileInImageDirectory(previewFile) ? previewFile : null;
    }

    private boolean fileInImageDirectory(File file) {
        try {
            Path basePath = new File(imageService.getFullPreviewPath()).getCanonicalFile().toPath();
            Path targetPath = file.getCanonicalFile().toPath();
            return targetPath.startsWith(basePath);
        } catch (IOException e) {
            LogEvent.logError(e);
            return false;
        }
    }
}
