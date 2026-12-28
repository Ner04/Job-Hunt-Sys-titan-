package app.jobhunt.account;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

/** Keeps the Gmail password or Google permission in the Mac Keychain, or encrypted for this Windows user. Never in the database. */
public final class Secrets {
    private static final String OS = System.getProperty("os.name").toLowerCase(), SERVICE = "jobhunt-gmail";
    private final Path dir;

    public Secrets(Path dir) { this.dir = dir; }

    public void save(String email, String password) throws IOException {
        if (!password.matches("[A-Za-z0-9._~/+=-]{10,2000}")) throw new IOException("That key has characters this computer cannot store.");
        if (OS.contains("mac")) {
            // Through stdin, so that the password never shows in the process list.
            run("add-generic-password -U -s " + SERVICE + " -a \"" + email + "\" -w \"" + password + "\"\n", "security", "-i");
        } else if (OS.contains("win")) {
            Files.writeString(file(), run(password, powershell("$p=[Console]::In.ReadToEnd(); ConvertTo-SecureString $p -AsPlainText -Force | ConvertFrom-SecureString")).strip());
        } else if (System.getenv("JOBHUNT_TEST_IMAP") != null) Files.writeString(file(), password);
        else throw new IOException("Gmail can be connected on Mac and Windows only.");
        if (!password.equals(load(email))) throw new IOException("Your computer did not save the password. Unlock your keychain and try again.");
    }

    public String load(String email) throws IOException {
        if (OS.contains("mac")) return run("", "security", "find-generic-password", "-s", SERVICE, "-a", email, "-w").strip();
        if (!Files.exists(file())) throw new IOException("Connect Gmail again.");
        if (!OS.contains("win")) return Files.readString(file());
        return run(Files.readString(file()), powershell("$s=[Console]::In.ReadToEnd().Trim() | ConvertTo-SecureString; [Runtime.InteropServices.Marshal]::PtrToStringAuto([Runtime.InteropServices.Marshal]::SecureStringToBSTR($s))")).strip();
    }

    public void remove(String email) {
        try {
            if (OS.contains("mac")) run("", "security", "delete-generic-password", "-s", SERVICE, "-a", email);
            else Files.deleteIfExists(file());
        } catch (IOException e) { System.err.println("Nothing to remove: " + e.getMessage()); }
    }

    private Path file() { return dir.resolve("gmail.secret"); }

    private static String[] powershell(String script) { return new String[] {"powershell", "-NoProfile", "-NonInteractive", "-Command", script}; }

    private static String run(String input, String... command) throws IOException {
        var p = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        try (var in = p.getOutputStream()) { in.write(input.getBytes(StandardCharsets.UTF_8)); }
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        try {
            if (!p.waitFor(20, TimeUnit.SECONDS) || p.exitValue() != 0) throw new IOException("Your computer's password store refused. Connect Gmail again.");
        } catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IOException(e); }
        return out;
    }
}
