package com.drip.store.service;

import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

/** Sends emails in the background so a slow or failing mail server never holds up checkout. */
@Component
public class SmtpMailOutbox implements MailOutbox {

    private static final Logger log = LoggerFactory.getLogger(SmtpMailOutbox.class);

    private final ObjectProvider<JavaMailSender> sender;

    public SmtpMailOutbox(ObjectProvider<JavaMailSender> sender) {
        this.sender = sender;
    }

    @Async
    @Override
    public void send(String from, String to, String subject, String text, String html) {
        JavaMailSender mail = sender.getIfAvailable();
        if (mail == null) return;
        try {
            MimeMessage msg = mail.createMimeMessage();
            MimeMessageHelper h = new MimeMessageHelper(msg, true, "UTF-8");
            h.setFrom(from);
            h.setTo(to);
            h.setSubject(subject);
            h.setText(text, html);
            mail.send(msg);
            log.info("Sent email \"{}\"", subject);
        } catch (Exception e) {
            log.warn("Could not send email \"{}\": {}", subject, e.getMessage());
        }
    }
}
