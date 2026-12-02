package au.org.resourcework.waste_tracking_api.reporting;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.time.format.TextStyle;
import java.util.HashMap;
import java.util.Locale;
import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import static au.org.resourcework.waste_tracking_api.reporting.ReportingRepository.ElectricalMonth;

@Service
public class ElectricalStatsService {
    public enum PeriodType { CALENDAR_YEAR, FINANCIAL_YEAR }

    private static final String[] HEADERS = {
        "Month", "Crates", "Pallets", "Combined", "Whitegoods Count", "Whitegoods Estimated Weight (kg)"
    };
    private static final int HEADER_ROW = 4;
    private final ReportingRepository repository;

    public ElectricalStatsService(ReportingRepository repository) {
        this.repository = repository;
    }

    public ReportExportService.File export(PeriodType periodType, int year) {
        if (year < 1 || year > 9998) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Year must be between 1 and 9998.");
        }
        boolean financial = periodType == PeriodType.FINANCIAL_YEAR;
        YearMonth start = YearMonth.of(year, financial ? 7 : 1);
        // Record dates are already stored as Hobart calendar dates.
        var months = new HashMap<YearMonth, ElectricalMonth>();
        repository.electricalMonths(start.atDay(1), start.plusYears(1).atDay(1))
                .forEach(month -> months.put(month.month(), month));
        String period = String.format(Locale.ROOT, "%04d", year);
        if (financial) period += String.format(Locale.ROOT, "-%02d", (year + 1) % 100);

        try (var book = new XSSFWorkbook(); var out = new ByteArrayOutputStream()) {
            var sheet = book.createSheet("Electrical Stats");
            sheet.createFreezePane(0, HEADER_ROW + 1);
            var font = book.createFont();
            font.setBold(true);
            var bold = book.createCellStyle();
            bold.setFont(font);
            sheet.createRow(0).createCell(0).setCellValue("Resource Work Cooperative");
            var title = sheet.createRow(1).createCell(0);
            title.setCellValue("Electrical Stats");
            title.setCellStyle(bold);
            var periodLabel = sheet.createRow(2).createCell(0);
            periodLabel.setCellValue((financial ? "Financial Year " : "Calendar Year ") + period);
            periodLabel.setCellStyle(bold);

            var table = book.createCellStyle();
            table.setBorderTop(BorderStyle.THIN);
            table.setBorderBottom(BorderStyle.THIN);
            table.setBorderLeft(BorderStyle.THIN);
            table.setBorderRight(BorderStyle.THIN);
            var headerStyle = book.createCellStyle();
            headerStyle.cloneStyleFrom(table);
            headerStyle.setFont(font);
            var count = book.createCellStyle();
            count.cloneStyleFrom(table);
            count.setDataFormat(book.createDataFormat().getFormat("#,##0"));
            var kg = book.createCellStyle();
            kg.cloneStyleFrom(table);
            kg.setDataFormat(book.createDataFormat().getFormat("#,##0.00"));
            var totalLabel = book.createCellStyle();
            totalLabel.cloneStyleFrom(headerStyle);
            totalLabel.setBorderTop(BorderStyle.MEDIUM);
            var boldCount = book.createCellStyle();
            boldCount.cloneStyleFrom(count);
            boldCount.setFont(font);
            boldCount.setBorderTop(BorderStyle.MEDIUM);
            var boldKg = book.createCellStyle();
            boldKg.cloneStyleFrom(kg);
            boldKg.setFont(font);
            boldKg.setBorderTop(BorderStyle.MEDIUM);

            var header = sheet.createRow(HEADER_ROW);
            for (int i = 0; i < HEADERS.length; i++) {
                var cell = header.createCell(i);
                cell.setCellValue(HEADERS[i]);
                cell.setCellStyle(headerStyle);
                sheet.setColumnWidth(i, Math.max(14, HEADERS[i].length() + 4) * 256);
            }
            long totalCrates = 0, totalPallets = 0, totalWhitegoods = 0;
            BigDecimal totalKg = BigDecimal.ZERO;
            for (int i = 0; i < 12; i++) {
                YearMonth month = start.plusMonths(i);
                var stats = months.getOrDefault(month, new ElectricalMonth(month, 0, 0, 0, BigDecimal.ZERO));
                var row = sheet.createRow(HEADER_ROW + i + 1);
                var monthLabel = row.createCell(0);
                monthLabel.setCellValue(month.getMonth().getDisplayName(TextStyle.FULL, Locale.ENGLISH));
                monthLabel.setCellStyle(table);
                writeNumbers(row, stats.crates(), stats.pallets(), stats.whitegoodsCount(), stats.whitegoodsKg(), count, kg);
                totalCrates += stats.crates();
                totalPallets += stats.pallets();
                totalWhitegoods += stats.whitegoodsCount();
                totalKg = totalKg.add(stats.whitegoodsKg());
            }
            var total = sheet.createRow(HEADER_ROW + 13);
            var label = total.createCell(0);
            label.setCellValue("Total");
            label.setCellStyle(totalLabel);
            writeNumbers(total, totalCrates, totalPallets, totalWhitegoods, totalKg, boldCount, boldKg);
            book.write(out);
            return new ReportExportService.File("RWC-Electrical-Stats-" + period + ".xlsx",
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", out.toByteArray());
        } catch (IOException e) {
            throw new IllegalStateException("Could not generate the Electrical Stats workbook.", e);
        }
    }

    private void writeNumbers(Row row, long crates, long pallets, long whitegoods, BigDecimal estimatedKg,
                              CellStyle countStyle, CellStyle kgStyle) {
        long[] counts = {crates, pallets, crates + pallets, whitegoods};
        for (int i = 0; i < counts.length; i++) {
            var cell = row.createCell(i + 1);
            cell.setCellValue(counts[i]);
            cell.setCellStyle(countStyle);
        }
        var cell = row.createCell(5);
        cell.setCellValue(estimatedKg.doubleValue());
        cell.setCellStyle(kgStyle);
    }
}
