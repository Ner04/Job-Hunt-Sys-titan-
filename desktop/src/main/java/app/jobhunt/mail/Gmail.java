package app.jobhunt.mail;

import app.jobhunt.account.Google;
import app.jobhunt.account.Secrets;
import app.jobhunt.common.SettingsStore;
import app.jobhunt.database.Database;
import app.jobhunt.jobs.Boards;
import jakarta.mail.AuthenticationFailedException;
import jakarta.mail.FetchProfile;
import jakarta.mail.Folder;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.Session;
import jakarta.mail.Transport;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.search.ComparisonTerm;
import jakarta.mail.search.ReceivedDateTerm;
import java.io.IOException;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

/** Reads job mail over IMAP without changing anything in the mailbox, and can email the report to the person's own address. */
public final class Gmail {
    private static final int FIRST_DAYS = 14;
    private final Database db;
    private final MailStore mail;
    private final SettingsStore settings;
    private final Secrets secrets;
    private final AtomicBoolean busy = new AtomicBoolean();
    private final Supplier<Google.Client> google;
    private volatile String error = "";

    public Gmail(Database db, MailStore mail, SettingsStore settings, Path dir, Supplier<Google.Client> google) { this.db = db; this.mail = mail; this.settings = settings; this.google = google; secrets = new Secrets(dir); }

    public Map<String, Object> status() throws SQLException {
        var m = new LinkedHashMap<String, Object>();
        m.put("email", db.get("gmail")); m.put("busy", busy.get()); m.put("error", error); m.put("last", db.get("gmail_last"));
        return m;
    }

    public void connect(String email, String password) throws SQLException, IOException {
        String e = email.strip().toLowerCase(), pw = password.replaceAll("\\s", "");
        if (!e.matches("[a-z0-9._%+-]+@[a-z0-9.-]+\\.[a-z]{2,}")) throw new IllegalArgumentException("Enter your Gmail address.");
        if (!pw.matches("[A-Za-z]{16}")) throw new IllegalArgumentException("That is not an app password. It has 16 letters. Never use your normal Gmail password here.");
        try (var s = open(e, pw, false)) { /* signed in */ }
        catch (AuthenticationFailedException x) { throw new IllegalArgumentException("Gmail refused that app password. Make a new one and try again."); }
        catch (MessagingException x) { throw new IllegalArgumentException("Could not reach Gmail. Check your connection and try again."); }
        secrets.save(e, pw);
        db.put("gmail_auth", "password");
        db.put("gmail", e);
        error = "";
        sync();
    }

    public void connect(Google.Granted g) throws SQLException, IOException {
        // Only forgets the old key. Cancelling it at Google would cancel the new one too when both are for the same address.
        forget();
        secrets.save(g.email(), g.refreshToken());
        db.put("gmail_auth", "google");
        db.put("gmail", g.email());
        sync();
    }

    private boolean viaGoogle() throws SQLException { return "google".equals(db.get("gmail_auth")); }

    /** What to sign in to Gmail with: the app password, or a fresh one-hour token from Google. */
    private String key(String email) throws SQLException, IOException {
        String saved = secrets.load(email);
        if (!viaGoogle()) return saved;
        Google.Client c = google.get();
        if (c == null) throw new IOException("the account server cannot be reached");
        return Google.access(c, saved);
    }

    /** Forgets the key here and, when it came from Google, cancels it there as well. */
    public void disconnect() throws SQLException {
        String e = db.get("gmail");
        if (e != null && viaGoogle()) try {
            String key = secrets.load(e);
            // In the background, so that disconnecting also works without internet.
            if (key != null) Thread.ofPlatform().start(() -> { if (!Google.revoke(key)) System.err.println("Google was not told that Gmail is disconnected. It can also be removed at myaccount.google.com/connections."); });
        } catch (IOException x) { System.err.println("The saved Gmail key could not be read: " + x.getMessage()); }
        forget();
    }

