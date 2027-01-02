package org.openelisglobal.compliance.controller.rest;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.util.DateUtil;
import org.openelisglobal.compliance.controller.rest.EnvironmentalReportPdf.Layout;
import org.openelisglobal.compliance.controller.rest.EnvironmentalReportPdf.Settings;
import org.openelisglobal.compliance.service.EnvironmentalReportRow;
import org.openelisglobal.compliance.service.EnvironmentalReportSample;
import org.openelisglobal.compliance.valueholder.ComplianceStatus;
import org.openelisglobal.microbiology.form.MicroPatientReportForm;
import org.openelisglobal.testsupport.PdfText;
import org.springframework.context.i18n.LocaleContextHolder;

/**
 * OGC-1757: one environmental report for every site. A site setting picks a
 * List or a Table for the results. Both print the lab's logo and name, the
 * order information and collection conditions that have a value, the unit with
 * the result, a Sample column only for an order with several samples, and the
 * guideline and compliance columns only when a standard applies. The List draws
 * no boxes.
 */
public class EnvironmentalReportPdfLayoutTest extends BaseWebContextSensitiveTest {

    private static final Pattern STROKED_BOX = Pattern.compile("\\bre\\s+S\\b");
    private static final Pattern FILLED_BOX = Pattern.compile("\\bre\\s+f\\b");
    private static final Pattern RULE = Pattern.compile("\\bm\\s+[-\\d.]+\\s+[-\\d.]+\\s+l\\s+S\\b");

    @Test
    public void theHeaderPrintsTheLabsLogoAndNameThenTheTitleLabNumberAndStatus() throws Exception {
        byte[] pdf = render(order(), settings(Layout.LIST, logo()));
        List<String> lines = lines(pdf);

        assertLine(lines, "W1757 Public Health Laboratory");
        assertLine(lines, "Environmental Test Results Report");
        assertLine(lines, "Lab Number: CD-1757");
        assertLine(lines, "Report status: Final");
        assertTrue("the logo is drawn", PdfText.content(pdf, 1).contains(" Do"));
        assertTrue("the lab name comes before the title",
                index(lines, "W1757 Public Health Laboratory") < index(lines, "Environmental Test Results Report"));

        assertFalse("no logo is configured",
                PdfText.content(render(order(), settings(Layout.LIST, null)), 1).contains(" Do"));
    }

    @Test
    public void anAmendedReportSaysSo() throws Exception {
        byte[] pdf = EnvironmentalReportPdf.build(order(),
                new EnvironmentalReportPdf.Amendment("CD-1757/Am.1", 1, "CD-1757", "Typo in the site"),
                settings(Layout.LIST, null));

        assertLine(lines(pdf), "Report status: Amended");
    }

    @Test
    public void theListHeadsTheAmendmentNoticeLikeEveryOtherSection() throws Exception {
        EnvironmentalReportPdf.Amendment amendment = new EnvironmentalReportPdf.Amendment("CD-1757/Am.1", 1, "CD-1757",
                "Typo in the site");
        String plain = PdfText.content(render(order(), settings(Layout.LIST, null)), 1);
        String amended = PdfText.content(EnvironmentalReportPdf.build(order(), amendment, settings(Layout.LIST, null)),
                1);

        assertEquals("the notice has its ruled heading", count(RULE, plain) + 1, count(RULE, amended));
        assertLine(lines(EnvironmentalReportPdf.build(order(), amendment, settings(Layout.LIST, null))),
                "Amendment reason: Typo in the site");
    }

    @Test
    public void theOrderInformationPrintsEachLineThatHasAValueInItsOrder() throws Exception {
        List<String> lines = lines(render(order(), settings(Layout.LIST, null)));

        List<String> expected = List.of("Department/Submitter W1757 Water Authority, Water Unit",
                "Sample Site W1757 Riverside Intake", "Collection Date/Time " + shown("2026-11-18 09:30"),
                "Collection Method Grab sample", "Sample Type and Tests Requested Drinking Water: pH, E. coli",
                "Date/Time Received " + shown("2026-11-18 11:05"), "Requester Kevin Isom");
        int previous = -1;
        for (String line : expected) {
            int at = index(lines, line);
            assertTrue("'" + line + "' in " + lines, at >= 0);
            assertTrue("'" + line + "' follows the line before it in " + lines, at > previous);
            previous = at;
        }
    }

