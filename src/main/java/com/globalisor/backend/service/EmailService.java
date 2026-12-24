package com.globalisor.backend.service;

import com.globalisor.backend.model.EmailLog;
import com.globalisor.backend.model.Onboarding;
import com.globalisor.backend.model.TenantConfig;
import com.globalisor.backend.repository.EmailLogRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import java.io.*;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Service
public class EmailService {

    private static final Logger logger = LoggerFactory.getLogger(EmailService.class);
    private final ExecutorService emailExecutor = Executors.newFixedThreadPool(4);

    @Value("${mail.host:}")
    private String mailHost;

    @Value("${mail.port:587}")
    private int mailPort;

    @Value("${mail.username:}")
    private String mailUsername;

    @Value("${mail.password:}")
    private String mailPassword;

    @Value("${mail.from:no-reply@smartcosec.com}")
    private String mailFrom;

    @Value("${mail.from-name:Globalisor Corporate Services}")
    private String mailFromName;

    @Value("${mail.portal-base-url:https://www.smartcosec.com}")
    private String portalBaseUrl;

    @Autowired
    private NotificationService notificationService;

    @Autowired(required = false)
    private EmailLogRepository emailLogRepository;

    @Autowired(required = false)
    private TenantConfigService tenantConfigService;

    /**
     * Dispatches a formal incorporation acknowledgement email when a client submits an application.
     */
    public boolean sendApplicationAcknowledgementEmail(
            String recipientEmail,
            String clientName,
            String companyName,
            String applicationRef,
            Map<String, Object> data,
            String plainPassword
    ) {
        if (recipientEmail == null || recipientEmail.trim().isEmpty()) {
            logger.warn("Cannot send acknowledgement email: recipient email is missing.");
            return false;
        }

        String safeName = (clientName != null && !clientName.trim().isEmpty()) ? clientName.trim() : "Valued Client";
        String safeCompany = (companyName != null && !companyName.trim().isEmpty()) ? companyName.trim() : "Your Company";
        String safeRef = (applicationRef != null && !applicationRef.trim().isEmpty()) ? applicationRef.trim() : "APP-PENDING";

        String subject = "Application Received: Singapore Company Incorporation [" + safeRef + " - " + safeCompany + "]";

        String htmlBody = buildApplicationAcknowledgementHtml(safeName, safeCompany, safeRef, recipientEmail, plainPassword, data);
        String textBody = buildApplicationAcknowledgementText(safeName, safeCompany, safeRef, recipientEmail, plainPassword, data);

        Map<String, Object> metadata = new HashMap<>();
        metadata.put("applicationRef", safeRef);
        metadata.put("companyName", safeCompany);
        metadata.put("submissionDate", new Date());
        if (data != null && data.containsKey("tenantId") && data.get("tenantId") != null) {
            metadata.put("tenantId", data.get("tenantId").toString());
        }

        boolean dispatched = dispatchEmail(
                recipientEmail.trim(),
                safeName,
                subject,
                htmlBody,
                textBody,
                "APPLICATION_ACKNOWLEDGEMENT",
                safeRef,
                metadata
        );

        // Also issue in-app notification to ensure omni-channel delivery
        try {
            notificationService.sendNotification(
                    recipientEmail.trim(),
                    "Application Received: " + safeCompany,
                    "Your incorporation application [" + safeRef + "] has been received and acknowledged. Check your email for full application details.",
                    "application_acknowledgement",
                    safeRef,
                    "High",
                    portalBaseUrl + "/login.html"
            );
        } catch (Exception e) {
            logger.debug("In-app notification skipped: {}", e.getMessage());
        }

        return dispatched;
    }

    /**
     * Portal activation email when staff approves an application and provisions user login.
     */
    public void sendPortalActivationEmail(String recipientEmail, String clientName, String plainPassword, String portalUrl) {
        String safeName = (clientName != null && !clientName.trim().isEmpty()) ? clientName.trim() : "Valued Client";
        String subject = "🎉 Your SmartCoSec Client Portal is Activated!";

        String fullPortalUrl = portalUrl != null && portalUrl.startsWith("http")
                ? portalUrl
                : (portalBaseUrl + (portalUrl != null ? portalUrl : "/login.html"));

        String htmlBody = buildPortalActivationHtml(safeName, recipientEmail, plainPassword, fullPortalUrl);
        String textBody = buildPortalActivationText(safeName, recipientEmail, plainPassword, fullPortalUrl);

        Map<String, Object> metadata = new HashMap<>();
        metadata.put("portalUrl", fullPortalUrl);

        dispatchEmail(
                recipientEmail.trim(),
                safeName,
                subject,
                htmlBody,
                textBody,
                "PORTAL_ACTIVATION",
                null,
                metadata
        );

        try {
            notificationService.sendNotification(
                    recipientEmail,
                    "🎉 Portal Activated & Welcome Pack",
                    "Your application has been approved! Login credentials have been dispatched to " + recipientEmail,
                    "portal_activation",
                    null,
                    "High",
                    fullPortalUrl
            );
        } catch (Exception e) {
            logger.warn("Failed to send notification for portal activation: {}", e.getMessage());
        }
    }

    /**
     * Dispatches an itemized payment request email when management initiates pre-ACRA payment collection.
     */
    public boolean sendPaymentRequestEmail(
            String recipientEmail,
            String clientName,
            String companyName,
            String applicationRef,
            String currency,
            double totalAmount,
            List<Onboarding.PaymentLineItem> items,
            String dueDate,
            String notes,
            String invoiceId,
            String tenantId
    ) {
        if (recipientEmail == null || recipientEmail.trim().isEmpty()) {
            logger.warn("Cannot send payment request email: recipient email is missing.");
            return false;
        }

        String safeName = (clientName != null && !clientName.trim().isEmpty()) ? clientName.trim() : "Valued Client";
        String safeCompany = (companyName != null && !companyName.trim().isEmpty()) ? companyName.trim() : "Your Company";
        String safeRef = (applicationRef != null && !applicationRef.trim().isEmpty()) ? applicationRef.trim() : "APP-PENDING";
        String safeCurrency = (currency != null && !currency.trim().isEmpty()) ? currency.trim() : "SGD";
        String formattedTotal = String.format("%s %.2f", safeCurrency, totalAmount);
        String billingUrl = portalBaseUrl + "/client/portal.html?tab=billing";

        String safeTenantId = (tenantId != null && !tenantId.trim().isEmpty()) ? tenantId.trim() : "globalisor";
        TenantConfig.PaymentGatewayConfig pg = null;
        try {
            if (tenantConfigService != null) {
                TenantConfig tc = tenantConfigService.getMaskedConfig(safeTenantId);
                if (tc != null) pg = tc.getPaymentGateway();
            }
        } catch (Exception e) {
            logger.warn("Could not load tenant payment config for {}: {}", safeTenantId, e.getMessage());
        }

        String provider = (pg != null && pg.getProvider() != null && !pg.getProvider().trim().isEmpty())
                ? pg.getProvider().trim().toUpperCase()
                : "WISE";
        String configuredPaymentUrl = (pg != null && pg.getPaymentHandleUrl() != null && !pg.getPaymentHandleUrl().trim().isEmpty())
                ? pg.getPaymentHandleUrl().trim()
                : "";
        if (!configuredPaymentUrl.isEmpty() && (configuredPaymentUrl.contains("wise.com/pay") || configuredPaymentUrl.contains("wise-sandbox.com/pay"))) {
            String sep = configuredPaymentUrl.contains("?") ? "&" : "?";
            String encodedDesc = java.net.URLEncoder.encode(safeRef + " - " + safeCompany, StandardCharsets.UTF_8);
            configuredPaymentUrl = configuredPaymentUrl + sep + "amount=" + String.format(Locale.US, "%.2f", totalAmount)
                    + "&currency=" + java.net.URLEncoder.encode(safeCurrency, StandardCharsets.UTF_8)
                    + "&description=" + encodedDesc;
        }
        String directPayUrl = !configuredPaymentUrl.isEmpty() ? configuredPaymentUrl : billingUrl;
        String payNowUen = (pg != null && pg.getPayNowUen() != null) ? pg.getPayNowUen().trim() : "";
        Map<String, String> bankDetails = (pg != null && pg.getBankDetails() != null) ? pg.getBankDetails() : Collections.emptyMap();

        String subject = "Action Required: Payment Request for ACRA Registration [" + safeRef + " - " + safeCompany + "]";

        StringBuilder rowsHtml = new StringBuilder();
        StringBuilder rowsText = new StringBuilder();
        if (items != null) {
            for (Onboarding.PaymentLineItem it : items) {
                String sName = it.getServiceName() != null ? it.getServiceName() : "Service";
                String sDesc = it.getDescription() != null ? it.getDescription() : "";
                String sAmt = String.format("%s %.2f", safeCurrency, it.getAmount() != null ? it.getAmount() : 0.0);
                rowsHtml.append("<tr>")
                        .append("<td style=\"padding:10px 12px;border-bottom:1px solid #e2e8f0;font-weight:600;color:#0f172a;\">").append(sName).append("</td>")
                        .append("<td style=\"padding:10px 12px;border-bottom:1px solid #e2e8f0;color:#475569;\">").append(sDesc.isEmpty() ? "—" : sDesc).append("</td>")
                        .append("<td style=\"padding:10px 12px;border-bottom:1px solid #e2e8f0;text-align:right;font-weight:700;color:#0f172a;\">").append(sAmt).append("</td>")
                        .append("</tr>");
                rowsText.append(" - ").append(sName).append(": ").append(sAmt).append("\n");
            }
        }

        StringBuilder paymentDetailsHtml = new StringBuilder();
        StringBuilder paymentDetailsText = new StringBuilder();
        paymentDetailsHtml.append("<div style=\"margin:18px 0;padding:16px;background:#f8fafc;border:1px solid #e2e8f0;border-radius:10px;\">")
                .append("<div style=\"font-size:12px;font-weight:800;text-transform:uppercase;letter-spacing:0.6px;color:#0f172a;margin-bottom:8px;\">Payment Details (").append(provider).append(")</div>")
                .append("<div style=\"font-size:13px;color:#334155;line-height:1.7;\">");
        paymentDetailsText.append("Payment Details (").append(provider).append("):\n");

        if (!configuredPaymentUrl.isEmpty()) {
            String htmlPaymentUrl = escapeHtml(configuredPaymentUrl);
            paymentDetailsHtml.append("<div><strong>Payment Link:</strong> <a href=\"").append(htmlPaymentUrl).append("\" style=\"color:#2563eb;word-break:break-all;\">").append(htmlPaymentUrl).append("</a></div>");
            paymentDetailsText.append(" - Payment Link: ").append(configuredPaymentUrl).append("\n");
        }
        if (!payNowUen.isEmpty()) {
            paymentDetailsHtml.append("<div><strong>PayNow UEN:</strong> ").append(payNowUen).append("</div>");
            paymentDetailsText.append(" - PayNow UEN: ").append(payNowUen).append("\n");
        }
        for (Map.Entry<String, String> entry : bankDetails.entrySet()) {
            if (entry.getValue() != null && !entry.getValue().trim().isEmpty()) {
                String label = entry.getKey().replaceAll("([A-Z])", " $1").trim();
                label = label.substring(0, 1).toUpperCase() + label.substring(1);
                paymentDetailsHtml.append("<div><strong>").append(label).append(":</strong> ").append(entry.getValue().trim()).append("</div>");
                paymentDetailsText.append(" - ").append(label).append(": ").append(entry.getValue().trim()).append("\n");
            }
        }
        paymentDetailsHtml.append("</div></div>");

        String notesBlock = (notes != null && !notes.trim().isEmpty())
                ? "<p style=\"margin:16px 0;padding:12px 14px;background:#fffbeb;border:1px solid #fde68a;border-radius:8px;color:#92400e;font-size:13px;\"><strong>Note:</strong> " + notes.trim() + "</p>"
                : "";

        String ctaLabel = !configuredPaymentUrl.isEmpty() ? ("Pay Now via " + provider) : "Open Billing &amp; Pay Now";

        String htmlBody = "<div style=\"font-family:Inter,Arial,sans-serif;max-width:640px;margin:0 auto;background:#ffffff;border:1px solid #e2e8f0;border-radius:12px;overflow:hidden;\">"
                + "<div style=\"background:#0f172a;padding:24px 28px;color:#ffffff;\">"
                + "<div style=\"font-size:12px;text-transform:uppercase;letter-spacing:1px;color:#93c5fd;font-weight:700;\">Pre-ACRA Registration Payment</div>"
                + "<h2 style=\"margin:6px 0 0;font-size:20px;\">Payment Request: " + formattedTotal + "</h2>"
                + "</div>"
                + "<div style=\"padding:24px 28px;color:#334155;font-size:14px;line-height:1.6;\">"
                + "<p>Dear " + safeName + ",</p>"
                + "<p>Your incorporation application (<strong>" + safeRef + "</strong> — <strong>" + safeCompany + "</strong>) has been reviewed and is ready for official ACRA company registration once payment is completed.</p>"
                + "<table style=\"width:100%;border-collapse:collapse;margin:18px 0;border:1px solid #e2e8f0;border-radius:8px;\">"
                + "<thead><tr style=\"background:#f8fafc;font-size:11px;text-transform:uppercase;color:#64748b;\">"
                + "<th style=\"padding:10px 12px;text-align:left;\">Service</th>"
                + "<th style=\"padding:10px 12px;text-align:left;\">Details</th>"
                + "<th style=\"padding:10px 12px;text-align:right;\">Amount</th>"
                + "</tr></thead>"
                + "<tbody>" + rowsHtml + "</tbody>"
                + "<tfoot><tr style=\"background:#f8fafc;\">"
                + "<td colspan=\"2\" style=\"padding:12px;font-weight:700;color:#0f172a;\">Total Due" + (dueDate != null && !dueDate.isEmpty() ? " (Due by " + dueDate + ")" : "") + "</td>"
                + "<td style=\"padding:12px;text-align:right;font-weight:800;font-size:16px;color:#2563eb;\">" + formattedTotal + "</td>"
                + "</tr></tfoot>"
                + "</table>"
                + paymentDetailsHtml
                + notesBlock
                + "<p style=\"margin:24px 0;\">"
                + "<a href=\"" + escapeHtml(directPayUrl) + "\" style=\"display:inline-block;background:#2563eb;color:#ffffff;text-decoration:none;font-weight:700;padding:12px 22px;border-radius:8px;\">" + ctaLabel + "</a>"
                + (!configuredPaymentUrl.isEmpty() ? " &nbsp; <a href=\"" + escapeHtml(billingUrl) + "\" style=\"display:inline-block;background:#f1f5f9;color:#0f172a;text-decoration:none;font-weight:600;padding:12px 18px;border-radius:8px;\">View in Client Portal</a>" : "")
                + "</p>"
                + "<p style=\"font-size:12px;color:#64748b;\">Invoice Ref: " + (invoiceId != null ? invoiceId : safeRef) + "</p>"
                + "</div></div>";

        String textBody = "Dear " + safeName + ",\n\n"
                + "Your incorporation application (" + safeRef + " - " + safeCompany + ") is ready for ACRA registration once payment is completed.\n\n"
                + "Service Breakdown:\n" + rowsText
                + "Total Due: " + formattedTotal + (dueDate != null && !dueDate.isEmpty() ? " (Due by " + dueDate + ")" : "") + "\n\n"
                + paymentDetailsText + "\n"
                + "Pay directly here: " + directPayUrl + "\n"
                + "Client Portal Billing: " + billingUrl + "\n";

        Map<String, Object> metadata = new HashMap<>();
        metadata.put("applicationRef", safeRef);
        metadata.put("companyName", safeCompany);
        metadata.put("invoiceId", invoiceId);
        metadata.put("totalAmount", formattedTotal);
        metadata.put("paymentProvider", provider);
        metadata.put("paymentLink", directPayUrl);
        metadata.put("tenantId", safeTenantId);

        return dispatchEmail(
                recipientEmail.trim(),
                safeName,
                subject,
                htmlBody,
                textBody,
                "PAYMENT_REQUEST",
                safeRef,
                metadata
        );
    }

