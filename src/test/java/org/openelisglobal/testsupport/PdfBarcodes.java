package org.openelisglobal.testsupport;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.Result;
import com.google.zxing.client.j2se.BufferedImageLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import java.awt.image.BufferedImage;
import java.util.Map;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;

/**
 * Barcodes on a generated label PDF, read the way a printer and scanner see
 * them.
 */
public final class PdfBarcodes {

    private PdfBarcodes() {
    }

    /**
     * Decodes the left {@code widthShare} of a page rendered at {@code dpi}. ZXing
     * finds a DataMatrix by growing a white rectangle from the image centre, which
     * on a label lands between the symbol and its text; a hand scanner is aimed at
     * the symbol, so the tests decode the symbol's side of the label.
     */
    public static Result decode(byte[] pdf, int pageIndex, float dpi, ImageType imageType, float widthShare)
            throws Exception {
        BufferedImage page;
        try (PDDocument document = Loader.loadPDF(pdf)) {
            page = new PDFRenderer(document).renderImageWithDPI(pageIndex, dpi, imageType);
        }
        page = page.getSubimage(0, 0, Math.round(page.getWidth() * widthShare), page.getHeight());
        BinaryBitmap bitmap = new BinaryBitmap(new HybridBinarizer(new BufferedImageLuminanceSource(page)));
        return new MultiFormatReader().decode(bitmap, Map.of(DecodeHintType.TRY_HARDER, Boolean.TRUE));
    }

    /**
     * The width in millimetres from the first bar to the last of the linear barcode
     * on the first page: the row with the most black and white edges, rendered at
     * 2400 dpi. Divided by the barcode's module count, it is the printed width of
     * its narrowest bar.
     */
    public static float barSpanMm(byte[] pdf) throws Exception {
        float dpi = 2400;
        BufferedImage page;
        try (PDDocument document = Loader.loadPDF(pdf)) {
            page = new PDFRenderer(document).renderImageWithDPI(0, dpi, ImageType.BINARY);
        }
        int bestRow = 0;
        int bestEdges = -1;
        for (int y = 0; y < page.getHeight(); y++) {
            int edges = 0;
            for (int x = 1; x < page.getWidth(); x++) {
                if (isDark(page, x, y) != isDark(page, x - 1, y)) {
                    edges++;
                }
            }
            if (edges > bestEdges) {
                bestEdges = edges;
                bestRow = y;
            }
        }
        int first = -1;
        int last = -1;
        for (int x = 0; x < page.getWidth(); x++) {
            if (isDark(page, x, bestRow)) {
                if (first < 0) {
                    first = x;
                }
                last = x;
            }
        }
        return (last - first + 1) * 25.4f / dpi;
    }

    private static boolean isDark(BufferedImage image, int x, int y) {
        return (image.getRGB(x, y) & 0xFF) < 128;
    }
}