    @Test
    public void anOrderInformationLineWithoutAValueIsLeftOut() throws Exception {
        ComplianceReportOrderDTO order = order();
        order.setSubmitter(null);
        order.setCollectionMethod("");
        order.setRequester(null);
        order.setGpsCoordinates(null);

        List<String> lines = lines(render(order, settings(Layout.TABLE, null)));
        String text = String.join("\n", lines);

        assertFalse(text, text.contains("Department/Submitter"));
        assertFalse(text, text.contains("Collection Method"));
        assertFalse(text, text.contains("Requester"));
        assertFalse(text, text.contains("GPS"));
        assertFalse("no label with an empty marker for a missing value: " + text,
                lines.stream().anyMatch(line -> line.matches(".*\\p{L}.* –$")));
    }

    @Test
    public void theCollectionConditionsPrintWithTheirUnitAndOnlyWhenFilledIn() throws Exception {
        ComplianceReportOrderDTO order = order();
        order.setWaterTemp("18.5");
        order.setAmbientTemp(null);
        order.setWeather("Sunny");
        order.setPreservation("");
        order.setFieldNotes("Tap ran two minutes");

        for (Layout layout : Layout.values()) {
            List<String> lines = lines(render(order, settings(layout, null)));

            assertLine(lines, "COLLECTION CONDITIONS");
            assertLine(lines, "Water Temp 18.5 °C");
            assertLine(lines, "Weather Sunny");
            assertLine(lines, "Field Notes Tap ran two minutes");
            String text = String.join("\n", lines);
            assertFalse(layout + ": " + text, text.contains("Ambient Temp"));
            assertFalse(layout + ": " + text, text.contains("Preservation"));
        }
    }

    @Test
    public void aTemperatureThatCarriesItsUnitIsNotGivenItTwice() throws Exception {
        ComplianceReportOrderDTO order = order();
        order.setWaterTemp("21 °C");

        assertLine(lines(render(order, settings(Layout.LIST, null))), "Water Temp 21 °C");
    }

    @Test
    public void anOrderWithoutCollectionConditionsHasNoSectionForThem() throws Exception {
        ComplianceReportOrderDTO order = order();
        order.setWaterTemp(null);
        order.setAmbientTemp(null);
        order.setWeather(null);
        order.setPreservation(null);
        order.setFieldNotes(null);

        String text = PdfText.of(render(order, settings(Layout.TABLE, null)));

        assertFalse(text, text.contains("COLLECTION CONDITIONS"));
    }

    @Test
    public void theResultsReadParameterMethodResultWithTheUnitInTheResult() throws Exception {
        for (Layout layout : Layout.values()) {
            List<String> lines = lines(render(order(), settings(layout, null)));

            assertLine(lines, "Parameter Method Result");
            assertLine(lines, "pH Electrode 7.2");
            assertLine(lines, "E. coli Membrane filtration 5 CFU/100 mL");
            assertLine(lines, "Odour Panel Positive");
            assertFalse(layout + ": no Unit column in " + lines,
                    lines.stream().anyMatch(line -> line.startsWith("Parameter") && line.contains("Unit")));
            assertFalse(layout + ": one sample, no sample heading in " + lines,
                    lines.stream().anyMatch(line -> line.startsWith("1. Drinking Water")));
        }
    }

    @Test
    public void anOrderWithSeveralSamplesNamesTheSampleOfEachResult() throws Exception {
        ComplianceReportOrderDTO order = order();
        List<EnvironmentalReportRow> rows = new ArrayList<>(order.getReportRows());
        rows.add(new EnvironmentalReportRow("2", "Waste Water", "Lead", "0.02", "mg/L", "AAS", null, null));
        order.setReportRows(rows);
        order.setRequestedSamples(
                List.of(new EnvironmentalReportSample("1", "Drinking Water", List.of("pH", "E. coli")),
                        new EnvironmentalReportSample("2", "Waste Water", List.of("Lead"))));

        List<String> table = lines(render(order, settings(Layout.TABLE, null)));
        assertLine(table, "Sample Parameter Method Result");
        assertLine(table, "2. Waste Water Lead AAS 0.02 mg/L");

        List<String> list = lines(render(order, settings(Layout.LIST, null)));
        assertLine(list, "Parameter Method Result");
        assertTrue("a heading for each sample, before its results: " + list,
                index(list, "1. Drinking Water") < index(list, "pH Electrode 7.2")
                        && index(list, "pH Electrode 7.2") < index(list, "2. Waste Water")
                        && index(list, "2. Waste Water") < index(list, "Lead AAS 0.02 mg/L"));
        assertLine(list, "Sample Type and Tests Requested 1. Drinking Water: pH, E. coli");
        assertLine(list, "2. Waste Water: Lead");
    }

