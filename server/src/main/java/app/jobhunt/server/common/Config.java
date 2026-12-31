package app.jobhunt.server.common;

import java.nio.file.Path;
import java.util.Map;

/** All settings come from environment variables; see .env.example. */
public record Config(String host, int port, Path data, boolean trustProxy, String smtpHost, int smtpPort, String smtpUser, String smtpPassword, String mailFrom,
              String business, String support, String googleId, String googleSecret,
              String claudeKey, String claudeUrl, String aiModel, int aiUses, double aiBudget, double dollar) {
    public static Config load(Map<String, String> env) {
        var c = new Config(env.getOrDefault("HOST", "127.0.0.1"), Integer.parseInt(env.getOrDefault("PORT", "8080")),
                Path.of(env.getOrDefault("DATA_DIR", "server-data")), "1".equals(env.get("TRUST_PROXY")),
                blank(env.get("SMTP_HOST")), Integer.parseInt(env.getOrDefault("SMTP_PORT", "465")), blank(env.get("SMTP_USER")),
                blank(env.get("SMTP_PASSWORD")), blank(env.getOrDefault("MAIL_FROM", env.get("SMTP_USER"))),
                env.getOrDefault("BUSINESS_NAME", "sys titan"), blank(env.get("SUPPORT_EMAIL")), blank(env.get("GOOGLE_CLIENT_ID")), blank(env.get("GOOGLE_CLIENT_SECRET")),
                blank(env.get("CLAUDE_API_KEY")), or(env, "CLAUDE_URL", "https://api.anthropic.com"), or(env, "AI_MODEL", "claude-haiku-5-5"),
                Integer.parseInt(or(env, "AI_USES_PER_MONTH", "500")), Double.parseDouble(or(env, "AI_BUDGET_USD", "5")), Double.parseDouble(or(env, "USD_INR", "93")));
        if (!c.claudeUrl.startsWith("https://") && !c.claudeUrl.startsWith("http://127.0.0.1:")) throw new IllegalStateException("CLAUDE_URL must use https.");
        // Without email the codes are printed on screen, which is only safe on your own computer.
        if (c.devMode() && !c.host.equals("127.0.0.1")) throw new IllegalStateException("Set SMTP_HOST before opening this server to other computers (HOST=" + c.host + ").");
        if (!c.devMode() && c.mailFrom == null) throw new IllegalStateException("Set MAIL_FROM to the address that codes are sent from.");
        if (!c.devMode() && c.support == null) throw new IllegalStateException("Set SUPPORT_EMAIL. People need a way to reach you, and problem reports go there.");
        return c;
    }

    public boolean devMode() { return smtpHost == null; }

    private static String or(Map<String, String> env, String name, String usual) { String s = blank(env.get(name)); return s == null ? usual : s; }
    private static String blank(String s) { return s == null || s.isBlank() ? null : s.strip(); }
}
