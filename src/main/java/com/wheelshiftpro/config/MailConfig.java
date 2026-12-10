package com.wheelshiftpro.config;

import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

import java.io.InputStream;
import java.util.Arrays;
import java.util.Properties;

/**
 * Email delivery (issue 025). With {@code spring.mail.host} set (SPRING_MAIL_HOST, …), Spring Boot's mail
 * auto-configuration provides an SMTP {@link JavaMailSender}. Without it (local dev, tests) this configuration
 * provides a <b>log-only</b> sender: messages are written to the log instead of being sent, and a warning says so.
 */
@Configuration
@Slf4j
public class MailConfig {

    @Bean
    @ConditionalOnExpression("'${spring.mail.host:}'.isEmpty()")
    public JavaMailSender logOnlyMailSender() {
        log.warn("spring.mail.host is not set: emails are logged, not sent (set SPRING_MAIL_HOST to send them)");
        return new LogOnlyMailSender();
    }

    /** Logs every message instead of sending it. */
    static class LogOnlyMailSender implements JavaMailSender {

        @Override
        public MimeMessage createMimeMessage() {
            return new MimeMessage(Session.getInstance(new Properties()));
        }

        @Override
        public MimeMessage createMimeMessage(InputStream contentStream) throws MailException {
            return createMimeMessage();
        }

        @Override
        public void send(MimeMessage... mimeMessages) throws MailException {
            for (MimeMessage message : mimeMessages) {
                try {
                    log.info("[mail:log-only] to={} subject={}", Arrays.toString(message.getAllRecipients()),
                            message.getSubject());
                } catch (Exception e) {
                    log.info("[mail:log-only] MIME message (unreadable headers)");
                }
            }
        }

        @Override
        public void send(SimpleMailMessage... simpleMessages) throws MailException {
            for (SimpleMailMessage message : simpleMessages) {
                log.info("[mail:log-only] to={} subject={}\n{}", Arrays.toString(message.getTo()),
                        message.getSubject(), message.getText());
            }
        }
    }
}
