package com.aquagrow.mcp.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;

/** The parts of the finance service's answers that the tools need. */
public final class FinanceRecords {

    /** The words people read for finance's types; the calculations look for "Feed" and "Salary". */
    private static final Map<String, String> TYPE_LABELS = Map.ofEntries(
            Map.entry("FEED", "Feed"), Map.entry("SEED", "Seed"), Map.entry("LEASE", "Lease"),
            Map.entry("SALARY", "Salary"), Map.entry("SERVICE_COMPANY", "Service company"),
            Map.entry("MEDICINE", "Medicine and pond treatment"), Map.entry("POWER", "Power"),
            Map.entry("WATER", "Water"), Map.entry("REPAIRS", "Repairs and maintenance"),
            Map.entry("EQUIPMENT", "Equipment"), Map.entry("HARVEST", "Harvest"),
            Map.entry("TRANSPORT", "Transport"), Map.entry("EMPLOYEE_ADVANCE", "Employee advance"),
            Map.entry("OTHER", "Other"));

    private FinanceRecords() {
    }

    /** @param due the part of the amount that is not settled */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Expense(String id, LocalDate date, String type, String detail, double amount, double due,
                          String status, String description, String payee, String batchId) {

        public String typeLabel() {
            return TYPE_LABELS.getOrDefault(type, type);
        }

        boolean cancelled() {
            return "CANCELLED".equals(status);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Lease(String owner, List<Pond> ponds, List<Instalment> instalments) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Pond(String name) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Instalment(Expense expense) {

        public boolean upcoming() {
            return "UPCOMING".equals(expense.status());
        }
    }

    /** @param leftOn the last day of work, if it is known */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Worker(String id, String name, String role, double monthlySalary, LocalDate joinedOn,
                         LocalDate leftOn, String whatsappNumber, double advanceBalance) {

        boolean worksOn(LocalDate day) {
            return leftOn == null || !leftOn.isBefore(day);
        }

        boolean worksIn(YearMonth month) {
            return worksOn(month.atDay(1)) && (joinedOn == null || !joinedOn.isAfter(month.atEndOfMonth()));
        }
    }

    /**
     * @param coversMonth no more once the slip is cancelled
     * @param expense     none for a slip copied from the farm app
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record Payslip(String id, String employeeId, YearMonth month, double base, double bonus, double recovered,
                   boolean coversMonth, Expense expense) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Bill(String id, String companyName, YearMonth month, List<BillLine> lines, Expense expense) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record BillLine(String employeeId, double amount) {
    }
}