    /**
     * Dispatches a manual payment follow-up / overdue reminder email for an unpaid invoice.
     */
    public boolean sendPaymentReminderEmail(
            String recipientEmail,
            String clientName,
            String companyName,
            String invoiceNumber,
            String currency,
            double totalAmount,
            List<Onboarding.PaymentLineItem> items,
            String dueDate,
            String savedPaymentLink,
            String customMessage,
            int reminderNumber,
            boolean overdue,
            String invoiceId,
            String tenantId
    ) {
        if (recipientEmail == null || recipientEmail.trim().isEmpty()) {
            logger.warn("Cannot send payment reminder email: recipient email is missing.");
            return false;
        }

        String safeName = (clientName != null && !clientName.trim().isEmpty()) ? clientName.trim() : "Valued Client";
        String safeCompany = (companyName != null && !companyName.trim().isEmpty()) ? companyName.trim() : "Your Company";
        String safeRef = (invoiceNumber != null && !invoiceNumber.trim().isEmpty()) ? invoiceNumber.trim() : (invoiceId != null ? invoiceId : "INV-PENDING");
        String safeCurrency = (currency != null && !currency.trim().isEmpty()) ? currency.trim() : "SGD";
        String formattedTotal = String.format("%s %.2f", safeCurrency, totalAmount);
        String billingUrl = portalBaseUrl + "/client/portal.html?tab=billing";

        String safeTenantId = (tenantId != null && !tenantId.trim().isEmpty()) ? tenantId.trim() : "globalisor";
        TenantConfig.PaymentGatewayConfig pg = null;
        try {
            if (tenantConfigService != null) {
                TenantConfig tc = tenantConfigService.getMaskedConfig(safeTenantId);
                if (tc != null) pg = tc.getPaymentGateway();
            }
        } catch (Exception e) {
            logger.warn("Could not load tenant payment config for {}: {}", safeTenantId, e.getMessage());
        }

        String provider = (pg != null && pg.getProvider() != null && !pg.getProvider().trim().isEmpty())
                ? pg.getProvider().trim().toUpperCase()
                : "WISE";
        String configuredPaymentUrl = (savedPaymentLink != null && !savedPaymentLink.trim().isEmpty())
                ? savedPaymentLink.trim()
                : ((pg != null && pg.getPaymentHandleUrl() != null && !pg.getPaymentHandleUrl().trim().isEmpty())
                        ? pg.getPaymentHandleUrl().trim()
                        : "");
        if ((savedPaymentLink == null || savedPaymentLink.trim().isEmpty())
                && !configuredPaymentUrl.isEmpty()
                && (configuredPaymentUrl.contains("wise.com/pay") || configuredPaymentUrl.contains("wise-sandbox.com/pay"))) {
            String sep = configuredPaymentUrl.contains("?") ? "&" : "?";
            String encodedDesc = java.net.URLEncoder.encode(safeRef + " - " + safeCompany, StandardCharsets.UTF_8);
            configuredPaymentUrl = configuredPaymentUrl + sep + "amount=" + String.format(Locale.US, "%.2f", totalAmount)
                    + "&currency=" + java.net.URLEncoder.encode(safeCurrency, StandardCharsets.UTF_8)
                    + "&description=" + encodedDesc;
        }
        String directPayUrl = !configuredPaymentUrl.isEmpty() ? configuredPaymentUrl : billingUrl;
        String payNowUen = (pg != null && pg.getPayNowUen() != null) ? pg.getPayNowUen().trim() : "";
        Map<String, String> bankDetails = (pg != null && pg.getBankDetails() != null) ? pg.getBankDetails() : Collections.emptyMap();

        String subject = (overdue ? "Overdue Payment Reminder #" : "Payment Reminder #")
                + reminderNumber + ": Invoice " + safeRef + " - " + safeCompany + " (" + formattedTotal + ")";

        StringBuilder rowsHtml = new StringBuilder();
        StringBuilder rowsText = new StringBuilder();
        if (items != null) {
            for (Onboarding.PaymentLineItem it : items) {
                String sName = escapeHtml(it.getServiceName() != null ? it.getServiceName() : "Service");
                String sDesc = escapeHtml(it.getDescription() != null ? it.getDescription() : "");
                String sAmt = String.format("%s %.2f", safeCurrency, it.getAmount() != null ? it.getAmount() : 0.0);
                rowsHtml.append("<tr>")
                        .append("<td style=\"padding:10px 12px;border-bottom:1px solid #e2e8f0;font-weight:600;color:#0f172a;\">").append(sName).append("</td>")
                        .append("<td style=\"padding:10px 12px;border-bottom:1px solid #e2e8f0;color:#475569;\">").append(sDesc.isEmpty() ? "—" : sDesc).append("</td>")
                        .append("<td style=\"padding:10px 12px;border-bottom:1px solid #e2e8f0;text-align:right;font-weight:700;color:#0f172a;\">").append(sAmt).append("</td>")
                        .append("</tr>");
                rowsText.append(" - ").append(it.getServiceName() != null ? it.getServiceName() : "Service").append(": ").append(sAmt).append("\n");
            }
        }

        StringBuilder paymentDetailsHtml = new StringBuilder();
        StringBuilder paymentDetailsText = new StringBuilder();
        paymentDetailsHtml.append("<div style=\"margin:18px 0;padding:16px;background:#f8fafc;border:1px solid #e2e8f0;border-radius:10px;\">")
                .append("<div style=\"font-size:12px;font-weight:800;text-transform:uppercase;letter-spacing:0.6px;color:#0f172a;margin-bottom:8px;\">Payment Details (").append(escapeHtml(provider)).append(")</div>")
                .append("<div style=\"font-size:13px;color:#334155;line-height:1.7;\">");
        paymentDetailsText.append("Payment Details (").append(provider).append("):\n");

        if (!configuredPaymentUrl.isEmpty()) {
            String htmlPaymentUrl = escapeHtml(configuredPaymentUrl);
            paymentDetailsHtml.append("<div><strong>Payment Link:</strong> <a href=\"").append(htmlPaymentUrl).append("\" style=\"color:#2563eb;word-break:break-all;\">").append(htmlPaymentUrl).append("</a></div>");
            paymentDetailsText.append(" - Payment Link: ").append(configuredPaymentUrl).append("\n");
        }
        if (!payNowUen.isEmpty()) {
            paymentDetailsHtml.append("<div><strong>PayNow UEN:</strong> ").append(escapeHtml(payNowUen)).append("</div>");
            paymentDetailsText.append(" - PayNow UEN: ").append(payNowUen).append("\n");
        }
        for (Map.Entry<String, String> entry : bankDetails.entrySet()) {
            if (entry.getValue() != null && !entry.getValue().trim().isEmpty()) {
                String label = entry.getKey().replaceAll("([A-Z])", " $1").trim();
                label = label.substring(0, 1).toUpperCase() + label.substring(1);
                paymentDetailsHtml.append("<div><strong>").append(escapeHtml(label)).append(":</strong> ").append(escapeHtml(entry.getValue().trim())).append("</div>");
                paymentDetailsText.append(" - ").append(label).append(": ").append(entry.getValue().trim()).append("\n");
            }
        }
        paymentDetailsHtml.append("</div></div>");

        String safeCustomMsg = (customMessage != null) ? customMessage.trim() : "";
        String customMsgBlock = !safeCustomMsg.isEmpty()
                ? "<div style=\"margin:16px 0;padding:12px 14px;background:" + (overdue ? "#fef2f2" : "#fffbeb")
                  + ";border:1px solid " + (overdue ? "#fecaca" : "#fde68a")
                  + ";border-radius:8px;color:" + (overdue ? "#991b1b" : "#92400e")
                  + ";font-size:13px;line-height:1.55;\"><strong>Message from our team:</strong><br>"
                  + escapeHtml(safeCustomMsg).replace("\n", "<br>") + "</div>"
                : "";

        String headerBg = overdue ? "#991b1b" : "#1e293b";
        String headerKickerColor = overdue ? "#fecaca" : "#fbbf24";
        String headerKicker = overdue ? "Overdue Payment Follow-Up" : "Friendly Payment Reminder";
        String introText = overdue
                ? "This is a gentle reminder (<strong>Reminder #" + reminderNumber + "</strong>) that payment for invoice <strong>" + escapeHtml(safeRef) + "</strong> for <strong>" + escapeHtml(safeCompany) + "</strong> is now <strong>overdue</strong>"
                  + (dueDate != null && !dueDate.trim().isEmpty() ? " (due on <strong>" + escapeHtml(dueDate.trim()) + "</strong>)." : ".")
                : "This is a friendly reminder (<strong>Reminder #" + reminderNumber + "</strong>) regarding outstanding invoice <strong>" + escapeHtml(safeRef) + "</strong> for <strong>" + escapeHtml(safeCompany) + "</strong>"
                  + (dueDate != null && !dueDate.trim().isEmpty() ? ", due on <strong>" + escapeHtml(dueDate.trim()) + "</strong>." : ".");

        String ctaLabel = !configuredPaymentUrl.isEmpty() ? ("Pay Now via " + escapeHtml(provider)) : "Open Billing &amp; Pay Now";

        String htmlBody = "<div style=\"font-family:Inter,Arial,sans-serif;max-width:640px;margin:0 auto;background:#ffffff;border:1px solid #e2e8f0;border-radius:12px;overflow:hidden;\">"
                + "<div style=\"background:" + headerBg + ";padding:24px 28px;color:#ffffff;\">"
                + "<div style=\"font-size:12px;text-transform:uppercase;letter-spacing:1px;color:" + headerKickerColor + ";font-weight:700;\">" + headerKicker + "</div>"
                + "<h2 style=\"margin:6px 0 0;font-size:20px;\">Amount Due: " + formattedTotal + "</h2>"
                + "</div>"
                + "<div style=\"padding:24px 28px;color:#334155;font-size:14px;line-height:1.6;\">"
                + "<p>Dear " + escapeHtml(safeName) + ",</p>"
                + "<p>" + introText + "</p>"
                + customMsgBlock
                + (rowsHtml.length() > 0 ? (
                    "<table style=\"width:100%;border-collapse:collapse;margin:18px 0;border:1px solid #e2e8f0;border-radius:8px;\">"
                    + "<thead><tr style=\"background:#f8fafc;font-size:11px;text-transform:uppercase;color:#64748b;\">"
                    + "<th style=\"padding:10px 12px;text-align:left;\">Service</th>"
                    + "<th style=\"padding:10px 12px;text-align:left;\">Details</th>"
                    + "<th style=\"padding:10px 12px;text-align:right;\">Amount</th>"
                    + "</tr></thead>"
                    + "<tbody>" + rowsHtml + "</tbody>"
                    + "<tfoot><tr style=\"background:#f8fafc;\">"
                    + "<td colspan=\"2\" style=\"padding:12px;font-weight:700;color:#0f172a;\">Total Due" + (dueDate != null && !dueDate.trim().isEmpty() ? " (Due by " + escapeHtml(dueDate.trim()) + ")" : "") + "</td>"
                    + "<td style=\"padding:12px;text-align:right;font-weight:800;font-size:16px;color:" + (overdue ? "#b91c1c" : "#2563eb") + ";\">" + formattedTotal + "</td>"
                    + "</tr></tfoot>"
                    + "</table>"
                ) : "")
                + paymentDetailsHtml
                + "<p style=\"margin:24px 0;\">"
                + "<a href=\"" + escapeHtml(directPayUrl) + "\" style=\"display:inline-block;background:" + (overdue ? "#dc2626" : "#2563eb") + ";color:#ffffff;text-decoration:none;font-weight:700;padding:12px 22px;border-radius:8px;\">" + ctaLabel + "</a>"
                + (!configuredPaymentUrl.isEmpty() ? " &nbsp; <a href=\"" + escapeHtml(billingUrl) + "\" style=\"display:inline-block;background:#f1f5f9;color:#0f172a;text-decoration:none;font-weight:600;padding:12px 18px;border-radius:8px;\">View in Client Portal</a>" : "")
                + "</p>"
                + "<p style=\"font-size:12px;color:#64748b;\">If you have already made this payment, please disregard this reminder or reply with your payment reference so we can update your account promptly.</p>"
                + "<p style=\"font-size:12px;color:#94a3b8;\">Invoice #: " + escapeHtml(safeRef) + (invoiceId != null ? " • Ref: " + escapeHtml(invoiceId) : "") + "</p>"
                + "</div></div>";

        String textBody = "Dear " + safeName + ",\n\n"
                + (overdue
                    ? "This is a reminder (#" + reminderNumber + ") that payment for invoice " + safeRef + " (" + safeCompany + ") is now overdue"
                    : "This is a friendly reminder (#" + reminderNumber + ") for outstanding invoice " + safeRef + " (" + safeCompany + ")")
                + (dueDate != null && !dueDate.trim().isEmpty() ? " (Due: " + dueDate.trim() + ").\n\n" : ".\n\n")
                + (!safeCustomMsg.isEmpty() ? safeCustomMsg + "\n\n" : "")
                + (rowsText.length() > 0 ? "Service Breakdown:\n" + rowsText : "")
                + "Total Due: " + formattedTotal + "\n\n"
                + paymentDetailsText + "\n"
                + "Pay directly here: " + directPayUrl + "\n"
                + "Client Portal Billing: " + billingUrl + "\n\n"
                + "If you have already paid, please disregard this email or reply with your payment reference.\n";

        Map<String, Object> metadata = new HashMap<>();
        metadata.put("invoiceId", invoiceId);
        metadata.put("invoiceNumber", safeRef);
        metadata.put("companyName", safeCompany);
        metadata.put("totalAmount", formattedTotal);
        metadata.put("reminderNumber", reminderNumber);
        metadata.put("overdue", overdue);
        metadata.put("paymentProvider", provider);
        metadata.put("paymentLink", directPayUrl);
        metadata.put("tenantId", safeTenantId);

        return dispatchEmail(
                recipientEmail.trim(),
                safeName,
                subject,
                htmlBody,
                textBody,
                "PAYMENT_REMINDER",
                safeRef,
                metadata
        );
    }

