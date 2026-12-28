package org.openelisglobal.microbiology.service;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.MultiFormatWriter;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.common.BitMatrix;
import java.io.ByteArrayOutputStream;
import org.openelisglobal.labelpreset.valueholder.BarcodeType;
import org.openpdf.text.Image;

/**
 * The barcode of a microbiology container label, sized as
 * {@link MicroContainerLabelServiceImpl} prints it: a Code 128 symbol fitted
 * into the label's width and half its height, or a QR or DataMatrix square at
 * the label's left.
 */
public final class MicroContainerLabelSymbol {

    /**
     * A container code shaped like the ones the labels carry: the container kind,
     * the case's UUID and the row's UUID, 77 characters.
     */
    public static final String EXAMPLE_CODE = "PLT-6f1c2a9e-3b7d-4c5a-8e2f-9d4b1a7c3e60-b2e8d5f1-7a4c-4e9b-a3d6-1c8f5e2b9a47";

    private final Image image;
    private final BitMatrix matrix;

    private MicroContainerLabelSymbol(Image image, BitMatrix matrix) {
        this.image = image;
        this.matrix = matrix;
    }

    /**
     * The symbol for {@code code}, scaled for a label {@code width} by
     * {@code height} points and placed 3 points from its lower left corner.
     */
    public static MicroContainerLabelSymbol of(String code, BarcodeType type, float width, float height)
            throws Exception {
        BarcodeFormat format = switch (type) {
        case CODE_128 -> BarcodeFormat.CODE_128;
        case QR -> BarcodeFormat.QR_CODE;
        case DATAMATRIX -> BarcodeFormat.DATA_MATRIX;
        };
        boolean linear = type == BarcodeType.CODE_128;
        BitMatrix matrix = new MultiFormatWriter().encode(code, format, 600, linear ? 200 : 600);
        ByteArrayOutputStream imageBytes = new ByteArrayOutputStream();
        MatrixToImageWriter.writeToStream(matrix, "PNG", imageBytes);
        Image image = Image.getInstance(imageBytes.toByteArray());
        float squareSize = squareSize(width, height);
        image.scaleToFit(linear ? width - 6 : squareSize, linear ? height / 2 : squareSize);
        image.setAbsolutePosition(3, 3);
        return new MicroContainerLabelSymbol(image, matrix);
    }

    /**
     * The side of a QR or DataMatrix symbol; the label's text starts to its right.
     */
    public static float squareSize(float width, float height) {
        return Math.min(height - 6, width * .45f);
    }

    public Image getImage() {
        return image;
    }

    /**
     * The width in millimetres of the narrowest bar of {@code code} printed as Code
     * 128 on a container label of this size (OGC-1445).
     */
    public static float narrowestCode128BarMm(String code, float widthMm, float heightMm) {
        MicroContainerLabelSymbol symbol;
        try {
            symbol = of(code, BarcodeType.CODE_128, widthMm * 72f / 25.4f, heightMm * 72f / 25.4f);
        } catch (Exception error) {
            throw new IllegalStateException("MICROBIOLOGY_LABEL_PRINT", error);
        }
        int narrowest = Integer.MAX_VALUE;
        int run = 0;
        for (int x = 0; x <= symbol.matrix.getWidth(); x++) {
            if (x < symbol.matrix.getWidth() && symbol.matrix.get(x, 0)) {
                run++;
            } else if (run > 0) {
                narrowest = Math.min(narrowest, run);
                run = 0;
            }
        }
        return narrowest * symbol.image.getScaledWidth() / symbol.matrix.getWidth() * 25.4f / 72f;
    }
}