    @Test
    public void theGuidelineAndComplianceColumnsPrintOnlyWhenAStandardApplies() throws Exception {
        for (Layout layout : Layout.values()) {
            String results = PdfText.of(render(order(), settings(layout, null))).replaceAll("\\s+", " ");
            assertFalse(layout + ": " + results, results.contains("Guideline"));
            assertTrue(layout + ": " + results, results.contains("not a statement of conformity"));

            ComplianceReportOrderDTO certificate = order();
            certificate.setReportKind(ComplianceReportOrderDTO.KIND_COMPLIANCE);
            certificate.setStandardName("W1757 Drinking Water Standard");
            certificate.setReportRows(List.of(new EnvironmentalReportRow("1", "Drinking Water", "pH", "7.2", null,
                    "Electrode", "6.5 - 8.5", ComplianceStatus.COMPLIANT)));
            List<String> lines = lines(render(certificate, settings(layout, null)));
            assertLine(lines, "Parameter Method Result Guideline value Status");
            assertLine(lines, "pH Electrode 7.2 6.5 - 8.5 Compliant");
            assertLine(lines, "Standard W1757 Drinking Water Standard");
        }
    }

    @Test
    public void theListLayoutDrawsNoBoxesAndTheTableLayoutKeepsItsGrid() throws Exception {
        ComplianceReportOrderDTO certificate = order();
        certificate.setReportKind(ComplianceReportOrderDTO.KIND_COMPLIANCE);
        certificate.setStandardName("W1757 Drinking Water Standard");

        String list = PdfText.content(render(certificate, settings(Layout.LIST, logo())), 1);
        assertFalse("no boxed cells in the List", STROKED_BOX.matcher(list).find());
        assertFalse("no filled header cells in the List", FILLED_BOX.matcher(list).find());

        String table = PdfText.content(render(certificate, settings(Layout.TABLE, logo())), 1);
        assertTrue("the Table keeps its boxed cells", STROKED_BOX.matcher(table).find());
        assertTrue("the Table keeps its filled header", FILLED_BOX.matcher(table).find());
    }

    @Test
    public void everySectionHeadingStartsAtTheSameMargin() throws Exception {
        for (Layout layout : Layout.values()) {
            byte[] pdf = render(order(), settings(layout, logo()));
            float results = PdfText.leftOf(pdf, 1, "RESULTS");

            assertTrue(layout + ": the RESULTS heading is on page 1", results >= 0);
            assertEquals(layout + ": ORDER INFORMATION", results, PdfText.leftOf(pdf, 1, "ORDER INFORMATION"), 0.5f);
            assertEquals(layout + ": SIGNATURES", results, PdfText.leftOf(pdf, 1, "SIGNATURES"), 0.5f);
        }
    }

    @Test
    public void theSignaturesPrintOnTheFirstPageWhenTheyFit() throws Exception {
        for (Layout layout : Layout.values()) {
            byte[] pdf = render(order(), settings(layout, logo()));

            assertEquals(layout + ": " + PdfText.of(pdf), 1, PdfText.pageCount(pdf));
            assertTrue(PdfText.ofPage(pdf, 1).contains("Lab Manager"));
        }
    }

    /**
     * A microbiology case's released results print under RESULTS, before the
     * statement on conformity; an order whose only results are microbiology does
     * not say it has none.
     */
    @Test
    public void microbiologyResultsPrintUnderResultsBeforeTheStatement() throws Exception {
        for (Layout layout : Layout.values()) {
            List<String> lines = lines(render(microbiologyOnly(), settings(layout, null)));

            assertFalse(layout + ": " + lines, lines.contains("No validated results."));
            int culture = startingWith(lines, "W1757-PLATE");
            assertTrue(layout + ": the culture prints in " + lines, culture >= 0);
            assertTrue(layout + ": under RESULTS in " + lines,
                    index(lines, "RESULTS") >= 0 && index(lines, "RESULTS") < culture);
            assertTrue(layout + ": before the statement in " + lines,
                    culture < startingWith(lines, "This report gives the results"));
        }
    }