    /**
     * Formal Step 2 Email: Dispatches incorporation application approval & ACRA document collection request
     * with 1-click magic link authentication for seamless document upload.
     */
    public boolean sendApplicationApprovedDocumentRequestEmail(
            String recipientEmail,
            String clientName,
            String companyName,
            String applicationRef,
            String plainPassword,
            String magicToken,
            Map<String, Object> data
    ) {
        if (recipientEmail == null || recipientEmail.trim().isEmpty()) {
            logger.warn("Cannot send approval document request email: recipient email missing.");
            return false;
        }

        String safeName = (clientName != null && !clientName.trim().isEmpty()) ? clientName.trim() : "Valued Client";
        String safeCompany = (companyName != null && !companyName.trim().isEmpty()) ? companyName.trim() : "Your Company";
        String safeRef = (applicationRef != null && !applicationRef.trim().isEmpty()) ? applicationRef.trim() : "APP-APPROVED";

        String subject = "Next step: submit your KYC documents for " + safeCompany + " [" + safeRef + "]";

        String targetRedirect = "/client/portal.html?tab=onboarding";
        String effectivePortalBaseUrl = portalBaseUrl;
        if (data != null && data.containsKey("tenantId") && data.get("tenantId") != null && tenantConfigService != null) {
            try {
                com.globalisor.backend.model.TenantConfig tc = tenantConfigService.getDecryptedConfig(data.get("tenantId").toString());
                if (tc != null && tc.getBranding() != null && tc.getBranding().getPortalBaseUrl() != null && !tc.getBranding().getPortalBaseUrl().trim().isEmpty()) {
                    String candidateUrl = tc.getBranding().getPortalBaseUrl().trim().replaceAll("/+$", "");
                    if (!candidateUrl.contains("localhost") && !candidateUrl.contains("127.0.0.1")) {
                        effectivePortalBaseUrl = candidateUrl;
                    }
                }
            } catch (Exception e) {}
        }
        String magicUploadUrl = effectivePortalBaseUrl + "/login.html?token=" + magicToken + "&redirect=" + targetRedirect;
        String manualLoginUrl = effectivePortalBaseUrl + "/login.html";

        String htmlBody = buildApprovedDocumentRequestHtml(safeName, safeCompany, safeRef, recipientEmail, plainPassword, magicUploadUrl, manualLoginUrl, data);
        String textBody = buildApprovedDocumentRequestText(safeName, safeCompany, safeRef, recipientEmail, plainPassword, magicUploadUrl, manualLoginUrl, data);

        Map<String, Object> metadata = new HashMap<>();
        metadata.put("applicationRef", safeRef);
        metadata.put("companyName", safeCompany);
        metadata.put("magicUploadUrl", magicUploadUrl);
        metadata.put("approvalDate", new Date());
        if (data != null && data.containsKey("tenantId") && data.get("tenantId") != null) {
            metadata.put("tenantId", data.get("tenantId").toString());
        }

        boolean dispatched = dispatchEmail(
                recipientEmail.trim(),
                safeName,
                subject,
                htmlBody,
                textBody,
                "APPLICATION_APPROVED_DOC_REQUEST",
                safeRef,
                metadata
        );

        // Also issue in-app notification to ensure omni-channel delivery
        try {
            notificationService.sendNotification(
                    recipientEmail.trim(),
                    "🎉 Application Approved: " + safeCompany,
                    "Your incorporation application [" + safeRef + "] has been approved! Please upload your director/shareholder identity and address documents for ACRA lodgment.",
                    "application_approved_doc_request",
                    safeRef,
                    "High",
                    magicUploadUrl
            );
        } catch (Exception e) {
            logger.debug("In-app notification skipped: {}", e.getMessage());
        }

        return dispatched;
    }

    /**
     * Core email dispatch pipeline: runs asynchronously on a background thread pool so HTTP requests
     * return immediately without blocking on SMTP handshakes (unless metadata contains sync=true).
     */
    private boolean dispatchEmail(
            String recipientEmail,
            String recipientName,
            String subject,
            String htmlBody,
            String textBody,
            String emailType,
            String applicationRef,
            Map<String, Object> metadata
    ) {
        boolean runSync = metadata != null && Boolean.TRUE.equals(metadata.get("sync"));
        if (runSync) {
            return dispatchEmailSync(recipientEmail, recipientName, subject, htmlBody, textBody, emailType, applicationRef, metadata);
        }
        emailExecutor.submit(() -> {
            try {
                dispatchEmailSync(recipientEmail, recipientName, subject, htmlBody, textBody, emailType, applicationRef, metadata);
            } catch (Exception ex) {
                logger.warn("Background email dispatch error for {}: {}", recipientEmail, ex.getMessage());
            }
        });
        return true;
    }

