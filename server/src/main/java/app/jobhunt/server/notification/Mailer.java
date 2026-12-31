package app.jobhunt.server.notification;

import app.jobhunt.server.common.ApiError;
import app.jobhunt.server.common.Config;
import jakarta.mail.Authenticator;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.PasswordAuthentication;
import jakarta.mail.SendFailedException;
import jakarta.mail.Session;
import jakarta.mail.Transport;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import java.util.Properties;

public class Mailer {
    private final Config config;
    private volatile boolean broken;

    public Mailer(Config config) { this.config = config; }

    /** True when codes are printed in the server window instead of being emailed. */
    public boolean onScreen() { return config.devMode(); }

    /** Signs in to the mail server once, without sending anything, and says in this window how that went. */
    public void check() {
        if (config.devMode()) return;
        try (var t = session().getTransport("smtp")) {
            t.connect();
            broken = false;
            System.out.println("Email is working. Codes go out from " + config.mailFrom() + ".");
        } catch (MessagingException e) {
            broken = true;
            System.err.println("Email is NOT working, so nobody can get a code. " + (e instanceof jakarta.mail.AuthenticationFailedException ? "The mail server refused SMTP_USER or SMTP_PASSWORD. Gmail needs an app password, not your usual one." : String.valueOf(e.getMessage())));
        }
    }

    /**
     * Refuses at once when the last try failed, rather than leaving someone waiting for a code. It looks again in the meantime.
     * The answer is the same for every address, so it does not reveal who has an account.
     */
    public void needed() {
        if (!broken) return;
        Thread.startVirtualThread(this::check);
        throw new ApiError(503, "email", "Our email is not working right now, so no code can be sent. Try again in a few minutes.");
    }

    /** Sends in the background, so the response time does not reveal whether an address has an account. */
    public void send(String to, String subject, String text) {
        if (config.devMode()) {
            System.out.println("\n--- Email not set up, so it is shown here ---\nTo: " + to + "\n" + subject + "\n\n" + text + "\n---\n");
            return;
        }
        Thread.startVirtualThread(() -> {
            try { deliver(to, subject, text); broken = false; }
            catch (SendFailedException e) { System.err.println("The mail server refused one address."); }
            catch (MessagingException e) { broken = true; System.err.println("Could not send email: " + e); }
        });
    }

    private void deliver(String to, String subject, String text) throws MessagingException {
        var m = new MimeMessage(session());
        m.setFrom(new InternetAddress(config.mailFrom()));
        m.setRecipient(Message.RecipientType.TO, new InternetAddress(to));
        m.setSubject(subject, "UTF-8");
        m.setText(text, "UTF-8");
        Transport.send(m);
    }

    private Session session() {
        var p = new Properties();
        p.put("mail.smtp.host", config.smtpHost());
        p.put("mail.smtp.port", String.valueOf(config.smtpPort()));
        p.put("mail.smtp.connectiontimeout", "15000");
        p.put("mail.smtp.timeout", "15000");
        p.put("mail.smtp.auth", String.valueOf(config.smtpUser() != null));
        if (config.smtpPort() == 465) { p.put("mail.smtp.ssl.enable", "true"); p.put("mail.smtp.ssl.checkserveridentity", "true"); }
        else if (config.smtpUser() != null) { p.put("mail.smtp.starttls.enable", "true"); p.put("mail.smtp.starttls.required", "true"); p.put("mail.smtp.ssl.checkserveridentity", "true"); }
        return Session.getInstance(p, new Authenticator() {
            @Override protected PasswordAuthentication getPasswordAuthentication() { return new PasswordAuthentication(config.smtpUser(), config.smtpPassword()); }
        });
    }
}