    private void forget() throws SQLException {
        String e = db.get("gmail");
        if (e != null) secrets.remove(e);
        db.put("gmail", null);
        db.put("gmail_last", null);
        error = "";
    }

    public boolean sync() throws SQLException {
        String email = db.get("gmail");
        if (email == null || !busy.compareAndSet(false, true)) return false;
        Thread.startVirtualThread(() -> {
            try { read(email); error = ""; }
            catch (AuthenticationFailedException | Google.Revoked e) { error = "Gmail no longer accepts this connection. Disconnect, then connect again."; }
            catch (Exception e) { e.printStackTrace(); error = "Could not read Gmail: " + e.getMessage(); }
            finally { busy.set(false); }
        });
        return true;
    }

    private void read(String email) throws Exception {
        LocalDateTime started = LocalDateTime.now();
        String last = db.get("gmail_last");
        // Look back an hour further than needed; anything already seen is skipped by its message id.
        LocalDateTime since = last == null ? started.minusDays(FIRST_DAYS) : LocalDateTime.parse(last).minusHours(1);
        List<String> ignore = settings.load().ignoreSenders();
        try (var box = open(email, key(email), viaGoogle()); Folder f = allMail(box)) {
            f.open(Folder.READ_ONLY);
            // IMAP searches by whole day in the server's time zone, so ask for a day more and trim below.
            Message[] list = f.search(new ReceivedDateTerm(ComparisonTerm.GE, Date.from(since.minusDays(1).atZone(ZoneId.systemDefault()).toInstant())));
            var want = new FetchProfile();
            want.add(FetchProfile.Item.ENVELOPE);
            for (String h : List.of("List-Unsubscribe", "In-Reply-To", "Message-ID")) want.add(h);
            for (int i = 0; i < list.length; i += 200) {
                Message[] part = Arrays.copyOfRange(list, i, Math.min(list.length, i + 200));
                f.fetch(part, want);
                for (Message m : part) one(m, email, since, ignore);
            }
        }
        db.put("gmail_last", started.withNano(0).toString());
    }

    private void one(Message m, String self, LocalDateTime since, List<String> ignore) throws MessagingException, SQLException {
        LocalDateTime at = LocalDateTime.ofInstant(m.getReceivedDate().toInstant(), ZoneId.systemDefault()).withNano(0);
        if (at.isBefore(since) || m.getFrom() == null || m.getFrom().length == 0 || !(m.getFrom()[0] instanceof InternetAddress from) || from.getAddress() == null) return;
        String subject = m.getSubject() == null ? "" : m.getSubject(), addr = from.getAddress();
        boolean bulk = m.getHeader("List-Unsubscribe") != null;
        String[] id = m.getHeader("Message-ID");
        String key = id == null ? at + "|" + addr + "|" + subject : id[0].strip();
        if (!MailRules.worthReading(addr, subject, bulk, self, ignore) || mail.seen(key)) return;
        String body;
        try { body = text(m); }
        catch (IOException | MessagingException e) { System.err.println("Skipped one unreadable email: " + e.getMessage()); return; }
        boolean reply = m.getHeader("In-Reply-To") != null || subject.toLowerCase().startsWith("re:");
        var found = MailRules.read(new MailRules.Mail(from.getPersonal() == null ? "" : from.getPersonal(), addr, subject, body, reply, bulk, at));
        if (found != null) mail.save(key, at, addr, subject, found);
    }

    /** Only the text parts are downloaded, never the attachments. */
    private static String text(Part p) throws MessagingException, IOException {
        if (p.isMimeType("text/plain") && !Part.ATTACHMENT.equalsIgnoreCase(p.getDisposition())) return String.valueOf(p.getContent());
        if (p.isMimeType("text/html") && !Part.ATTACHMENT.equalsIgnoreCase(p.getDisposition()))
            return Boards.text(String.valueOf(p.getContent()).replaceAll("(?is)<(style|script|head)\\b.*?</\\1>", " ").replaceAll("(?i)</(tr|td|table)>", "\n"));
        if (!(p.isMimeType("multipart/*") && p.getContent() instanceof Multipart mp)) return "";
        String html = "";
        for (int i = 0; i < mp.getCount(); i++) {
            Part x = mp.getBodyPart(i);
            String t = text(x);
            if (t.isBlank()) continue;
            if (!x.isMimeType("text/html")) return t;
            if (html.isEmpty()) html = t;
        }
        return html;
    }

