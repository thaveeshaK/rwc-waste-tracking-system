package au.org.resourcework.waste_tracking_api;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.TextStyle;
import java.util.Locale;
import java.util.UUID;
import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@Transactional
@EnabledIfEnvironmentVariable(named = "RUN_DB_TESTS", matches = "true")
@ContextConfiguration(initializers = IsolatedTestDatabase.class)
class ElectricalStatsIntegrationTests {
    private static final String URL = "/api/admin/reports/electrical-stats";
    @Autowired WebApplicationContext context;
    @Autowired JdbcTemplate jdbc;
    private MockMvc mvc;
    private long actor;
    private long container;

    @BeforeEach void setup() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        actor = jdbc.queryForObject("select min(id) from app_user where role='ADMIN'", Long.class);
        container = jdbc.queryForObject("select min(id) from container_type", Long.class);
        jdbc.update("update application_settings set whitegoods_kg_per_item=60 where id=1");
    }

    @Test void requiresAdminAndValidParameters() throws Exception {
        var request = get(URL).param("periodType", "CALENDAR_YEAR").param("year", "2003");
        mvc.perform(request).andExpect(status().isUnauthorized());
        mvc.perform(request.with(user("staff").roles("STAFF"))).andExpect(status().isForbidden());
        mvc.perform(get(URL).param("periodType", "MONTH").param("year", "2003")
                .with(user("admin").roles("ADMIN"))).andExpect(status().isBadRequest());
        mvc.perform(get(URL).param("periodType", "FINANCIAL_YEAR").param("year", "9999")
                .with(user("admin").roles("ADMIN"))).andExpect(status().isBadRequest());
    }

    @Test void calendarWorkbookUsesJanuaryThroughDecember() throws Exception {
        verifyWorkbook("CALENDAR_YEAR", "2003", LocalDate.of(2003, 1, 1));
    }

    @Test void financialWorkbookUsesJulyThroughJune() throws Exception {
        verifyWorkbook("FINANCIAL_YEAR", "2003-04", LocalDate.of(2003, 7, 1));
    }

    private void verifyWorkbook(String type, String period, LocalDate start) throws Exception {
        LocalDate end = start.plusYears(1);
        load(start, "CRATE", "COMPLETED", false);
        load(start.plusDays(1), "CRATE", "COMPLETED", false);
        load(start, "PALLET", "COMPLETED", false);
        load(end.minusDays(1), "PALLET", "COMPLETED", false);
        load(start, "CRATE", "INCOMPLETE", false);
        load(start, "PALLET", "COMPLETED", true);
        load(start, "OTHER", "COMPLETED", false);
        load(start.minusDays(1), "CRATE", "COMPLETED", false);
        load(end, "PALLET", "COMPLETED", false);
        jdbc.update("update container_type set summary_group='OTHER' where id=?", container);
        whitegoods(start, 2, "48.00", false);
        whitegoods(start.plusDays(1), 3, "52.25", false);
        whitegoods(end.minusDays(1), 1, "50.50", false);
        whitegoods(start, 8, "50.00", true);
        whitegoods(start.minusDays(1), 9, "50.00", false);
        whitegoods(end, 10, "50.00", false);

        byte[] bytes = mvc.perform(get(URL).with(user("admin").roles("ADMIN"))
                .param("periodType", type).param("year", Integer.toString(start.getYear())))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"RWC-Electrical-Stats-" + period + ".xlsx\""))
                .andReturn().getResponse().getContentAsByteArray();
        try (var book = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            assertThat(book.getNumberOfSheets()).isEqualTo(1);
            var sheet = book.getSheet("Electrical Stats");
            assertThat(sheet).isNotNull();
            assertThat(sheet.getPhysicalNumberOfRows()).isEqualTo(17);
            assertThat(sheet.getRow(0).getCell(0).getStringCellValue()).isEqualTo("Resource Work Cooperative");
            assertThat(sheet.getRow(1).getCell(0).getStringCellValue()).isEqualTo("Electrical Stats");
            String periodLabel = (type.equals("FINANCIAL_YEAR") ? "Financial Year " : "Calendar Year ") + period;
            assertThat(sheet.getRow(2).getCell(0).getStringCellValue()).isEqualTo(periodLabel);
            for (int i : new int[]{1, 2}) {
                var style = sheet.getRow(i).getCell(0).getCellStyle();
                assertThat(book.getFontAt(style.getFontIndex()).getBold()).isTrue();
            }
            assertNull(sheet.getRow(3));
            assertThat(sheet.getPaneInformation().getHorizontalSplitPosition()).isEqualTo((short) 5);
            assertThat(sheet.getPaneInformation().isFreezePane()).isTrue();
            String[] headers = {"Month", "Crates", "Pallets", "Combined", "Whitegoods Count", "Whitegoods Estimated Weight (kg)"};
            for (int i = 0; i < headers.length; i++) {
                var header = sheet.getRow(4).getCell(i);
                var total = sheet.getRow(17).getCell(i);
                assertThat(header.getStringCellValue()).isEqualTo(headers[i]);
                assertThat(book.getFontAt(header.getCellStyle().getFontIndex()).getBold()).isTrue();
                assertThat(book.getFontAt(total.getCellStyle().getFontIndex()).getBold()).isTrue();
                assertThat(header.getCellStyle().getBorderBottom()).isEqualTo(BorderStyle.THIN);
                assertThat(total.getCellStyle().getBorderTop()).isEqualTo(BorderStyle.MEDIUM);
            }
            for (int i = 0; i < 12; i++) {
                assertThat(sheet.getRow(i + 5).getCell(0).getStringCellValue())
                        .isEqualTo(YearMonth.from(start).plusMonths(i).getMonth().getDisplayName(TextStyle.FULL, Locale.ENGLISH));
                if (i > 0 && i < 11) numbers(sheet.getRow(i + 5), 0, 0, 0, 0, 0);
            }
            numbers(sheet.getRow(5), 2, 1, 3, 5, 252.75);
            numbers(sheet.getRow(16), 0, 1, 1, 1, 50.50);
            assertThat(sheet.getRow(17).getCell(0).getStringCellValue()).isEqualTo("Total");
            numbers(sheet.getRow(17), 2, 2, 4, 6, 303.25);
            for (var row : sheet) {
                for (var cell : row) assertThat(cell.getCellType()).isNotIn(CellType.FORMULA, CellType.ERROR);
            }
        }
    }

    private void numbers(Row row, double... expected) {
        for (int i = 0; i < expected.length; i++) {
            assertThat(row.getCell(i + 1).getCellType()).isEqualTo(CellType.NUMERIC);
            assertThat(row.getCell(i + 1).getNumericCellValue()).isEqualTo(expected[i]);
            assertThat(row.getCell(i + 1).getCellStyle().getDataFormatString())
                    .isEqualTo(i == 4 ? "#,##0.00" : "#,##0");
        }
    }

    private void load(LocalDate date, String group, String status, boolean deleted) {
        jdbc.update("update container_type set summary_group=? where id=?", group, container);
        jdbc.update("""
            insert into electrical_crate_pallet_record
              (submission_id, record_date, container_type_id, container_name, summary_group_snapshot,
               gross_weight, tare_weight, net_weight, status, created_by, updated_by, created_at, updated_at,
               deleted_at, deleted_by)
            values (?, ?, ?, 'Historical container', ?, 14, 4, 10, ?, ?, ?, now(), now(),
                    case when ? then now() end, ?)
            """, UUID.randomUUID(), date, container, group, status, actor, actor, deleted, deleted ? actor : null);
    }

    private void whitegoods(LocalDate date, int count, String factor, boolean deleted) {
        var kgPerItem = new BigDecimal(factor);
        jdbc.update("""
            insert into whitegoods_record
              (submission_id, record_date, whitegoods_count, kg_per_item, estimated_weight,
               created_by, updated_by, created_at, updated_at, deleted_at, deleted_by)
            values (?, ?, ?, ?, ?, ?, ?, now(), now(), case when ? then now() end, ?)
            """, UUID.randomUUID(), date, count, kgPerItem, kgPerItem.multiply(BigDecimal.valueOf(count)),
                actor, actor, deleted, deleted ? actor : null);
    }
}