    /**
     * The List prints microbiology results in the sizes of its own lines, without
     * boxes: never the 11 pt of a Table's section title.
     */
    @Test
    public void theListPrintsMicrobiologyResultsLikeItsOwnLines() throws Exception {
        String content = PdfText.content(render(microbiologyOnly(), settings(Layout.LIST, null)), 1);

        assertFalse(content, Pattern.compile("\\s11(\\.0+)?\\s+Tf\\b").matcher(content).find());
        assertEquals(0, count(STROKED_BOX, content));
    }

    @Test
    public void aMicrobiologyResultFromAReferenceLaboratoryNamesThatLaboratory() throws Exception {
        ComplianceReportOrderDTO order = microbiologyOnly();
        MicroPatientReportForm report = order.getMicrobiology().get(0);
        report.initial.add(new MicroPatientReportForm.Test("a1", "TB",
                List.of(new MicroPatientReportForm.Value("r1", null, "MTB", "Detected")), "QMRL"));
        report.initial.add(new MicroPatientReportForm.Test("a2", "Gram",
                List.of(new MicroPatientReportForm.Value("r2", null, "Stain", "Negative")), null));

        for (Layout layout : Layout.values()) {
            String text = PdfText.of(render(order, settings(layout, null))).replaceAll("\\s+", " ");

            assertTrue(layout + ": " + text, text.contains("TB (Performed at QMRL)"));
            assertTrue(layout + ": " + text, text.contains("Gram / Stain"));
            assertEquals(layout + ": " + text, 1, count(Pattern.compile("Performed at"), text));
        }
    }

    @Test
    public void aCultureIdentificationAndSusceptibilityFromAReferenceLaboratoryNameThatLaboratory() throws Exception {
        ComplianceReportOrderDTO order = microbiologyOnly();
        MicroPatientReportForm report = order.getMicrobiology().get(0);
        report.cultures.add(new MicroPatientReportForm.Culture("c2", "W1757-REFERRED", "NO_GROWTH", null, null, null,
                null, new MicroPatientReportForm.Lab("QMRL", "C-1", null)));
        report.isolates.add(new MicroPatientReportForm.Isolate("i1", "ISO-1", "Escherichia coli", List.of(), 0,
                new MicroPatientReportForm.Lab("QMRL", "ID-1", null),
                List.of(new MicroPatientReportForm.Lab("QMRL", null, List.of("Ciprofloxacin")))));

        for (Layout layout : Layout.values()) {
            String text = PdfText.of(render(order, settings(layout, null))).replaceAll("\\s+", " ");

            for (String line : List.of("Performed at QMRL, lab number C-1", "Performed at QMRL, lab number ID-1",
                    "Ciprofloxacin: Performed at QMRL")) {
                assertTrue(layout + ": '" + line + "' in " + text, text.contains(line));
            }
            assertEquals(layout + ": " + text, 3, count(Pattern.compile("Performed at"), text));
        }
    }

    @Test
    public void aColonyCountAndAManualInterpretationPrintAsOnThePatientReport() throws Exception {
        ComplianceReportOrderDTO order = microbiologyOnly();
        MicroPatientReportForm report = order.getMicrobiology().get(0);
        report.cultures.add(
                new MicroPatientReportForm.Culture("c2", "W1757-GROWTH", "GROWTH", null, null, null, "Heavy", null));
        report.isolates.add(new MicroPatientReportForm.Isolate("i1", "ISO-1", "Escherichia coli",
                List.of(new MicroPatientReportForm.Susceptibility("ab1", "Ampicillin", "rd1", "run1", "18", "mm",
                        "SUSCEPTIBLE", "EUCAST", "2026-2026.4", null, null, true, null)),
                1));

        for (Layout layout : Layout.values()) {
            String text = PdfText.of(render(order, settings(layout, null))).replaceAll("\\s+", " ");

            assertTrue(layout + ": " + text, text.contains("Colony count: Heavy"));
            assertTrue(layout + ": " + text, text.contains("Susceptible †"));
            assertTrue(layout + ": " + text, text.contains("† Interpreted by the laboratory"));
            assertFalse(layout + ": " + text, text.contains("EUCAST"));
        }
    }

    @Test
    public void microbiologyResultsReadInTheReadersLanguage() throws Exception {
        LocaleContextHolder.setLocale(Locale.FRENCH);
        try {
            String text = PdfText.of(render(microbiologyOnly(), settings(Layout.LIST, null)));

            for (String french : List.of("Param\u00e8tre", "Seuil", "Absence de croissance", "Publi\u00e9")) {
                assertTrue(french + " in " + text, text.contains(french));
            }
            for (String english : List.of("Threshold", "No growth", "Released")) {
                assertFalse(english + " in " + text, text.contains(english));
            }
        } finally {
            LocaleContextHolder.resetLocaleContext();
        }
    }

