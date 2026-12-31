package app.jobhunt.app;

import app.jobhunt.common.SettingsStore;
import app.jobhunt.database.Database;
import app.jobhunt.jobs.JobStore;
import app.jobhunt.mail.MailStore;
import app.jobhunt.notification.Reminders;
import app.jobhunt.notification.Reports;
import app.jobhunt.outreach.Outreach;
import app.jobhunt.profile.Answers;
import app.jobhunt.profile.ProfileStore;
import app.jobhunt.profile.Resumes;
import app.jobhunt.tracker.Applications;
import app.jobhunt.tracker.Insights;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.Map;

/** One person's data: a single file, with a part for each feature. */
public final class Stores implements AutoCloseable {
    public final Database db;
    public final SettingsStore settings;
    public final ProfileStore profiles;
    public final Answers answers;
    public final Resumes resumes;
    public final JobStore jobs;
    public final Reminders reminders;
    public final Applications applications;
    public final Insights insights;
    public final MailStore mail;
    public final Outreach outreach;
    public final Reports reports;

    public Stores(Path file) throws SQLException {
        db = new Database(file);
        settings = new SettingsStore(db);
        profiles = new ProfileStore(db);
        answers = new Answers(db);
        resumes = new Resumes(db, profiles, file.toAbsolutePath().getParent());
        jobs = new JobStore(db, settings, profiles);
        reminders = new Reminders(db);
        applications = new Applications(db, settings, jobs, reminders, resumes);
        insights = new Insights(db, jobs);
        outreach = new Outreach(db, applications, reminders, resumes, profiles);
        mail = new MailStore(db, applications);
        reports = new Reports(db);
    }

    /** The numbers shown around the app. */
    public Map<String, Object> counts() throws SQLException {
        synchronized (db) {
            var m = applications.counts();
            m.put("boards", jobs.boardCount());
            m.put("tasks", reminders.open());
            m.put("inbox", mail.waiting());
            m.put("answers", answers.count());
            return m;
        }
    }

    @Override public void close() throws SQLException { db.close(); }
}
