package com.aquagrow.finance.service;

import com.aquagrow.finance.dto.ExpenseResponse;
import com.aquagrow.finance.exception.BusinessException;
import com.aquagrow.finance.model.ExpenseType;
import com.aquagrow.finance.model.Payment;
import com.aquagrow.finance.model.PaymentMethod;
import com.aquagrow.finance.repository.ExpenseRepository;
import com.aquagrow.finance.repository.PaymentRepository;
import com.aquagrow.finance.security.CallerContext;
import com.aquagrow.finance.service.ExpenseService.NewExpense;
import com.opencsv.CSVReader;
import com.opencsv.CSVReaderBuilder;
import com.opencsv.CSVWriter;
import com.opencsv.RFC4180ParserBuilder;
import com.opencsv.exceptions.CsvException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Expenses as a spreadsheet file. Paid is everything settled, recovered advances included. */
@Service
@RequiredArgsConstructor
@Transactional
public class ExpenseCsvService {

    private static final List<String> COLUMNS =
            List.of("Date", "Type", "Detail", "Amount", "Description", "Payee", "Batch", "Paid", "Method");

    /** Tells Excel that the file is UTF-8. */
    private static final String BYTE_ORDER_MARK = "\uFEFF";

    /** Plain digits, or grouped as 5,92,350 or 592,350; at most two decimals. */
    private static final Pattern AMOUNT = Pattern.compile("-?(\\d+|\\d{1,3}(,\\d{2,3})*,\\d{3})(\\.\\d{1,2})?");

    /** Text a spreadsheet would run as a formula, or that {@link #guard} has already made safe. */
    private static final Pattern FORMULA = Pattern.compile("'*[=+\\-@\t\r].*", Pattern.DOTALL);

    private final ExpenseService expenseService;
    private final ExpenseReportService reportService;
    private final ExpenseRepository expenses;
    private final PaymentRepository payments;

    /** The period's expenses up to today, without what was corrected or cancelled. */
    @Transactional(readOnly = true)
    public String export(LocalDate from, LocalDate to, String batchId) {
        List<ExpenseResponse> entries = reportService.entries(from, to, batchId);
        Map<String, Set<PaymentMethod>> methods = payments.findByReversalOfIsNullAndReversedByIdIsNull().stream()
                .collect(Collectors.groupingBy(Payment::getExpenseId,
                        Collectors.mapping(Payment::getMethod, Collectors.toSet())));
        StringWriter file = new StringWriter().append(BYTE_ORDER_MARK);
        CSVWriter rows = new CSVWriter(file);
        rows.writeNext(COLUMNS.toArray(String[]::new));
        for (ExpenseResponse e : entries) {
            rows.writeNext(new String[] {e.date().toString(), e.type().getLabel(), guard(e.detail()),
                    e.amount().toPlainString(), guard(e.description()), guard(e.payee()), guard(e.batchName()),
                    e.settled().signum() == 0 ? "" : e.settled().toPlainString(),
                    methodLabel(methods.getOrDefault(e.id(), Set.of()))});
        }
        return file.toString();
    }

    /** All payments' method if they share one. */
    private static String methodLabel(Set<PaymentMethod> methods) {
        return switch (methods.size()) {
            case 0 -> "";
            case 1 -> methods.iterator().next().getLabel();
            default -> PaymentMethod.OTHER.getLabel();
        };
    }

    public int importCsv(byte[] file) {
        try {
            return importCsv(StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(file)).toString());
        } catch (CharacterCodingException e) {
            throw new BusinessException("Save the file as \"CSV UTF-8\" and try again", e);
        }
    }

    /**
     * Records every row, or none: the first wrong one stops the import and is named by its row in the spreadsheet.
     * A file whose expenses still stand is refused, so that uploading it again does not count them twice.
     *
     * @return how many expenses were recorded
     */
    public int importCsv(String file) {
        String table = file.startsWith(BYTE_ORDER_MARK) ? file.substring(1) : file;
        String fileId = "csv:" + sha256(table);
        expenses.holdImport(CallerContext.require().tenantId() + ":" + fileId);
        if (expenses.isImported(fileId)) {
            throw new BusinessException("This file was already imported. To import it again, cancel its expenses first.");
        }
        List<String[]> rows = read(table);
        if (rows.isEmpty() || !isHeader(rows.getFirst())) {
            throw new BusinessException("The first row must be " + String.join(",", COLUMNS));
        }
        int imported = 0;
        for (int i = 1; i < rows.size(); i++) {
            String[] row = rows.get(i);
            if (Arrays.stream(row).allMatch(String::isBlank)) {
                continue;
            }
            try {
                importRow(row, fileId);
            } catch (BusinessException e) {
                throw new BusinessException("Row " + (i + 1) + ": " + e.getMessage(), e);
            }
            imported++;
        }
        return imported;
    }

    private static String sha256(String text) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static List<String[]> read(String file) {
        try (CSVReader reader = new CSVReaderBuilder(new StringReader(file))
                .withCSVParser(new RFC4180ParserBuilder().build()).build()) {
            return reader.readAll();
        } catch (IOException | CsvException e) {
            throw new BusinessException("The file is not a complete CSV file", e);
        }
    }

    private static boolean isHeader(String[] row) {
        return row.length == COLUMNS.size()
                && Arrays.stream(row).map(String::trim).map(String::toLowerCase).toList()
                .equals(COLUMNS.stream().map(String::toLowerCase).toList());
    }

    private void importRow(String[] row, String fileId) {
        if (row.length > COLUMNS.size()) {
            throw new BusinessException("There are more than " + COLUMNS.size() + " columns");
        }
        // A spreadsheet may leave out empty cells at the end
        String[] cells = Arrays.copyOf(row, COLUMNS.size());
        cells = Arrays.stream(cells).map(cell -> cell == null ? "" : unguard(cell.trim())).toArray(String[]::new);
        BigDecimal paid = cells[7].isEmpty() ? Money.ZERO : amount(cells[7]);
        PaymentMethod method = cells[8].isEmpty() ? PaymentMethod.OTHER
                : match(cells[8], PaymentMethod.values(), PaymentMethod::getLabel, "payment method");
        expenseService.enterImported(new NewExpense(date(cells[0]),
                match(cells[1], ExpenseType.values(), ExpenseType::getLabel, "type"), cells[2], amount(cells[3]),
                cells[4], cells[5], null, cells[6]), paid, method, fileId);
    }

    private static LocalDate date(String text) {
        try {
            return LocalDate.parse(text);
        } catch (DateTimeParseException e) {
            throw new BusinessException("The date \"" + text + "\" must be written as 2026-12-31", e);
        }
    }

    private static BigDecimal amount(String text) {
        String digits = text.replaceAll("[₹\\s]", "");
        if (!AMOUNT.matcher(digits).matches()) {
            throw new BusinessException("\"" + text + "\" is not an amount with at most two decimals");
        }
        return new BigDecimal(digits.replace(",", ""));
    }

    private static <E extends Enum<E>> E match(String text, E[] values, Function<E, String> label, String what) {
        return Arrays.stream(values)
                .filter(value -> value.name().equalsIgnoreCase(text) || label.apply(value).equalsIgnoreCase(text))
                .findFirst()
                .orElseThrow(() -> new BusinessException("Unknown " + what + " \"" + text + "\""));
    }

    /** Makes a spreadsheet show the text instead of running it. */
    private static String guard(String text) {
        return text != null && FORMULA.matcher(text).matches() ? "'" + text : text;
    }

    private static String unguard(String text) {
        return text.startsWith("'") && FORMULA.matcher(text).matches() ? text.substring(1) : text;
    }
}
