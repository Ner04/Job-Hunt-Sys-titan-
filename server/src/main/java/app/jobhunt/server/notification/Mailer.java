package app.jobhunt.server.notification;

import app.jobhunt.server.common.Config;
import jakarta.mail.Authenticator;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.PasswordAuthentication;
import jakarta.mail.Session;
import jakarta.mail.Transport;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import java.util.Properties;

public class Mailer {
    private final Config config;

    public Mailer(Config config) { this.config = config; }

    /** True when codes are printed in the server window instead of being emailed. */
    public boolean onScreen() { return config.devMode(); }

    /** Sends in the background, so the response time does not reveal whether an address has an account. */
    public void send(String to, String subject, String text) {
        if (config.devMode()) {
            System.out.println("\n--- Email not set up, so it is shown here ---\nTo: " + to + "\n" + subject + "\n\n" + text + "\n---\n");
            return;
        }
        Thread.startVirtualThread(() -> {
            try { deliver(to, subject, text); }
            catch (MessagingException e) { System.err.println("Could not send email: " + e); }
        });
    }

    private void deliver(String to, String subject, String text) throws MessagingException {
        var p = new Properties();
        p.put("mail.smtp.host", config.smtpHost());
        p.put("mail.smtp.port", String.valueOf(config.smtpPort()));
        p.put("mail.smtp.connectiontimeout", "15000");
        p.put("mail.smtp.timeout", "15000");
        p.put("mail.smtp.auth", String.valueOf(config.smtpUser() != null));
        if (config.smtpPort() == 465) { p.put("mail.smtp.ssl.enable", "true"); p.put("mail.smtp.ssl.checkserveridentity", "true"); }
        else if (config.smtpUser() != null) { p.put("mail.smtp.starttls.enable", "true"); p.put("mail.smtp.starttls.required", "true"); p.put("mail.smtp.ssl.checkserveridentity", "true"); }
        var session = Session.getInstance(p, new Authenticator() {
            @Override protected PasswordAuthentication getPasswordAuthentication() { return new PasswordAuthentication(config.smtpUser(), config.smtpPassword()); }
        });
        var m = new MimeMessage(session);
        m.setFrom(new InternetAddress(config.mailFrom()));
        m.setRecipient(Message.RecipientType.TO, new InternetAddress(to));
        m.setSubject(subject, "UTF-8");
        m.setText(text, "UTF-8");
        Transport.send(m);
    }
}