    private static jakarta.mail.Store open(String email, String password, boolean token) throws MessagingException {
        String test = System.getenv("JOBHUNT_TEST_IMAP"), scheme = test == null ? "imaps" : "imap";
        var p = new Properties();
        for (String s : List.of("imap", "imaps")) {
            p.put("mail." + s + ".peek", "true"); // reading must not mark anything as read
            p.put("mail." + s + ".connectiontimeout", "15000");
            p.put("mail." + s + ".timeout", "60000");
            if (token) p.put("mail." + s + ".auth.mechanisms", "XOAUTH2");
        }
        p.put("mail.imaps.ssl.checkserveridentity", "true");
        var box = Session.getInstance(p).getStore(scheme);
        if (test == null) box.connect("imap.gmail.com", 993, email, password);
        else box.connect("127.0.0.1", Integer.parseInt(test), email, password);
        return box;
    }

    /** Gmail's "All Mail", whatever its name in the person's language, so archived mail counts too. */
    private static Folder allMail(jakarta.mail.Store box) throws MessagingException {
        for (Folder f : box.getDefaultFolder().list("*"))
            if (f instanceof com.sun.mail.imap.IMAPFolder i && Arrays.asList(i.getAttributes()).contains("\\All")) return f;
        return box.getFolder("INBOX");
    }

    /** Only ever to the person's own address. */
    public void sendToSelf(String subject, String text) throws SQLException, IOException, MessagingException {
        String email = db.get("gmail");
        if (email != null) send(email, "", subject, text, null, null);
    }

    /** One email, which the person has read and pressed Send on. */
    public void send(String to, String name, String subject, String text, Path file, String fileName) throws SQLException, IOException, MessagingException {
        String email = db.get("gmail"), test = System.getenv("JOBHUNT_TEST_SMTP");
        if (email == null) throw new IllegalArgumentException("Connect Gmail under Settings first. The email goes out from your own address.");
        var p = new Properties();
        p.put("mail.smtp.ssl.enable", String.valueOf(test == null));
        p.put("mail.smtp.ssl.checkserveridentity", "true");
        p.put("mail.smtp.connectiontimeout", "15000");
        p.put("mail.smtp.timeout", "30000");
        p.put("mail.smtp.auth", String.valueOf(test == null));
        if (viaGoogle()) p.put("mail.smtp.auth.mechanisms", "XOAUTH2");
        var session = Session.getInstance(p);
        var m = new MimeMessage(session);
        m.setFrom(name.isBlank() ? new InternetAddress(email) : new InternetAddress(email, name, "UTF-8"));
        m.setRecipient(Message.RecipientType.TO, new InternetAddress(to, true));
        m.setSubject(subject, "UTF-8");
        if (file == null) m.setText(text, "UTF-8");
        else {
            var words = new jakarta.mail.internet.MimeBodyPart();
            words.setText(text, "UTF-8");
            var resume = new jakarta.mail.internet.MimeBodyPart();
            resume.attachFile(file.toFile());
            resume.setHeader("Content-Type", fileName.endsWith(".pdf") ? "application/pdf" : "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
            resume.setFileName(jakarta.mail.internet.MimeUtility.encodeText(fileName, "UTF-8", null));
            m.setContent(new jakarta.mail.internet.MimeMultipart(words, resume));
        }
        m.setSentDate(new Date());
        m.saveChanges();
        try (Transport t = session.getTransport("smtp")) {
            if (test == null) t.connect("smtp.gmail.com", 465, email, key(email)); else t.connect("127.0.0.1", Integer.parseInt(test), email, "test");
            t.sendMessage(m, m.getAllRecipients());
        }
    }
}