    private boolean dispatchEmailSync(
            String recipientEmail,
            String recipientName,
            String subject,
            String htmlBody,
            String textBody,
            String emailType,
            String applicationRef,
            Map<String, Object> metadata
    ) {
        boolean smtpSuccess = false;
        String deliveryMethod = "CONSOLE_LOGGER";
        String errorMessage = null;

        String resolvedTenant = (metadata != null && metadata.containsKey("tenantId") && metadata.get("tenantId") != null)
                ? metadata.get("tenantId").toString() : "globalisor";

        String host = mailHost;
        int port = mailPort > 0 ? mailPort : 587;
        String username = mailUsername;
        String password = mailPassword;
        String from = mailFrom;
        String fromName = mailFromName;

        if (tenantConfigService != null) {
            try {
                com.globalisor.backend.model.TenantConfig tenantConfig = tenantConfigService.getDecryptedConfig(resolvedTenant);
                if (tenantConfig != null && tenantConfig.getEmailConfig() != null && tenantConfig.getEmailConfig().isEnabled()) {
                    com.globalisor.backend.model.TenantConfig.EmailConfig ec = tenantConfig.getEmailConfig();
                    if (ec.getSmtpHost() != null && !ec.getSmtpHost().trim().isEmpty()) {
                        host = ec.getSmtpHost().trim();
                        port = ec.getSmtpPort() > 0 ? ec.getSmtpPort() : 587;
                        username = ec.getSmtpUsername();
                        password = ec.getEncryptedSmtpPassword(); // Decrypted in-memory from DB
                        if (ec.getFromEmail() != null && !ec.getFromEmail().trim().isEmpty()) {
                            from = ec.getFromEmail().trim();
                        }
                        if (ec.getFromName() != null && !ec.getFromName().trim().isEmpty()) {
                            fromName = ec.getFromName().trim();
                        }
                    }
                }
            } catch (Exception e) {
                logger.warn("Could not load dynamic tenant email config for [{}]: {}", resolvedTenant, e.getMessage());
            }
        }

        if (metadata != null && metadata.containsKey("fromNameOverride") && metadata.get("fromNameOverride") != null) {
            fromName = metadata.get("fromNameOverride").toString();
        }

        boolean isSmtpConfigured = host != null && !host.trim().isEmpty();

        if (isSmtpConfigured) {
            try {
                smtpSuccess = sendViaSmtp(recipientEmail, recipientName, subject, htmlBody, textBody, host, port, username, password, from, fromName);
                if (smtpSuccess) {
                    deliveryMethod = "SMTP (" + host + ":" + port + " as " + from + ")";
                }
            } catch (Exception ex) {
                logger.warn("SMTP dispatch failed to {} via {}: {}. Falling back to internal audit queue.", recipientEmail, host, ex.getMessage());
                errorMessage = ex.getMessage();
            }
        }

        // Always print visually distinct structured log for audit & developer visibility
        logStructuredEmail(recipientEmail, recipientName, subject, emailType, applicationRef, deliveryMethod, smtpSuccess);

        // Record in MongoDB audit collection if repository is available
        if (emailLogRepository != null) {
            try {
                EmailLog emailLog = new EmailLog();
                emailLog.setId("EMAIL-" + System.currentTimeMillis() + "-" + (int) (Math.random() * 9000 + 1000));
                emailLog.setRecipient(recipientEmail);
                emailLog.setClientName(recipientName);
                emailLog.setSubject(subject);
                emailLog.setEmailType(emailType);
                emailLog.setApplicationReferenceNo(applicationRef);
                emailLog.setHtmlContent(htmlBody);
                emailLog.setTextContent(textBody);
                emailLog.setStatus(smtpSuccess ? "SENT" : (isSmtpConfigured ? "FAILED_SMTP_QUEUED" : "DISPATCHED_TO_QUEUE"));
                emailLog.setDeliveryMethod(deliveryMethod);
                emailLog.setErrorMessage(errorMessage);
                emailLog.setSentAt(new Date());
                emailLog.setMetadata(metadata);

                emailLogRepository.save(emailLog);
            } catch (Exception ex) {
                logger.debug("Unable to persist email log to MongoDB: {}", ex.getMessage());
            }
        }

        return true;
    }

    private void logStructuredEmail(
            String toEmail,
            String toName,
            String subject,
            String emailType,
            String applicationRef,
            String deliveryMethod,
            boolean isSmtp
    ) {
        logger.info("================================================================================");
        logger.info("[EMAIL DISPATCH - {}]", emailType);
        logger.info("To:             {} <{}>", toName, toEmail);
        logger.info("From:           {} <{}>", mailFromName, mailFrom);
        logger.info("Subject:        {}", subject);
        if (applicationRef != null) {
            logger.info("ApplicationRef: {}", applicationRef);
        }
        logger.info("DeliveryMode:   {} (SMTP Connected: {})", deliveryMethod, isSmtp);
        logger.info("Timestamp:      {}", new SimpleDateFormat("yyyy-MM-dd HH:mm:ss z").format(new Date()));
        logger.info("================================================================================");
    }

    /**
     * Lightweight standard Java socket SMTP client supporting STARTTLS, SSL (port 465),
     * AUTH LOGIN, and multipart/alternative MIME emails. Zero external dependencies.
     */
    private boolean sendViaSmtp(
            String toEmail,
            String toName,
            String subject,
            String htmlBody,
            String textBody,
            String host,
            int port,
            String username,
            String password,
            String from,
            String fromName
    ) throws Exception {
        Socket socket = null;
        BufferedReader reader = null;
        BufferedWriter writer = null;

        try {
            int targetPort = port > 0 ? port : 587;
            boolean useDirectSsl = (targetPort == 465);

            if (useDirectSsl) {
                socket = SSLSocketFactory.getDefault().createSocket(host, targetPort);
            } else {
                socket = new Socket(host, targetPort);
            }
            socket.setSoTimeout(10000);

            reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            writer = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));

            String res = readSmtpResponse(reader);
            if (!res.startsWith("220")) throw new IOException("SMTP connection failed: " + res);

            // EHLO
            sendSmtpCommand(writer, "EHLO smartcosec.com");
            res = readSmtpResponse(reader);

