package au.org.resourcework.waste_tracking_api.reporting;

import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin")
@PreAuthorize("hasRole('ADMIN')")
public class ReportExportController {
    private final ReportExportService exports;
    private final MonthlyWorkbookService workbook;
    private final ElectricalStatsService electricalStats;
    public ReportExportController(ReportExportService exports, MonthlyWorkbookService workbook, ElectricalStatsService electricalStats) {
        this.exports = exports;
        this.workbook = workbook;
        this.electricalStats = electricalStats;
    }
    @GetMapping("/reports/electrical-stats")
    public ResponseEntity<byte[]> electricalStats(@RequestParam ElectricalStatsService.PeriodType periodType, @RequestParam int year) {
        return response(electricalStats.export(periodType, year));
    }
    @GetMapping("/reports/export")
    public ResponseEntity<byte[]> report(@ModelAttribute ReportFilter filters, @RequestParam(defaultValue="summary") String report,
            @RequestParam(defaultValue="csv") String format) { return response(exports.report(filters,report,format)); }
    @GetMapping("/waste-levy-summary/export")
    public ResponseEntity<byte[]> monthly(@RequestParam String month,@RequestParam(defaultValue="csv") String format) { return response(exports.monthly(month,format)); }
    @GetMapping("/waste-levy-summary/workbook")
    public ResponseEntity<byte[]> workbook(@RequestParam String month) {return response(workbook.export(month));}
    private ResponseEntity<byte[]> response(ReportExportService.File file) {
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\""+file.filename()+"\"")
                .cacheControl(CacheControl.noStore()).contentType(MediaType.parseMediaType(file.contentType())).body(file.bytes());
    }
}