    /**
     * Every result count from one page to well past it is rendered, so the page
     * break lands on the signatures for some count in each layout, whatever the row
     * heights are.
     */
    @Test
    public void theSignaturesAreNeverSplitFromTheirHeading() throws Exception {
        for (Layout layout : Layout.values()) {
            for (int count = 20; count <= 70; count++) {
                ComplianceReportOrderDTO order = order();
                List<EnvironmentalReportRow> rows = new ArrayList<>();
                for (int i = 1; i <= count; i++) {
                    rows.add(new EnvironmentalReportRow("1", "Drinking Water", "W1757 parameter " + i,
                            String.valueOf(i), "mg/L", "Method", null, null));
                }
                order.setReportRows(rows);

                byte[] pdf = render(order, settings(layout, null));
                int pages = PdfText.pageCount(pdf);
                int headingPage = 0;
                for (int page = 1; page <= pages; page++) {
                    if (PdfText.ofPage(pdf, page).contains("SIGNATURES")) {
                        headingPage = page;
                    }
                }
                assertTrue(layout + " with " + count + " results: the heading prints", headingPage > 0);
                String withHeading = PdfText.ofPage(pdf, headingPage);
                assertTrue(
                        layout + " with " + count + " results: both signatures sit with their heading: " + withHeading,
                        withHeading.contains("Lab Analyst") && withHeading.contains("Lab Manager"));
            }
        }
    }

    private static byte[] render(ComplianceReportOrderDTO order, Settings settings) throws Exception {
        return EnvironmentalReportPdf.build(order, null, settings);
    }

    private static Settings settings(Layout layout, byte[] logo) {
        return new Settings("W1757 Public Health Laboratory", logo, null, layout);
    }

    private static ComplianceReportOrderDTO order() {
        ComplianceReportOrderDTO order = new ComplianceReportOrderDTO();
        order.setLabNumber("CD-1757");
        order.setReportKind(ComplianceReportOrderDTO.KIND_RESULTS);
        order.setSubmitter("W1757 Water Authority, Water Unit");
        order.setSiteName("W1757 Riverside Intake");
        order.setCollectionDate("2026-11-18 09:30");
        order.setCollectionMethod("Grab sample");
        order.setRequestedSamples(
                List.of(new EnvironmentalReportSample("1", "Drinking Water", List.of("pH", "E. coli"))));
        order.setReceivedDate("2026-11-18 11:05");
        order.setRequester("Kevin Isom");
        order.setReportRows(List.of(
                new EnvironmentalReportRow("1", "Drinking Water", "pH", "7.2", null, "Electrode", null, null),
                new EnvironmentalReportRow("1", "Drinking Water", "E. coli", "5", "CFU/100 mL", "Membrane filtration",
                        null, null),
                new EnvironmentalReportRow("1", "Drinking Water", "Odour", "Positive", "TON", "Panel", null, null)));
        return order;
    }

    private static ComplianceReportOrderDTO microbiologyOnly() {
        MicroPatientReportForm report = new MicroPatientReportForm();
        report.labUnitName = "W1757 Water Microbiology";
        report.cultures.add(new MicroPatientReportForm.Culture("c1", "W1757-PLATE", "NO_GROWTH", null, null, null));
        ComplianceReportOrderDTO order = order();
        order.setReportRows(List.of());
        order.setMicrobiology(List.of(report));
        return order;
    }

    private static byte[] logo() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(60, 40, BufferedImage.TYPE_INT_RGB), "png", out);
        return out.toByteArray();
    }

    private static List<String> lines(byte[] pdf) throws Exception {
        return Arrays.stream(PdfText.of(pdf).split("\n")).map(String::trim).filter(line -> !line.isEmpty()).toList();
    }

    private static String shown(String stored) {
        return EnvironmentalReportPdf.shownDateTime(stored, DateUtil.getDateTimeFormat());
    }

    private static long count(Pattern pattern, String content) {
        return pattern.matcher(content).results().count();
    }

    private static int startingWith(List<String> lines, String start) {
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).startsWith(start)) {
                return i;
            }
        }
        return -1;
    }

    private static int index(List<String> lines, String line) {
        return lines.indexOf(line);
    }

    private static void assertLine(List<String> lines, String line) {
        assertTrue("'" + line + "' in " + lines, lines.contains(line));
    }
}