            // STARTTLS if port 587
            if (!useDirectSsl && targetPort == 587) {
                sendSmtpCommand(writer, "STARTTLS");
                res = readSmtpResponse(reader);
                if (res.startsWith("220")) {
                    SSLSocket sslSocket = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault())
                            .createSocket(socket, host, targetPort, true);
                    javax.net.ssl.SSLParameters sslParams = sslSocket.getSSLParameters();
                    sslParams.setEndpointIdentificationAlgorithm("HTTPS");
                    sslSocket.setSSLParameters(sslParams);
                    sslSocket.startHandshake();
                    socket = sslSocket;
                    reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
                    writer = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));

                    sendSmtpCommand(writer, "EHLO smartcosec.com");
                    res = readSmtpResponse(reader);
                }
            }

            // AUTH LOGIN if credentials present
            if (username != null && !username.trim().isEmpty() && password != null && !password.trim().isEmpty()) {
                sendSmtpCommand(writer, "AUTH LOGIN");
                res = readSmtpResponse(reader);
                if (res.startsWith("334")) {
                    sendSmtpCommand(writer, Base64.getEncoder().encodeToString(username.trim().getBytes(StandardCharsets.UTF_8)));
                    res = readSmtpResponse(reader);
                    if (res.startsWith("334")) {
                        sendSmtpCommand(writer, Base64.getEncoder().encodeToString(password.trim().getBytes(StandardCharsets.UTF_8)));
                        res = readSmtpResponse(reader);
                        if (!res.startsWith("235")) {
                            if (res.contains("5.7.139") || res.contains("SmtpClientAuthentication is disabled")) {
                                logger.error("[OUTLOOK_SMTP_AUTH_NOTICE] Microsoft 365 rejected authentication: Authenticated SMTP is currently disabled for tenant or mailbox {}. Please enable 'Authenticated SMTP' in Microsoft 365 Admin Center.", username);
                            }
                            throw new IOException("SMTP authentication failed: " + res);
                        }
                    }
                }
            }

            // MAIL FROM
            sendSmtpCommand(writer, "MAIL FROM:<" + from.trim() + ">");
            res = readSmtpResponse(reader);
            if (!res.startsWith("250")) throw new IOException("MAIL FROM rejected: " + res);

            // RCPT TO
            sendSmtpCommand(writer, "RCPT TO:<" + toEmail.trim() + ">");
            res = readSmtpResponse(reader);
            if (!res.startsWith("250")) throw new IOException("RCPT TO rejected: " + res);

            // DATA
            sendSmtpCommand(writer, "DATA");
            res = readSmtpResponse(reader);
            if (!res.startsWith("354")) throw new IOException("DATA command rejected: " + res);

            // MIME Header + Multipart Body
            String boundary = "===Boundary_" + System.currentTimeMillis() + "===";
            StringBuilder msg = new StringBuilder();
            msg.append("From: ").append(fromName != null ? fromName : "SmartCoSec").append(" <").append(from).append(">\r\n");
            msg.append("To: ").append(toName != null ? toName : toEmail).append(" <").append(toEmail).append(">\r\n");
            msg.append("Subject: =?UTF-8?B?").append(Base64.getEncoder().encodeToString(subject.getBytes(StandardCharsets.UTF_8))).append("?=\r\n");
            msg.append("Date: ").append(new SimpleDateFormat("EEE, d MMM yyyy HH:mm:ss Z", Locale.US).format(new Date())).append("\r\n");
            msg.append("MIME-Version: 1.0\r\n");
            msg.append("Content-Type: multipart/alternative; boundary=\"").append(boundary).append("\"\r\n");
            msg.append("\r\n");

            // Text part
            msg.append("--").append(boundary).append("\r\n");
            msg.append("Content-Type: text/plain; charset=UTF-8\r\n");
            msg.append("Content-Transfer-Encoding: base64\r\n\r\n");
            msg.append(Base64.getMimeEncoder().encodeToString(textBody.getBytes(StandardCharsets.UTF_8))).append("\r\n\r\n");

            // HTML part
            msg.append("--").append(boundary).append("\r\n");
            msg.append("Content-Type: text/html; charset=UTF-8\r\n");
            msg.append("Content-Transfer-Encoding: base64\r\n\r\n");
            msg.append(Base64.getMimeEncoder().encodeToString(htmlBody.getBytes(StandardCharsets.UTF_8))).append("\r\n\r\n");

            msg.append("--").append(boundary).append("--\r\n");
            msg.append(".\r\n");

            writer.write(msg.toString());
            writer.flush();

            res = readSmtpResponse(reader);
            if (!res.startsWith("250")) throw new IOException("Email body delivery rejected: " + res);

            sendSmtpCommand(writer, "QUIT");
            return true;
        } finally {
            try { if (writer != null) writer.close(); } catch (Exception ignored) {}
            try { if (reader != null) reader.close(); } catch (Exception ignored) {}
            try { if (socket != null) socket.close(); } catch (Exception ignored) {}
        }
    }

    private void sendSmtpCommand(BufferedWriter writer, String command) throws IOException {
        writer.write(command + "\r\n");
        writer.flush();
    }

    private String readSmtpResponse(BufferedReader reader) throws IOException {
        String line = reader.readLine();
        if (line == null) return "";
        StringBuilder sb = new StringBuilder(line);
        // Multi-line response handling (e.g. 250-SIZE, 250 HELP)
        while (line.length() >= 4 && line.charAt(3) == '-') {
            line = reader.readLine();
            if (line == null) break;
            sb.append("\n").append(line);
        }
        return sb.toString();
    }

    /**
     * Builds responsive HTML email for application acknowledgement.
     */
    private String buildApplicationAcknowledgementHtml(
            String clientName,
            String companyName,
            String applicationRef,
            String email,
            String plainPassword,
            Map<String, Object> data
    ) {
        String alt1 = (data != null && data.get("alternativeCompanyName1") != null) ? String.valueOf(data.get("alternativeCompanyName1")).trim() : "";
        String alt2 = (data != null && data.get("alternativeCompanyName2") != null) ? String.valueOf(data.get("alternativeCompanyName2")).trim() : "";
        String entityType = (data != null && data.get("entityType") != null) ? String.valueOf(data.get("entityType")) : "Private Limited Company (Pte. Ltd.)";
        String ssicCode = (data != null && data.get("primaryActivityCode") != null) ? String.valueOf(data.get("primaryActivityCode")) : "";
        String ssicDesc = (data != null && data.get("primaryActivity") != null) ? String.valueOf(data.get("primaryActivity")) : "Business & Management Consultancy Services";
        String jurisdiction = (data != null && data.get("jurisdiction") != null) ? String.valueOf(data.get("jurisdiction")) : "Singapore";

        int shareholders = 1;
        int directors = 1;
        if (data != null) {
            try {
                if (data.containsKey("individualShareholders")) shareholders = Integer.parseInt(String.valueOf(data.get("individualShareholders")));
                if (data.containsKey("corporateShareholders")) shareholders += Integer.parseInt(String.valueOf(data.get("corporateShareholders")));
                if (data.containsKey("localDirectors")) directors = Integer.parseInt(String.valueOf(data.get("localDirectors")));
                if (data.containsKey("foreignDirectors")) directors += Integer.parseInt(String.valueOf(data.get("foreignDirectors")));
            } catch (Exception ignored) {}
        }

        String submissionDateStr = new SimpleDateFormat("dd MMM yyyy, hh:mm a 'SGT'").format(new Date());

        StringBuilder sb = new StringBuilder();
        sb.append("<!DOCTYPE html>\n");
        sb.append("<html lang=\"en\">\n");
        sb.append("<head>\n");
        sb.append("  <meta charset=\"UTF-8\">\n");
        sb.append("  <meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">\n");
        sb.append("  <title>Application Received - Globalisor</title>\n");
        sb.append("</head>\n");
        sb.append("<body style=\"margin:0;padding:0;background-color:#f1f5f9;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Helvetica,Arial,sans-serif;color:#1e293b;\">\n");
        sb.append("  <table width=\"100%\" border=\"0\" cellpadding=\"0\" cellspacing=\"0\" style=\"background-color:#f1f5f9;padding:30px 15px;\">\n");
        sb.append("    <tr>\n");
        sb.append("      <td align=\"center\">\n");
        sb.append("        <table width=\"100%\" border=\"0\" cellpadding=\"0\" cellspacing=\"0\" style=\"max-width:620px;background-color:#ffffff;border-radius:18px;overflow:hidden;box-shadow:0 4px 14px rgba(0,0,0,0.06);border:1px solid #e2e8f0;\">\n");
        sb.append("          <tr>\n");
        sb.append("            <td style=\"background:linear-gradient(135deg, #1e3a8a 0%, #2563eb 100%);padding:36px 36px 30px 36px;color:#ffffff;\">\n");
        sb.append("              <table width=\"100%\" border=\"0\" cellpadding=\"0\" cellspacing=\"0\">\n");
        sb.append("                <tr>\n");
        sb.append("                  <td>\n");
        sb.append("                    <div style=\"font-size:24px;font-weight:800;letter-spacing:-0.5px;\">Globalisor</div>\n");
        sb.append("                    <div style=\"font-size:12px;opacity:0.9;margin-top:3px;text-transform:uppercase;letter-spacing:1px;font-weight:600;\">Singapore Corporate Services & Filing Agent</div>\n");
        sb.append("                  </td>\n");
        sb.append("                  <td align=\"right\">\n");
        sb.append("                    <span style=\"display:inline-block;padding:6px 14px;background:rgba(255,255,255,0.18);border:1px solid rgba(255,255,255,0.3);border-radius:20px;font-size:11px;font-weight:700;color:#ffffff;letter-spacing:0.5px;\">APPLICATION RECEIVED</span>\n");
        sb.append("                  </td>\n");
        sb.append("                </tr>\n");
        sb.append("              </table>\n");
        sb.append("            </td>\n");
        sb.append("          </tr>\n");
        sb.append("          <tr>\n");
        sb.append("            <td style=\"padding:32px 36px;\">\n");
        sb.append("              <h2 style=\"margin:0 0 12px 0;font-size:20px;font-weight:700;color:#0f172a;\">Dear ").append(escapeHtml(clientName)).append(",</h2>\n");
        sb.append("              <p style=\"margin:0 0 20px 0;font-size:14px;line-height:1.6;color:#475569;\">\n");
        sb.append("                Thank you for choosing <strong>Globalisor</strong> for your company registration in Singapore. We have received your incorporation application and our certified corporate secretarial specialists have commenced the initial filing review.\n");
        sb.append("              </p>\n");

        // Application Summary Card
        sb.append("              <div style=\"background:#f8fafc;border:1px solid #e2e8f0;border-radius:14px;padding:20px;margin-bottom:24px;\">\n");
        sb.append("                <div style=\"font-size:11px;font-weight:700;color:#64748b;text-transform:uppercase;letter-spacing:1px;margin-bottom:12px;\">Application Summary</div>\n");
        sb.append("                <table width=\"100%\" border=\"0\" cellpadding=\"0\" cellspacing=\"0\" style=\"font-size:13px;\">\n");

        sb.append("                  <tr>\n");
        sb.append("                    <td style=\"padding:6px 0;color:#64748b;width:40%;\">Filing Reference:</td>\n");
        sb.append("                    <td style=\"padding:6px 0;font-weight:700;color:#1e3a8a;font-family:monospace;font-size:14px;\">").append(escapeHtml(applicationRef)).append("</td>\n");
        sb.append("                  </tr>\n");

        sb.append("                  <tr>\n");
        sb.append("                    <td style=\"padding:6px 0;color:#64748b;\">Proposed Company Name:</td>\n");
        sb.append("                    <td style=\"padding:6px 0;font-weight:700;color:#0f172a;\">").append(escapeHtml(companyName)).append("</td>\n");
        sb.append("                  </tr>\n");

        if (!alt1.isEmpty() || !alt2.isEmpty()) {
            sb.append("                  <tr>\n");
            sb.append("                    <td style=\"padding:6px 0;color:#64748b;\">Alternative Names:</td>\n");
            sb.append("                    <td style=\"padding:6px 0;color:#334155;\">");
            if (!alt1.isEmpty()) sb.append("1. ").append(escapeHtml(alt1));
            if (!alt2.isEmpty()) sb.append("<br>2. ").append(escapeHtml(alt2));
            sb.append("</td>\n                  </tr>\n");
        }

        sb.append("                  <tr>\n");
        sb.append("                    <td style=\"padding:6px 0;color:#64748b;\">Jurisdiction & Entity:</td>\n");
        sb.append("                    <td style=\"padding:6px 0;color:#334155;font-weight:600;\">").append(escapeHtml(jurisdiction)).append(" · ").append(escapeHtml(entityType.replace("_", " "))).append("</td>\n");
        sb.append("                  </tr>\n");

        sb.append("                  <tr>\n");
        sb.append("                    <td style=\"padding:6px 0;color:#64748b;\">Primary Business Activity:</td>\n");
        sb.append("                    <td style=\"padding:6px 0;color:#334155;\">").append(ssicCode.isEmpty() ? "" : "[" + escapeHtml(ssicCode) + "] ").append(escapeHtml(ssicDesc)).append("</td>\n");
        sb.append("                  </tr>\n");

        sb.append("                  <tr>\n");
        sb.append("                    <td style=\"padding:6px 0;color:#64748b;\">Governance Structure:</td>\n");
        sb.append("                    <td style=\"padding:6px 0;color:#334155;\">").append(shareholders).append(" Shareholder(s), ").append(directors).append(" Director(s)</td>\n");
        sb.append("                  </tr>\n");

        sb.append("                  <tr>\n");
        sb.append("                    <td style=\"padding:6px 0;color:#64748b;\">Submission Date:</td>\n");
        sb.append("                    <td style=\"padding:6px 0;color:#334155;\">").append(submissionDateStr).append("</td>\n");
        sb.append("                  </tr>\n");

        sb.append("                </table>\n");
        sb.append("              </div>\n");

        // Next Steps Timeline
        sb.append("              <div style=\"margin-bottom:24px;\">\n");
        sb.append("                <div style=\"font-size:13px;font-weight:700;color:#0f172a;margin-bottom:12px;\">What Happens Next:</div>\n");
        sb.append("                <table width=\"100%\" border=\"0\" cellpadding=\"0\" cellspacing=\"0\" style=\"font-size:12px;line-height:1.5;color:#475569;\">\n");
        sb.append("                  <tr>\n");
        sb.append("                    <td style=\"vertical-align:top;width:24px;color:#2563eb;font-weight:bold;\">1.</td>\n");
        sb.append("                    <td style=\"padding-bottom:10px;\"><strong>ACRA Name Verification & Reservation:</strong> Our licensed corporate secretary verifies your company name availability with ACRA and files the name reservation application.</td>\n");
        sb.append("                  </tr>\n");
        sb.append("                  <tr>\n");
        sb.append("                    <td style=\"vertical-align:top;width:24px;color:#2563eb;font-weight:bold;\">2.</td>\n");
        sb.append("                    <td style=\"padding-bottom:10px;\"><strong>Officer Identity & KYC Verification:</strong> When prompted, provide clear identification (Passport/NRIC and proof of address) for company officers.</td>\n");
        sb.append("                  </tr>\n");
        sb.append("                  <tr>\n");
        sb.append("                    <td style=\"vertical-align:top;width:24px;color:#2563eb;font-weight:bold;\">3.</td>\n");
        sb.append("                    <td style=\"padding-bottom:10px;\"><strong>Constitution & Statutory Signatures:</strong> Digital signing of company constitution, Form 45, and director consent resolutions.</td>\n");
        sb.append("                  </tr>\n");
        sb.append("                  <tr>\n");
        sb.append("                    <td style=\"vertical-align:top;width:24px;color:#2563eb;font-weight:bold;\">4.</td>\n");
        sb.append("                    <td style=\"padding-bottom:0;\"><strong>UEN & Certificate Issuance:</strong> ACRA registers your company and issues your official Unique Entity Number (UEN) and Business Profile (BizFile).</td>\n");
        sb.append("                  </tr>\n");
        sb.append("                </table>\n");
        sb.append("              </div>\n");

        // Assistance note
        sb.append("              <p style=\"font-size:13px;line-height:1.6;color:#64748b;margin:0;padding-top:16px;border-top:1px solid #e2e8f0;\">\n");
        sb.append("                Need help or have questions? Simply reply directly to this email or reach our Globalisor advisory specialists at <a href=\"mailto:support@globalisor.com\" style=\"color:#2563eb;text-decoration:none;\">support@globalisor.com</a>.\n");
        sb.append("              </p>\n");

        sb.append("            </td>\n");
        sb.append("          </tr>\n");

        // Footer
        sb.append("          <tr>\n");
        sb.append("            <td style=\"background:#f8fafc;padding:24px 36px;border-top:1px solid #e2e8f0;font-size:11px;color:#94a3b8;line-height:1.6;\">\n");
        sb.append("              <div style=\"font-weight:700;color:#475569;margin-bottom:3px;font-size:12px;\">Globalisor Corporate Services</div>\n");
        sb.append("              <div>ACRA Registered Filing Agent · Singapore Company Law & Corporate Governance</div>\n");
        sb.append("              <div style=\"margin-top:10px;padding-top:8px;border-top:1px dashed #e2e8f0;color:#94a3b8;font-size:10.5px;\">\n");
        sb.append("                Powered by <strong style=\"color:#64748b;\">SmartCoSec</strong> · Intelligent Corporate Secretarial Platform\n");
        sb.append("              </div>\n");
        sb.append("              <div style=\"margin-top:6px;\">&copy; ").append(Calendar.getInstance().get(Calendar.YEAR)).append(" Globalisor. All rights reserved.</div>\n");
        sb.append("            </td>\n");
        sb.append("          </tr>\n");

        sb.append("        </table>\n");
        sb.append("      </td>\n");
        sb.append("    </tr>\n");
        sb.append("  </table>\n");
        sb.append("</body>\n");
        sb.append("</html>\n");

        return sb.toString();
    }

    /**
     * Builds plain text fallback for application acknowledgement email.
     */
    private String buildApplicationAcknowledgementText(
            String clientName,
            String companyName,
            String applicationRef,
            String email,
            String plainPassword,
            Map<String, Object> data
    ) {
        StringBuilder sb = new StringBuilder();
        sb.append("GLOBALISOR - SINGAPORE CORPORATE SERVICES\n");
        sb.append("=================================================================\n");
        sb.append("APPLICATION RECEIVED - CONFIRMATION\n");
        sb.append("=================================================================\n\n");
        sb.append("Dear ").append(clientName).append(",\n\n");
        sb.append("Thank you for choosing Globalisor for your company registration in Singapore.\n");
        sb.append("We have received your pre-registration details and our corporate secretarial\n");
        sb.append("specialists are currently reviewing your application.\n\n");
        sb.append("APPLICATION SUMMARY:\n");
        sb.append("-----------------------------------------------------------------\n");
        sb.append("Application Reference: ").append(applicationRef).append("\n");
        sb.append("Proposed Company:      ").append(companyName).append("\n");
        if (data != null && data.get("entityType") != null) {
            sb.append("Entity Type:           ").append(data.get("entityType")).append("\n");
        }
        if (data != null && data.get("primaryActivity") != null) {
            sb.append("Principal Activity:    ").append(data.get("primaryActivity")).append("\n");
        }
        sb.append("Submission Date:       ").append(new SimpleDateFormat("dd MMM yyyy, HH:mm z").format(new Date())).append("\n\n");

        sb.append("WHAT HAPPENS NEXT:\n");
        sb.append("1. ACRA Name Verification & Reservation\n");
        sb.append("2. Officer & Shareholder Digital KYC\n");
        sb.append("3. Constitution & Statutory Form 45 Signing\n");
        sb.append("4. Final ACRA Registration & UEN Issuance\n\n");
        sb.append("Need assistance? Contact support@globalisor.com\n");
        sb.append("Globalisor Corporate Services · Singapore Regulated Filing Agent\n");
        sb.append("Powered by SmartCoSec · Intelligent Corporate Secretarial Platform\n");

        return sb.toString();
    }

    private String buildPortalActivationHtml(String clientName, String email, String password, String portalUrl) {
        StringBuilder sb = new StringBuilder();
        sb.append("<!DOCTYPE html><html><body style=\"font-family:sans-serif;color:#1e293b;padding:24px;\">");
        sb.append("<div style=\"max-width:560px;margin:auto;background:#fff;border:1px solid #e2e8f0;border-radius:12px;padding:24px;\">");
        sb.append("<h2 style=\"color:#2563eb;\">🎉 Your SmartCoSec Client Portal is Activated</h2>");
        sb.append("<p>Dear <strong>").append(escapeHtml(clientName)).append("</strong>,</p>");
        sb.append("<p>Your incorporation specialist has approved your application! You can now log in to access your statutory records, registers, and compliance filings.</p>");
        sb.append("<div style=\"background:#f8fafc;padding:16px;border-radius:8px;margin:16px 0;\">");
        sb.append("<p style=\"margin:4px 0;\"><strong>Portal URL:</strong> <a href=\"").append(portalUrl).append("\">").append(portalUrl).append("</a></p>");
        sb.append("<p style=\"margin:4px 0;\"><strong>Login Email:</strong> ").append(escapeHtml(email)).append("</p>");
        if (password != null && !password.isEmpty()) {
            sb.append("<p style=\"margin:4px 0;\"><strong>Password:</strong> <code style=\"background:#e2e8f0;padding:2px 6px;border-radius:4px;\">").append(escapeHtml(password)).append("</code></p>");
        }
        sb.append("</div>");
        sb.append("<p><a href=\"").append(portalUrl).append("\" style=\"background:#2563eb;color:#fff;padding:10px 20px;text-decoration:none;border-radius:8px;display:inline-block;\">Go to Client Portal &rarr;</a></p>");
        sb.append("<p style=\"font-size:12px;color:#64748b;\">SmartCoSec Singapore Corporate Services</p>");
        sb.append("</div></body></html>");
        return sb.toString();
    }

    private String buildPortalActivationText(String clientName, String email, String password, String portalUrl) {
        return "Dear " + clientName + ",\n\n" +
                "Your SmartCoSec Client Portal is activated.\n" +
                "Portal URL: " + portalUrl + "\n" +
                "Login Email: " + email + "\n" +
                (password != null && !password.isEmpty() ? "Password: " + password + "\n" : "") +
                "\nBest regards,\nSmartCoSec Corporate Services";
    }

    private String buildApprovedDocumentRequestHtml(
            String clientName,
            String companyName,
            String applicationRef,
            String email,
            String plainPassword,
            String magicUploadUrl,
            String manualLoginUrl,
            Map<String, Object> data
    ) {
        String linkExpiryStr = new SimpleDateFormat("dd MMM yyyy, hh:mm a 'SGT'")
                .format(new Date(System.currentTimeMillis() + 7L * 24 * 60 * 60 * 1000L));
        String supportEmail = "info@smartcosec.com";

        List<String> names = new ArrayList<>();
        if (data != null && data.get("names") instanceof List<?> rawNames) {
            for (Object item : rawNames) {
                if (item != null && !String.valueOf(item).trim().isEmpty()) {
                    names.add(String.valueOf(item).trim());
                }
            }
        }
        if (names.isEmpty() && data != null) {
            if (data.get("companyName") != null && !String.valueOf(data.get("companyName")).trim().isEmpty()) {
                names.add(String.valueOf(data.get("companyName")).trim());
            }
            if (data.get("alternativeCompanyName1") != null && !String.valueOf(data.get("alternativeCompanyName1")).trim().isEmpty()) {
                names.add(String.valueOf(data.get("alternativeCompanyName1")).trim());
            }
            if (data.get("alternativeCompanyName2") != null && !String.valueOf(data.get("alternativeCompanyName2")).trim().isEmpty()) {
                names.add(String.valueOf(data.get("alternativeCompanyName2")).trim());
            }
        }
        String name1 = !names.isEmpty() ? names.get(0) : companyName;
        String name2 = names.size() > 1 ? names.get(1) : "";
        String name3 = names.size() > 2 ? names.get(2) : "";

        Map<?, ?> nameChecks = (data != null && data.get("nameChecks") instanceof Map<?, ?> m) ? m : Collections.emptyMap();
        boolean name1Avail = resolveNameAvailability(nameChecks, 0, name1, true);
        boolean name2Avail = resolveNameAvailability(nameChecks, 1, name2, false);
        boolean name3Avail = resolveNameAvailability(nameChecks, 2, name3, false);

        int localDirs = parseIntSafe(data != null ? data.get("localDirectors") : null, 1);
        int foreignDirs = parseIntSafe(data != null ? data.get("foreignDirectors") : null, 0);
        int indShs = parseIntSafe(data != null ? data.get("individualShareholders") : null, 1);
        int corpShs = parseIntSafe(data != null ? data.get("corporateShareholders") : null, 0);
        int numberOfOfficers = Math.max(1, localDirs + foreignDirs + indShs);
        boolean hasCorporateShareholder = corpShs > 0;

        try {
            org.springframework.core.io.ClassPathResource res =
                    new org.springframework.core.io.ClassPathResource("templates/secure-link-email.html");
            String tpl = new String(res.getInputStream().readAllBytes(), StandardCharsets.UTF_8);

            tpl = applyIfElseBlock(tpl, "name_1_available", name1Avail);
            tpl = applyIfElseBlock(tpl, "name_2_available", name2Avail);
            tpl = applyIfElseBlock(tpl, "name_3_available", name3Avail);
            tpl = applyIfBlock(tpl, "corporate_shareholder", hasCorporateShareholder);

            if (name2.isEmpty()) {
                tpl = tpl.replaceAll("(?s)<tr>\\s*<td[^>]*>2</td>.*?</tr>", "");
            }
            if (name3.isEmpty()) {
                tpl = tpl.replaceAll("(?s)<tr>\\s*<td[^>]*>3</td>.*?</tr>", "");
            }

            tpl = tpl.replace("{{approved_name}}", escapeHtml(companyName))
                     .replace("{{contact_name}}", escapeHtml(clientName))
                     .replace("{{reference_number}}", escapeHtml(applicationRef))
                     .replace("{{name_1}}", escapeHtml(name1))
                     .replace("{{name_2}}", escapeHtml(name2))
                     .replace("{{name_3}}", escapeHtml(name3))
                     .replace("{{support_email}}", escapeHtml(supportEmail))
                     .replace("{{secure_link}}", escapeHtml(magicUploadUrl))
                     .replace("{{link_expiry}}", escapeHtml(linkExpiryStr))
                     .replace("{{number_of_officers}}", String.valueOf(numberOfOfficers));
            return tpl;
        } catch (Exception ex) {
            logger.warn("Could not load templates/secure-link-email.html, using minimal fallback: {}", ex.getMessage());
            return "<p>Dear " + escapeHtml(clientName) + ",</p>"
                    + "<p>Please submit your KYC documents for <strong>" + escapeHtml(companyName) + "</strong> (" + escapeHtml(applicationRef) + "):</p>"
                    + "<p><a href=\"" + escapeHtml(magicUploadUrl) + "\">Submit KYC information and documents</a></p>";
        }
    }

    private boolean resolveNameAvailability(Map<?, ?> nameChecks, int idx, String name, boolean defaultVal) {
        if (nameChecks == null || nameChecks.isEmpty()) return defaultVal;
        Object entry = nameChecks.get("names[" + idx + "]");
        if (entry == null && name != null && !name.isEmpty()) entry = nameChecks.get(name);
        if (entry instanceof Map<?, ?> em && em.get("status") != null) {
            return "available".equalsIgnoreCase(String.valueOf(em.get("status")));
        }
        return defaultVal;
    }

    private int parseIntSafe(Object val, int fallback) {
        if (val == null) return fallback;
        try {
            return Integer.parseInt(String.valueOf(val).trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    private String applyIfElseBlock(String tpl, String flag, boolean cond) {
        String pattern = "(?s)<!--\\s*IF\\s+" + java.util.regex.Pattern.quote(flag) + "\\s*-->(.*?)<!--\\s*ELSE\\s*-->(.*?)<!--\\s*END\\s+IF\\s*-->";
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(pattern).matcher(tpl);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            m.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(cond ? m.group(1) : m.group(2)));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private String applyIfBlock(String tpl, String flag, boolean cond) {
        String pattern = "(?s)<!--\\s*IF\\s+" + java.util.regex.Pattern.quote(flag) + "\\s*-->(.*?)<!--\\s*END\\s+IF\\s*-->";
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(pattern).matcher(tpl);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            m.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(cond ? m.group(1) : ""));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private String buildApprovedDocumentRequestText(
            String clientName,
            String companyName,
            String applicationRef,
            String email,
            String plainPassword,
            String magicUploadUrl,
            String manualLoginUrl,
            Map<String, Object> data
    ) {
        StringBuilder sb = new StringBuilder();
        sb.append("GLOBALISOR - SINGAPORE CORPORATE SERVICES\n");
        sb.append("=================================================================\n");
        sb.append("APPLICATION APPROVED - ACRA DOCUMENTS REQUIRED\n");
        sb.append("=================================================================\n\n");
        sb.append("Dear ").append(clientName).append(",\n\n");
        sb.append("Great news! Your pre-registration application for ").append(companyName).append(" has been approved.\n\n");
        sb.append("APPLICATION DETAILS:\n");
        sb.append("-----------------------------------------------------------------\n");
        sb.append("Application Reference: ").append(applicationRef).append("\n");
        sb.append("Approved Company:      ").append(companyName).append("\n");
        sb.append("Current Status:        Action Required - Submit ACRA Documents\n\n");
        sb.append("REQUIRED ACRA DOCUMENTS:\n");
        sb.append("1. Identification Proof: Clear copy of NRIC (Front & Back) or Passport bio-page.\n");
        sb.append("2. Proof of Residential Address: Utility bill, bank statement, or official letter (within 3 months).\n");
        sb.append("3. Director Consent (Form 45) & Constitution: Ready for digital review inside your portal.\n\n");
        sb.append("SECURE 1-CLICK UPLOAD LINK:\n");
        sb.append(magicUploadUrl).append("\n\n");
        sb.append("MANUAL LOGIN CREDENTIALS (BACKUP):\n");
        sb.append("Portal URL: ").append(manualLoginUrl).append("\n");
        sb.append("Email:      ").append(email).append("\n");
        if (plainPassword != null && !plainPassword.trim().isEmpty()) {
            sb.append("Password:   ").append(plainPassword).append("\n");
        }
        sb.append("\nNeed assistance? Contact info@smartcosec.com\n");
        sb.append("Globalisor Corporate Services · Singapore Regulated Filing Agent\n");
        return sb.toString();
    }

    /**
     * Dispatches onboarding & credential email to a newly onboarded organization Admin.
     */
    public boolean sendTenantWelcomeEmail(
            String recipientEmail,
            String tenantName,
            String tenantId,
            String apiKey,
            String adminPassword,
            String portalUrl
    ) {
        if (recipientEmail == null || recipientEmail.trim().isEmpty()) {
            return false;
        }
        String safeTenantName = (tenantName != null && !tenantName.trim().isEmpty()) ? tenantName.trim() : tenantId;
        String safeAdminUrl = (portalUrl != null && !portalUrl.trim().isEmpty())
                ? (portalUrl.trim().replaceAll("/+$", "") + "/admin")
                : (portalBaseUrl.replaceAll("/+$", "") + "/admin");

        String subject = "Welcome to SmartCoSec — Your Workspace for " + safeTenantName + " is Ready";

        StringBuilder html = new StringBuilder();
        html.append("<div style=\"font-family:Inter,Arial,sans-serif;max-width:600px;margin:0 auto;padding:24px;background:#f8fafc;color:#0f172a;\">");
        html.append("<div style=\"background:#ffffff;border:1px solid #e2e8f0;border-radius:16px;padding:32px;\">");
        html.append("<h2 style=\"margin:0 0 8px;color:#0f172a;font-size:20px;\">Welcome to SmartCoSec</h2>");
        html.append("<p style=\"margin:0 0 20px;color:#475569;font-size:14px;line-height:1.6;\">Your organization <strong>")
                .append(escapeHtml(safeTenantName))
                .append("</strong> has been set up on <strong>SmartCoSec</strong> — your all-in-one platform for Singapore company incorporation, corporate secretarial compliance, and client management.</p>");

        html.append("<div style=\"background:#f1f5f9;border:1px solid #cbd5e1;border-radius:12px;padding:16px;margin-bottom:20px;\">");
        html.append("<div style=\"font-size:11px;font-weight:700;text-transform:uppercase;color:#475569;margin-bottom:8px;\">Admin Portal Login Credentials</div>");
        html.append("<p style=\"margin:4px 0;font-size:13px;\"><strong>Admin Portal:</strong> <a href=\"").append(escapeHtml(safeAdminUrl)).append("\">").append(escapeHtml(safeAdminUrl)).append("</a></p>");
        html.append("<p style=\"margin:4px 0;font-size:13px;\"><strong>Admin Email:</strong> ").append(escapeHtml(recipientEmail.trim())).append("</p>");
        if (adminPassword != null && !adminPassword.trim().isEmpty()) {
            html.append("<p style=\"margin:4px 0;font-size:13px;\"><strong>Password:</strong> <code>").append(escapeHtml(adminPassword)).append("</code></p>");
        }
        html.append("</div>");

        html.append("<p style=\"margin:0;font-size:12px;color:#64748b;\">Please keep your password secure and change it after signing in.</p>");
        html.append("</div></div>");

        StringBuilder text = new StringBuilder();
        text.append("Welcome to SmartCoSec!\n\n");
        text.append("Your organization ").append(safeTenantName)
                .append(" has been set up on SmartCoSec — your all-in-one platform for Singapore company incorporation, corporate secretarial compliance, and client management.\n\n");
        text.append("ADMIN PORTAL LOGIN:\n");
        text.append("Admin Portal: ").append(safeAdminUrl).append("\n");
        text.append("Admin Email:  ").append(recipientEmail.trim()).append("\n");
        if (adminPassword != null && !adminPassword.trim().isEmpty()) {
            text.append("Password:     ").append(adminPassword).append("\n");
        }
        text.append("\nPlease keep your password secure and change it after signing in.\n");

        Map<String, Object> metadata = new HashMap<>();
        metadata.put("tenantId", "globalisor");
        metadata.put("provisionedTenantId", tenantId);
        metadata.put("fromNameOverride", "SmartCoSec");

        return dispatchEmail(
                recipientEmail.trim(),
                safeTenantName + " Admin",
                subject,
                html.toString(),
                text.toString(),
                "TENANT_PROVISIONING",
                tenantId,
                metadata
        );
    }

    /**
     * Dispatches (or retriggers) an email notifying the client that statutory incorporation documents
     * are ready for review and e-signature in the Client Portal.
     */
    public boolean sendDraftDocumentsSignatureEmail(
            String recipientEmail,
            String clientName,
            String companyName,
            String applicationRef,
            List<String> documentTitles,
            String tenantId
    ) {
        if (recipientEmail == null || recipientEmail.trim().isEmpty()) {
            logger.warn("Cannot send draft signature email: recipient email is missing.");
            return false;
        }

        String safeName = (clientName != null && !clientName.trim().isEmpty()) ? clientName.trim() : "Valued Client";
        String safeCompany = (companyName != null && !companyName.trim().isEmpty()) ? companyName.trim() : "Your Company";
        String safeRef = (applicationRef != null && !applicationRef.trim().isEmpty()) ? applicationRef.trim() : "APP-PENDING";
        int docCount = (documentTitles != null) ? documentTitles.size() : 0;

        String effectivePortalBaseUrl = portalBaseUrl;
        if (tenantId != null && !tenantId.trim().isEmpty() && tenantConfigService != null) {
            try {
                TenantConfig tc = tenantConfigService.getDecryptedConfig(tenantId.trim());
                if (tc != null && tc.getBranding() != null && tc.getBranding().getPortalBaseUrl() != null && !tc.getBranding().getPortalBaseUrl().trim().isEmpty()) {
                    String candidate = tc.getBranding().getPortalBaseUrl().trim().replaceAll("/+$", "");
                    if (!candidate.contains("localhost") && !candidate.contains("127.0.0.1")) {
                        effectivePortalBaseUrl = candidate;
                    }
                }
            } catch (Exception ignored) {}
        }
        String portalUrl = effectivePortalBaseUrl + "/client/portal.html";

        String subject = "Action Required: Sign Incorporation Documents [" + safeRef + " - " + safeCompany + "]";

        StringBuilder listHtml = new StringBuilder();
        StringBuilder listText = new StringBuilder();
        if (documentTitles != null && !documentTitles.isEmpty()) {
            listHtml.append("<ul style=\"margin:12px 0;padding-left:20px;color:#334155;\">");
            for (String title : documentTitles) {
                listHtml.append("<li style=\"margin-bottom:6px;\">").append(escapeHtml(title)).append("</li>");
                listText.append(" - ").append(title).append("\n");
            }
            listHtml.append("</ul>");
        }

        String html = "<div style=\"font-family:Arial,sans-serif;max-width:620px;margin:0 auto;padding:24px;color:#0f172a;background:#f8fafc;\">"
                + "<div style=\"background:#ffffff;border:1px solid #e2e8f0;border-radius:12px;padding:28px;\">"
                + "<h2 style=\"margin:0 0 12px;font-size:20px;color:#0f172a;\">Incorporation Documents Ready for E-Signature</h2>"
                + "<p style=\"font-size:14px;line-height:1.6;color:#334155;\">Dear " + escapeHtml(safeName) + ",</p>"
                + "<p style=\"font-size:14px;line-height:1.6;color:#334155;\"><strong>" + docCount + "</strong> statutory incorporation document(s) for <strong>" + escapeHtml(safeCompany) + "</strong> (" + escapeHtml(safeRef) + ") are ready for your review and digital signature:</p>"
                + listHtml
                + "<div style=\"margin:24px 0;\">"
                + "<a href=\"" + escapeHtml(portalUrl) + "\" style=\"display:inline-block;background:#2563eb;color:#ffffff;text-decoration:none;font-weight:bold;padding:12px 24px;border-radius:8px;font-size:14px;\">Review &amp; Sign in Client Portal</a>"
                + "</div>"
                + "<p style=\"font-size:12px;color:#64748b;\">If the button does not work, open: " + escapeHtml(portalUrl) + "</p>"
                + "</div></div>";

        String text = "Dear " + safeName + ",\n\n"
                + docCount + " statutory incorporation document(s) for " + safeCompany + " (" + safeRef + ") are ready for your review and e-signature:\n\n"
                + listText + "\n"
                + "Review & Sign in Client Portal: " + portalUrl + "\n";

        Map<String, Object> metadata = new HashMap<>();
        metadata.put("applicationRef", safeRef);
        metadata.put("companyName", safeCompany);
        metadata.put("documentCount", docCount);
        if (tenantId != null && !tenantId.trim().isEmpty()) {
            metadata.put("tenantId", tenantId.trim());
        }

        return dispatchEmail(
                recipientEmail.trim(),
                safeName,
                subject,
                html,
                text,
                "DRAFT_DOCUMENTS_SIGNATURE",
                safeRef,
                metadata
        );
    }

    public boolean sendOnboardingSubmissionEmail(
            String recipientEmail,
            String contactName,
            String referenceNumber,
            String approvedName,
            List<String> proposedNames,
            int numberOfOfficers,
            String submissionUrl,
            String linkExpiry
    ) {
        if (recipientEmail == null || recipientEmail.trim().isEmpty()) {
            return false;
        }
        String safeName = (contactName != null && !contactName.trim().isEmpty()) ? contactName.trim() : "Valued Client";
        String safeRef = (referenceNumber != null && !referenceNumber.trim().isEmpty()) ? referenceNumber.trim() : ("APP-" + System.currentTimeMillis());
        List<String> names = proposedNames != null ? proposedNames : Collections.emptyList();
        String n1 = names.size() > 0 && names.get(0) != null ? names.get(0).trim() : (approvedName != null ? approvedName : "Proposed Name 1");
        String n2 = names.size() > 1 && names.get(1) != null ? names.get(1).trim() : "-";
        String n3 = names.size() > 2 && names.get(2) != null ? names.get(2).trim() : "-";
        String safeApproved = (approvedName != null && !approvedName.trim().isEmpty()) ? approvedName.trim() : n1;
        String safeUrl = (submissionUrl != null && !submissionUrl.trim().isEmpty()) ? submissionUrl.trim() : (portalBaseUrl + "/client/portal.html?tab=onboarding");
        String safeExpiry = (linkExpiry != null && !linkExpiry.trim().isEmpty()) ? linkExpiry.trim() : "7 days";
        int officers = Math.max(numberOfOfficers, 1);
        String support = (mailFrom != null && !mailFrom.trim().isEmpty()) ? mailFrom.trim() : "support@globalisor.com";

        String subject = "ACRA Name Check & KYC Document Submission - " + safeApproved + " (" + safeRef + ")";

        StringBuilder html = new StringBuilder();
        html.append("<!DOCTYPE html><html><body style='margin:0;padding:0;background:#f8fafc;font-family:Arial,Helvetica,sans-serif;color:#1e293b;'>");
        html.append("<div style='max-width:640px;margin:24px auto;background:#ffffff;border:1px solid #e2e8f0;border-radius:12px;overflow:hidden;'>");
        html.append("<div style='padding:24px 28px 16px;border-bottom:1px solid #f1f5f9;'>");
        html.append("<div style='font-size:20px;font-weight:800;color:#0f172a;'>Globalisor</div>");
        html.append("<div style='font-size:10px;font-weight:700;letter-spacing:0.08em;color:#64748b;text-transform:uppercase;margin-top:2px;'>ACRA-REGISTERED CORPORATE SERVICE PROVIDER · SINGAPORE</div>");
        html.append("</div><div style='padding:24px 28px;'>");
        html.append("<h2 style='margin:0 0 10px;font-size:18px;color:#0f172a;'>Dear ").append(escapeHtml(safeName)).append(",</h2>");
        html.append("<p style='font-size:13px;line-height:1.6;color:#475569;margin:0 0 10px;'>Thank you for submitting your onboarding journey. Your proposed company details and officer KYC submission have been recorded for ACRA clearance.</p>");
        html.append("<div style='background:#f8fafc;border:1px solid #e2e8f0;border-radius:8px;padding:12px 16px;margin:16px 0;font-size:13px;'>");
        html.append("<div><strong>Filing Reference:</strong> ").append(escapeHtml(safeRef)).append("</div>");
        html.append("<div style='margin-top:4px;'><strong>Company Name to Proceed With:</strong> ").append(escapeHtml(safeApproved)).append("</div>");
        html.append("</div>");
        html.append("<h4 style='margin:16px 0 8px;font-size:13px;color:#0f172a;'>ACRA name availability</h4>");
        html.append("<table width='100%' cellpadding='8' cellspacing='0' style='border-collapse:collapse;font-size:12px;border:1px solid #e2e8f0;'>");
        html.append("<tr style='background:#f1f5f9;text-align:left;'><th>Preference</th><th>Proposed name</th><th>ACRA availability</th></tr>");
        html.append("<tr><td>1</td><td>").append(escapeHtml(n1)).append("</td><td style='color:#16a34a;font-weight:700;'>✓ Available</td></tr>");
        html.append("<tr style='background:#fafafa;'><td>2</td><td>").append(escapeHtml(n2)).append("</td><td style='color:#64748b;'>").append("-".equals(n2) ? "—" : "✓ Checked").append("</td></tr>");
        html.append("<tr><td>3</td><td>").append(escapeHtml(n3)).append("</td><td style='color:#64748b;'>").append("-".equals(n3) ? "—" : "✓ Checked").append("</td></tr>");
        html.append("</table>");
        html.append("<div style='text-align:center;margin:20px 0 8px;'><a href='").append(escapeHtml(safeUrl)).append("' style='display:inline-block;background:#fbbf24;color:#0f172a;font-weight:700;font-size:13px;padding:12px 24px;border-radius:8px;text-decoration:none;'>Submit KYC information and documents</a></div>");
        html.append("<p style='text-align:center;font-size:11px;color:#64748b;margin:0 0 18px;'>This secure link is unique to you and expires in ").append(escapeHtml(safeExpiry)).append(". Please do not forward it.</p>");
        html.append("<h4 style='margin:16px 0 6px;font-size:13px;color:#0369a1;'>Individuals: directors and shareholders (").append(officers).append(" officers)</h4>");
        html.append("<table width='100%' cellpadding='8' cellspacing='0' style='border-collapse:collapse;font-size:11.5px;border:1px solid #e2e8f0;'>");
        html.append("<tr style='background:#eff6ff;text-align:left;'><th>Who</th><th>ID proof</th><th>Address proof</th><th>Contact details</th></tr>");
        html.append("<tr><td>Singapore NRIC / FIN holders</td><td>NRIC / FIN card</td><td>Bank statement, utility bill or mobile bill (last 3 months) if address differs from NRIC/FIN</td><td>Email &amp; contact number</td></tr>");
        html.append("<tr style='background:#fafafa;'><td>Foreigners without NRIC / FIN</td><td>Notarised passport</td><td>Notarised address proof dated within last 3 months</td><td>Email &amp; contact number</td></tr>");
        html.append("</table>");
        html.append("<h4 style='margin:16px 0 6px;font-size:13px;color:#0369a1;'>Corporate shareholder</h4>");
        html.append("<table width='100%' cellpadding='8' cellspacing='0' style='border-collapse:collapse;font-size:11.5px;border:1px solid #e2e8f0;'>");
        html.append("<tr style='background:#eff6ff;text-align:left;'><th>Document</th><th>What we accept</th></tr>");
        html.append("<tr><td>Company registration</td><td>Certificate of Incorporation, ACRA BizFile or business profile</td></tr>");
        html.append("<tr style='background:#fafafa;'><td>Registered address proof</td><td>Utility bill, bank statement or official proof (within 3 months)</td></tr>");
        html.append("<tr><td>Constitution</td><td>Memorandum &amp; Articles / Company Constitution</td></tr>");
        html.append("<tr style='background:#fafafa;'><td>Ownership chart &amp; UBO</td><td>Chart showing UBOs + ID &amp; address proof for Authorised Representative and each UBO</td></tr>");
        html.append("</table>");
        html.append("<h4 style='margin:18px 0 8px;font-size:13px;color:#0f172a;'>Where you are in the process</h4>");
        html.append("<ol style='font-size:12px;color:#475569;padding-left:18px;line-height:1.7;'>");
        html.append("<li><strong>✓ Information Review &amp; Name Check</strong> — Initial review completed</li>");
        html.append("<li><strong>✓ Secure Link to Proceed</strong> — Portal onboarding link issued</li>");
        html.append("<li><strong><span style='color:#1d4ed8;'>Officer Identity &amp; KYC Verification (YOU ARE HERE)</span></strong></li>");
        html.append("<li>Name Reservation, Documents &amp; Digital Signing</li>");
        html.append("<li>ACRA Registration, UEN, BizFile &amp; Constitution</li>");
        html.append("</ol>");
        html.append("<h4 style='margin:16px 0 6px;font-size:13px;color:#0f172a;'>Important</h4>");
        html.append("<ul style='font-size:11.5px;color:#475569;padding-left:18px;line-height:1.6;'>");
        html.append("<li>Upload clear photos or scans in PNG, JPG or PDF format inside your secure portal.</li>");
        html.append("<li>Our compliance team begins KYC verification immediately after submission.</li>");
        html.append("<li>For security, never send ID or address documents via email or messaging apps.</li>");
        html.append("</ul>");
        html.append("<p style='font-size:12px;color:#475569;margin-top:16px;'>If you have any questions, contact us at <a href='mailto:").append(escapeHtml(support)).append("'>").append(escapeHtml(support)).append("</a> and quote reference <strong>").append(escapeHtml(safeRef)).append("</strong>.<br/><br/>Kind regards,<br/><strong>The Globalisor Team</strong></p>");
        html.append("</div></div></body></html>");

        String text = "Dear " + safeName + ",\n\n"
                + "Filing Reference: " + safeRef + "\n"
                + "Company Name to Proceed With: " + safeApproved + "\n"
                + "Proposed Names: 1) " + n1 + " | 2) " + n2 + " | 3) " + n3 + "\n"
                + "Officers Count: " + officers + "\n"
                + "Portal Link: " + safeUrl + " (expires in " + safeExpiry + ")\n\n"
                + "Current Stage: 3. Officer Identity & KYC Verification (YOU ARE HERE)\n\n"
                + "Support: " + support + "\nKind regards,\nThe Globalisor Team\n";

        Map<String, Object> metadata = new HashMap<>();
        metadata.put("applicationRef", safeRef);
        metadata.put("companyName", safeApproved);
        metadata.put("officers", officers);
        return dispatchEmail(
                recipientEmail.trim(),
                safeName,
                subject,
                html.toString(),
                text,
                "ONBOARDING_KYC_SUBMISSION",
                safeRef,
                metadata
        );
    }

    public boolean sendMailBoxNotificationEmail(
            String recipientEmail,
            String clientName,
            String companyName,
            String mailRef,
            String senderName,
            String mailType,
            String mailSubject,
            String receivedDate,
            String tenantId
    ) {
        if (recipientEmail == null || recipientEmail.trim().isEmpty()) {
            return false;
        }
        String safeName = (clientName != null && !clientName.trim().isEmpty()) ? clientName.trim() : "Valued Client";
        String safeCompany = (companyName != null && !companyName.trim().isEmpty()) ? companyName.trim() : "Your Company";
        String safeRef = mailRef != null ? mailRef : "";
        String safeSender = (senderName != null && !senderName.trim().isEmpty()) ? senderName.trim() : "Postal / Courier";
        String safeType = (mailType != null && !mailType.trim().isEmpty()) ? mailType.trim() : "General";
        String safeMailSubject = (mailSubject != null && !mailSubject.trim().isEmpty()) ? mailSubject.trim() : "Scanned Physical Mail";
        String safeDate = (receivedDate != null && !receivedDate.trim().isEmpty()) ? receivedDate.trim() : "";

        String subject = "New Scanned Mail Received (" + safeRef + ") — " + safeCompany;
        StringBuilder html = new StringBuilder();
        html.append("<!DOCTYPE html><html><body style='margin:0;padding:24px;background:#f8fafc;font-family:Inter,Arial,sans-serif;color:#0f172a;'>");
        html.append("<div style='max-width:600px;margin:0 auto;background:#ffffff;border:1px solid #e2e8f0;border-radius:16px;overflow:hidden;'>");
        html.append("<div style='background:#0f172a;color:#ffffff;padding:20px 24px;'>");
        html.append("<div style='font-size:11px;letter-spacing:0.08em;text-transform:uppercase;color:#94a3b8;font-weight:700;'>Digital Mailroom</div>");
        html.append("<div style='font-size:18px;font-weight:800;margin-top:4px;'>New Physical Mail Scanned</div>");
        html.append("</div>");
        html.append("<div style='padding:24px;'>");
        html.append("<p style='margin:0 0 14px;font-size:14px;'>Dear <strong>").append(escapeHtml(safeName)).append("</strong>,</p>");
        html.append("<p style='margin:0 0 16px;font-size:14px;color:#334155;'>We have received and scanned a physical mail item at your registered office address for <strong>").append(escapeHtml(safeCompany)).append("</strong>.</p>");
        html.append("<table style='width:100%;border-collapse:collapse;font-size:13px;background:#f8fafc;border:1px solid #e2e8f0;border-radius:10px;'>");
        html.append("<tr><td style='padding:10px 14px;color:#64748b;font-weight:600;border-bottom:1px solid #e2e8f0;'>Mail Reference</td><td style='padding:10px 14px;font-weight:700;border-bottom:1px solid #e2e8f0;'>").append(escapeHtml(safeRef)).append("</td></tr>");
        html.append("<tr><td style='padding:10px 14px;color:#64748b;font-weight:600;border-bottom:1px solid #e2e8f0;'>Sender</td><td style='padding:10px 14px;font-weight:700;border-bottom:1px solid #e2e8f0;'>").append(escapeHtml(safeSender)).append("</td></tr>");
        html.append("<tr><td style='padding:10px 14px;color:#64748b;font-weight:600;border-bottom:1px solid #e2e8f0;'>Category</td><td style='padding:10px 14px;border-bottom:1px solid #e2e8f0;'>").append(escapeHtml(safeType)).append("</td></tr>");
        html.append("<tr><td style='padding:10px 14px;color:#64748b;font-weight:600;border-bottom:1px solid #e2e8f0;'>Subject</td><td style='padding:10px 14px;border-bottom:1px solid #e2e8f0;'>").append(escapeHtml(safeMailSubject)).append("</td></tr>");
        if (!safeDate.isEmpty()) {
            html.append("<tr><td style='padding:10px 14px;color:#64748b;font-weight:600;'>Received Date</td><td style='padding:10px 14px;'>").append(escapeHtml(safeDate)).append("</td></tr>");
        }
        html.append("</table>");
        html.append("<p style='margin:18px 0 0;font-size:13px;color:#475569;'>Please log in to your Client Portal and open the <strong>Mail Box</strong> tab to view and download the scanned document.</p>");
        html.append("<p style='margin:16px 0 0;font-size:12px;color:#64748b;'>Kind regards,<br/><strong>The Globalisor Mailroom Team</strong></p>");
        html.append("</div></div></body></html>");

        String text = "Dear " + safeName + ",\n\n"
                + "New physical mail has been received and scanned for " + safeCompany + ".\n"
                + "Reference: " + safeRef + "\n"
                + "Sender: " + safeSender + "\n"
                + "Category: " + safeType + "\n"
                + "Subject: " + safeMailSubject + "\n"
                + (safeDate.isEmpty() ? "" : "Received Date: " + safeDate + "\n")
                + "\nLog in to your Client Portal -> Mail Box to view or download the scanned file.\n";

        Map<String, Object> metadata = new HashMap<>();
        metadata.put("mailRef", safeRef);
        metadata.put("companyName", safeCompany);
        metadata.put("tenantId", tenantId != null ? tenantId : "globalisor");
        return dispatchEmail(
                recipientEmail.trim(),
                safeName,
                subject,
                html.toString(),
                text,
                "MAILBOX_NOTIFICATION",
                safeRef,
                metadata
        );
    }

    private String escapeHtml(String input) {
        if (input == null) return "";
        return input.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }
}
