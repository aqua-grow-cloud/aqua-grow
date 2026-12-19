package com.aquagrow.warehouse.service;

import com.aquagrow.warehouse.model.PurchaseOrder;
import com.aquagrow.warehouse.model.Supplier;
import org.springframework.stereotype.Service;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Objects;

/** The message sent to a supplier by hand, as the api's {@code WhatsAppMessageService} writes it. */
@Service
public class OrderMessageService {

    private static final String DEFAULT_TEMPLATE = """
            {{supplierName}}
            {{feedType}}
            {{contactPerson}}
            {{quantity}} kg
            {{location}}

            Cell - {{phone}}
            """;

    public String message(PurchaseOrder order, Supplier supplier, String contactPerson, String location) {
        String template = supplier.getOrderTemplate();
        if (template == null || template.isBlank()) {
            template = DEFAULT_TEMPLATE;
        }
        String phone = supplier.getWhatsappNumber() != null ? supplier.getWhatsappNumber() : supplier.getPhone();
        return template
                .replace("{{supplierName}}", supplier.getName())
                .replace("{{feedType}}", order.getFeedType())
                .replace("{{contactPerson}}", Objects.requireNonNullElse(contactPerson, "Manager"))
                .replace("{{quantity}}", String.format("%.0f", order.getQuantity()))
                .replace("{{location}}", Objects.requireNonNullElse(location, "Warehouse"))
                .replace("{{phone}}", Objects.requireNonNullElse(phone, ""))
                .replace("{{date}}", LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE));
    }

    public String whatsappLink(String phoneNumber, String message) {
        String digits = phoneNumber.replaceAll("[^0-9+]", "");
        return "https://wa.me/" + digits + "?text=" + URLEncoder.encode(message, StandardCharsets.UTF_8);
    }
}
