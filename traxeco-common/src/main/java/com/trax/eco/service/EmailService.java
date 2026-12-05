package com.trax.eco.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;
import org.springframework.http.ResponseEntity;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.ArrayList;

@Service
public class EmailService {

    private static final Logger logger = LoggerFactory.getLogger(EmailService.class);

    @Autowired(required = false)
    private JavaMailSender mailSender;

    @Value("${spring.mail.username:}")
    private String fromEmail;
    
    @Value("${app.mail.webhook-url:}")
    private String webhookUrl;
    
    @Value("${app.mail.webhook-secret:}")
    private String webhookSecret;

    @Async
    public void sendEmail(String to, String subject, String text) {
        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(fromEmail);
            message.setTo(to);
            message.setSubject(subject);
            message.setText(text);
            mailSender.send(message);
            logger.info("Successfully sent email to {}", to);
        } catch (Exception e) {
            logger.error("Failed to send email to {}: {}", to, e.getMessage());
            throw new RuntimeException("Email sending failed", e);
        }
    }
    
    @Async
    public void sendHtmlEmail(String[] to, String subject, String text) {
        for (String recipient : to) {
            try {
                if (recipient == null || recipient.trim().isEmpty()) continue;

                if (webhookUrl != null && !webhookUrl.trim().isEmpty()) {
                    RestTemplate restTemplate = new RestTemplate();
                    Map<String, Object> payload = new HashMap<>();
                    payload.put("secret", webhookSecret);
                    payload.put("to", recipient.trim());
                    payload.put("cc", "");
                    payload.put("subject", subject);
                    payload.put("body", text);
                    
                    ResponseEntity<String> response = restTemplate.postForEntity(webhookUrl, payload, String.class);
                    if (response.getStatusCode().is2xxSuccessful()) {
                        logger.info("Successfully sent individual HTML email via HTTPS Webhook to {}", recipient);
                    } else {
                        logger.warn("Webhook returned status: {}", response.getStatusCode());
                    }
                    continue;
                }

                if (mailSender == null) {
                    logger.error("mailSender is null, cannot fallback to SMTP");
                    continue;
                }
                
                jakarta.mail.internet.MimeMessage message = mailSender.createMimeMessage();
                org.springframework.mail.javamail.MimeMessageHelper helper = new org.springframework.mail.javamail.MimeMessageHelper(message, true, "UTF-8");
                helper.setFrom(fromEmail);
                helper.setTo(recipient.trim());
                helper.setSubject(subject);
                helper.setText(text, true); // true = HTML
                mailSender.send(message);
                logger.info("Successfully sent HTML email via SMTP to {}", recipient);
            } catch (Exception e) {
                logger.error("Failed to send HTML email to {}: {}", recipient, e.getMessage());
            }
        }
    }

    @Async
    public void sendHtmlEmailWithCc(String to, String[] cc, String subject, String text) {
        try {
            List<String> validCc = new ArrayList<>();
            if (cc != null) {
                for (String c : cc) {
                    if (c != null && !c.trim().isEmpty() && !c.trim().equalsIgnoreCase(to != null ? to.trim() : "")) {
                        validCc.add(c.trim());
                    }
                }
            }

            // 1. Thử gửi qua Webhook HTTPS (bỏ qua Firewall chặn SMTP)
            if (webhookUrl != null && !webhookUrl.trim().isEmpty()) {
                RestTemplate restTemplate = new RestTemplate();
                Map<String, Object> payload = new HashMap<>();
                payload.put("secret", webhookSecret);
                payload.put("to", to != null ? to.trim() : "");
                payload.put("cc", String.join(",", validCc));
                payload.put("subject", subject);
                payload.put("body", text);
                
                ResponseEntity<String> response = restTemplate.postForEntity(webhookUrl, payload, String.class);
                if (response.getStatusCode().is2xxSuccessful()) {
                    logger.info("Successfully sent HTML email via HTTPS Webhook to {} with {} CCs", to, validCc.size());
                    return;
                } else {
                    logger.warn("Webhook returned status: {}", response.getStatusCode());
                }
            }

            // 2. Fallback về SMTP cũ
            if (to == null || to.trim().isEmpty()) {
                if (cc != null && cc.length > 0) {
                    sendHtmlEmail(cc, subject, text);
                }
                return;
            }
            if (mailSender == null) {
                logger.error("mailSender is null, cannot fallback to SMTP");
                return;
            }
            
            jakarta.mail.internet.MimeMessage message = mailSender.createMimeMessage();
            org.springframework.mail.javamail.MimeMessageHelper helper = new org.springframework.mail.javamail.MimeMessageHelper(message, true, "UTF-8");
            helper.setFrom(fromEmail);
            helper.setTo(to.trim());
            
            if (!validCc.isEmpty()) {
                helper.setCc(validCc.toArray(new String[0]));
            }
            
            helper.setSubject(subject);
            helper.setText(text, true);
            mailSender.send(message);
            logger.info("Successfully sent HTML email via SMTP to {} with {} CCs", to, validCc.size());
        } catch (Exception e) {
            logger.error("Failed to send HTML email with CC: {}", e.getMessage(), e);
        }
    }
}
