package org.openelisglobal.coldstorage.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;
import java.time.temporal.WeekFields;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import org.openelisglobal.alert.service.AlertService;
import org.openelisglobal.alert.valueholder.Alert;
import org.openelisglobal.coldstorage.service.dto.FreezerDailyLogData;
import org.openelisglobal.coldstorage.service.dto.FreezerMonthlyLogData;
import org.openelisglobal.coldstorage.service.dto.FreezerWeeklyLogData;
import org.openelisglobal.coldstorage.valueholder.Freezer;
import org.openelisglobal.coldstorage.valueholder.FreezerReading;
import org.openelisglobal.siteinformation.service.SiteInformationService;
import org.openelisglobal.siteinformation.valueholder.SiteInformation;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class FreezerReportServiceImpl implements FreezerReportService {

    @Autowired
    private FreezerReadingService freezerReadingService;

    @Autowired
    private FreezerService freezerService;

    @Autowired
    private AlertService alertService;

    @Autowired
    private SiteInformationService siteInformationService;

    private static final DateTimeFormatter DATE_TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter MONTH_YEAR_FORMATTER = DateTimeFormatter.ofPattern("MMMM yyyy",
            Locale.ENGLISH);
    private static final DateTimeFormatter MONTH_DAY_FORMATTER = DateTimeFormatter.ofPattern("MMM dd", Locale.ENGLISH);
    // Single locale source for all week-number/label math and display, so
    // boundary calculations (weekOfMonth) and rendered labels never disagree.
    private static final Locale REPORT_LOCALE = Locale.ENGLISH;
    private static final WeekFields WEEK_FIELDS = WeekFields.of(REPORT_LOCALE);

    @Override
    public List<FreezerDailyLogData> generateDailyLogData(Long freezerId, LocalDate startDate, LocalDate endDate) {
        ZoneId zone = ZoneId.systemDefault();
        OffsetDateTime startDateTime = startDate.atStartOfDay(zone).toOffsetDateTime();
        // Exclusive next-midnight boundary (minus 1ns so the underlying inclusive
        // BETWEEN query still captures the very last instant of endDate) instead of
        // inclusive 23:59:59, which left a sub-second gap
        // (23:59:59.001-23:59:59.999999999) unreported.
        OffsetDateTime endDateTime = endDate.plusDays(1).atStartOfDay(zone).toOffsetDateTime().minusNanos(1);

        List<Freezer> freezersToCheck = freezerId != null
                ? freezerService.findById(freezerId).map(List::of).orElse(List.of())
                : freezerService.getAllFreezersForReporting();

        List<FreezerDailyLogData> result = new ArrayList<>();
        for (Freezer freezer : freezersToCheck) {
            List<FreezerReading> readings = freezerReadingService.getReadingsBetween(freezer.getId(), startDateTime,
                    endDateTime);
            if (readings.isEmpty()) {
                continue;
            }
            // Batch-fetch alerts for this freezer once instead of once per reading
            // (previously an N+1: checkIfAlertExistsAtTime queried alerts per reading).
            List<Alert> freezerAlerts = alertService.getAlertsByEntity("Freezer", freezer.getId());
            for (FreezerReading reading : readings) {
                result.add(mapToDailyLogData(reading, freezerAlerts));
            }
        }

        return result;
    }

    @Override
    public byte[] generatePdfReport(String reportType, Long freezerId, LocalDate startDate, LocalDate endDate) {
        FreezerTemperatureReportPdf.Heading heading = buildHeading(freezerId, startDate, endDate, reportType);
        return switch (reportType.toLowerCase()) {
        case "daily", "dailylog", "freezerdailylogreport" ->
            FreezerTemperatureReportPdf.daily(heading, generateDailyLogData(freezerId, startDate, endDate));
        case "weekly", "weeklylog" ->
            FreezerTemperatureReportPdf.weekly(heading, generateWeeklyLogData(freezerId, startDate, endDate));
        case "monthly", "monthlylog" ->
            FreezerTemperatureReportPdf.monthly(heading, generateMonthlyLogData(freezerId, startDate, endDate));
        default -> throw new IllegalArgumentException("Unknown report type: " + reportType);
        };
    }

    @Override
    public List<FreezerWeeklyLogData> generateWeeklyLogData(Long freezerId, LocalDate startDate, LocalDate endDate) {
        // Get all daily readings first
        List<FreezerDailyLogData> dailyData = generateDailyLogData(freezerId, startDate, endDate);

        // Group by month-year and week number
        Map<String, Map<Integer, List<FreezerDailyLogData>>> groupedData = dailyData.stream()
                .collect(Collectors.groupingBy(FreezerDailyLogData::getMonthYear,
                        Collectors.groupingBy(FreezerDailyLogData::getWeekNumber)));

        List<FreezerWeeklyLogData> weeklyData = new ArrayList<>();

        for (Map.Entry<String, Map<Integer, List<FreezerDailyLogData>>> monthEntry : groupedData.entrySet()) {
            for (Map.Entry<Integer, List<FreezerDailyLogData>> weekEntry : monthEntry.getValue().entrySet()) {
                FreezerWeeklyLogData weekly = aggregateWeeklyData(weekEntry.getValue());
                weeklyData.add(weekly);
            }
        }

        // Sort by year, month, week number
        weeklyData.sort((a, b) -> {
            int yearCompare = extractYear(a.getMonthYear()).compareTo(extractYear(b.getMonthYear()));
            if (yearCompare != 0)
                return yearCompare;

            int monthCompare = extractMonth(a.getMonthYear()).compareTo(extractMonth(b.getMonthYear()));
            if (monthCompare != 0)
                return monthCompare;

            return a.getWeekNumber().compareTo(b.getWeekNumber());
        });

        return weeklyData;
    }

    @Override
    public List<FreezerMonthlyLogData> generateMonthlyLogData(Long freezerId, LocalDate startDate, LocalDate endDate) {
        // Get all daily readings first
        List<FreezerDailyLogData> dailyData = generateDailyLogData(freezerId, startDate, endDate);

        // Group by month-year
        Map<String, List<FreezerDailyLogData>> groupedData = dailyData.stream()
                .collect(Collectors.groupingBy(FreezerDailyLogData::getMonthYear));

        List<FreezerMonthlyLogData> monthlyData = new ArrayList<>();

        for (Map.Entry<String, List<FreezerDailyLogData>> entry : groupedData.entrySet()) {
            FreezerMonthlyLogData monthly = aggregateMonthlyData(entry.getValue());
            monthlyData.add(monthly);
        }

        // Sort by year, month
        monthlyData.sort((a, b) -> {
            int yearCompare = a.getYear().compareTo(b.getYear());
            if (yearCompare != 0)
                return yearCompare;
            return a.getMonth().compareTo(b.getMonth());
        });

        return monthlyData;
    }

    private FreezerWeeklyLogData aggregateWeeklyData(List<FreezerDailyLogData> dailyReadings) {
        FreezerWeeklyLogData weekly = new FreezerWeeklyLogData();

        if (dailyReadings.isEmpty()) {
            return weekly;
        }

        // Use the first reading for grouping info
        FreezerDailyLogData first = dailyReadings.get(0);
        weekly.setMonthYear(first.getMonthYear());
        weekly.setWeekNumber(first.getWeekNumber());
        weekly.setWeekPeriod(first.getWeekPeriod());
        weekly.setYear(first.getYear());
        weekly.setMonth(first.getMonth());

        // Calculate aggregates
        weekly.setReadingCount(dailyReadings.size());

        List<BigDecimal> temperatures = new ArrayList<>();
        List<BigDecimal> humidities = new ArrayList<>();
        int normalCount = 0;
        int warningCount = 0;
        int criticalCount = 0;
        int alertCount = 0;

        for (FreezerDailyLogData reading : dailyReadings) {
            if (reading.getTemperature() != null) {
                temperatures.add(reading.getTemperature());
            }
            if (reading.getHumidity() != null) {
                humidities.add(reading.getHumidity());
            }

            String status = reading.getStatus();
            if ("NORMAL".equals(status))
                normalCount++;
            else if ("WARNING".equals(status))
                warningCount++;
            else if ("CRITICAL".equals(status))
                criticalCount++;

            if (Boolean.TRUE.equals(reading.getAlertTriggered())) {
                alertCount++;
            }
        }

        // Calculate temperature statistics
        if (!temperatures.isEmpty()) {
            weekly.setAvgTemperature(average(temperatures));
            weekly.setMinTemperature(temperatures.stream().min(BigDecimal::compareTo).orElse(null));
            weekly.setMaxTemperature(temperatures.stream().max(BigDecimal::compareTo).orElse(null));
        }

        // Calculate humidity average
        if (!humidities.isEmpty()) {
            weekly.setAvgHumidity(average(humidities));
        }

        weekly.setNormalCount(normalCount);
        weekly.setWarningCount(warningCount);
        weekly.setCriticalCount(criticalCount);
        weekly.setAlertCount(alertCount);

        return weekly;
    }

    private FreezerMonthlyLogData aggregateMonthlyData(List<FreezerDailyLogData> dailyReadings) {
        FreezerMonthlyLogData monthly = new FreezerMonthlyLogData();

        if (dailyReadings.isEmpty()) {
            return monthly;
        }

        // Use the first reading for grouping info
        FreezerDailyLogData first = dailyReadings.get(0);
        monthly.setMonthYear(first.getMonthYear());
        monthly.setYear(first.getYear());
        monthly.setMonth(first.getMonth());

        // Calculate aggregates
        monthly.setReadingCount(dailyReadings.size());

        // Count unique days
        long daysMonitored = dailyReadings.stream().map(FreezerDailyLogData::getDate).distinct().count();
        monthly.setDaysMonitored((int) daysMonitored);

        List<BigDecimal> temperatures = new ArrayList<>();
        List<BigDecimal> humidities = new ArrayList<>();
        int normalCount = 0;
        int warningCount = 0;
        int criticalCount = 0;
        int alertCount = 0;

        for (FreezerDailyLogData reading : dailyReadings) {
            if (reading.getTemperature() != null) {
                temperatures.add(reading.getTemperature());
            }
            if (reading.getHumidity() != null) {
                humidities.add(reading.getHumidity());
            }

            String status = reading.getStatus();
            if ("NORMAL".equals(status))
                normalCount++;
            else if ("WARNING".equals(status))
                warningCount++;
            else if ("CRITICAL".equals(status))
                criticalCount++;

            if (Boolean.TRUE.equals(reading.getAlertTriggered())) {
                alertCount++;
            }
        }

        // Calculate temperature statistics
        if (!temperatures.isEmpty()) {
            monthly.setAvgTemperature(average(temperatures));
            monthly.setMinTemperature(temperatures.stream().min(BigDecimal::compareTo).orElse(null));
            monthly.setMaxTemperature(temperatures.stream().max(BigDecimal::compareTo).orElse(null));
        }

        // Calculate humidity average
        if (!humidities.isEmpty()) {
            monthly.setAvgHumidity(average(humidities));
        }

        monthly.setNormalCount(normalCount);
        monthly.setWarningCount(warningCount);
        monthly.setCriticalCount(criticalCount);
        monthly.setAlertCount(alertCount);

        return monthly;
    }

    private BigDecimal average(List<BigDecimal> values) {
        if (values.isEmpty()) {
            return null;
        }
        BigDecimal sum = values.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        return sum.divide(BigDecimal.valueOf(values.size()), 2, RoundingMode.HALF_UP);
    }

    private Integer extractYear(String monthYear) {
        // Extract year from "December 2025" format
        String[] parts = monthYear.split(" ");
        return Integer.parseInt(parts[parts.length - 1]);
    }

    private Integer extractMonth(String monthYear) {
        // Extract month number from "December 2025" format
        String monthName = monthYear.split(" ")[0];
        return java.time.Month.valueOf(monthName.toUpperCase()).getValue();
    }

    private FreezerTemperatureReportPdf.Heading buildHeading(Long freezerId, LocalDate startDate, LocalDate endDate,
            String reportType) {
        SiteInformation siteName = siteInformationService.getSiteInformationByName("SiteName");
        String facilityName = siteName != null && siteName.getValue() != null && !siteName.getValue().isBlank()
                ? siteName.getValue()
                : "Laboratory";

        String freezerName = "All Freezers";
        if (freezerId != null) {
            Freezer freezer = freezerService.findById(freezerId).orElse(null);
            if (freezer != null) {
                freezerName = freezer.getName();
            }
        }

        String reportTypeDisplay = switch (reportType.toLowerCase()) {
        case "daily", "dailylog", "freezerdailylogreport" -> "Daily Log";
        case "weekly", "weeklylog" -> "Weekly Log";
        case "monthly", "monthlylog" -> "Monthly Log";
        default -> "Temperature Log";
        };

        return new FreezerTemperatureReportPdf.Heading(reportTypeDisplay, facilityName, freezerName,
                startDate.format(DATE_FORMATTER), endDate.format(DATE_FORMATTER),
                LocalDate.now().format(DATE_FORMATTER));
    }

    private FreezerDailyLogData mapToDailyLogData(FreezerReading reading, List<Alert> freezerAlerts) {
        FreezerDailyLogData data = new FreezerDailyLogData();

        OffsetDateTime recordedAt = reading.getRecordedAt();
        LocalDate date = recordedAt.toLocalDate();

        // Full timestamp
        data.setRecordedAt(recordedAt.format(DATE_TIME_FORMATTER));

        // Date grouping fields
        data.setDate(date.format(DATE_FORMATTER));
        data.setYear(date.getYear());
        data.setMonth(date.getMonthValue());
        data.setMonthYear(date.format(MONTH_YEAR_FORMATTER));

        // Week grouping fields
        int weekOfMonth = date.get(WEEK_FIELDS.weekOfMonth());
        data.setWeekNumber(weekOfMonth);
        data.setWeekPeriod(calculateWeekPeriod(date, weekOfMonth));

        // Reading data
        data.setTemperature(reading.getTemperatureCelsius());
        data.setHumidity(reading.getHumidityPercentage());
        data.setStatus(reading.getStatus() != null ? reading.getStatus().name() : "NORMAL");
        data.setAlertTriggered(checkIfAlertExistsAtTime(reading, freezerAlerts));

        return data;
    }

    private String calculateWeekPeriod(LocalDate date, int weekOfMonth) {
        LocalDate weekStart = date.with(TemporalAdjusters.previousOrSame(WEEK_FIELDS.getFirstDayOfWeek()));
        LocalDate weekEnd = weekStart.plusDays(6);

        LocalDate monthStart = date.withDayOfMonth(1);
        LocalDate monthEnd = date.withDayOfMonth(date.lengthOfMonth());
        if (weekStart.isBefore(monthStart)) {
            weekStart = monthStart;
        }
        if (weekEnd.isAfter(monthEnd)) {
            weekEnd = monthEnd;
        }

        return String.format("Week %d: %s-%s, %d", weekOfMonth, weekStart.format(MONTH_DAY_FORMATTER),
                weekEnd.format(MONTH_DAY_FORMATTER), date.getYear());
    }

    /**
     * Checks whether any alert in the (already batch-fetched, per-freezer)
     * {@code freezerAlerts} list started within +/-5 minutes of this reading.
     * {@code freezerAlerts} is fetched once per freezer per report (see
     * {@link #generateDailyLogData}) rather than once per reading, to avoid an N+1
     * query pattern when a report spans many readings.
     */
    private boolean checkIfAlertExistsAtTime(FreezerReading reading, List<Alert> freezerAlerts) {
        if (reading.getRecordedAt() == null || freezerAlerts == null || freezerAlerts.isEmpty()) {
            return false;
        }
        OffsetDateTime readingTime = reading.getRecordedAt();
        OffsetDateTime startWindow = readingTime.minusMinutes(5);
        OffsetDateTime endWindow = readingTime.plusMinutes(5);

        return freezerAlerts.stream().filter(alert -> alert.getStartTime() != null).anyMatch(
                alert -> !alert.getStartTime().isBefore(startWindow) && !alert.getStartTime().isAfter(endWindow));
    }

}
