package app.jobhunt;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;
import java.util.Map;

@JsonIgnoreProperties(ignoreUnknown = true)
public record Settings(int maxYears, Double myYears, List<String> titleAllow, List<String> titleBlock, List<String> locations,
                       Map<String, Integer> keywords, boolean dailySearch, String dailyTime,
                       Boolean reminders, Boolean report, String reportTime, Boolean reportEmail, List<String> ignoreSenders) {

    /** Fills in anything missing from settings saved by an older version. */
    public Settings {
        if (myYears == null) myYears = 4.0;
        if (reminders == null) reminders = true;
        if (report == null) report = true;
        if (reportTime == null) reportTime = "21:00";
        if (reportEmail == null) reportEmail = false;
        if (ignoreSenders == null) ignoreSenders = List.of();
    }

    /** Throws IllegalArgumentException with a message fit for the screen. */
    void check() {
        if (maxYears < 0 || maxYears > 40 || myYears < 0 || myYears > 50) throw new IllegalArgumentException("Years of experience must be between 0 and 40.");
        if (titleAllow == null || titleAllow.isEmpty()) throw new IllegalArgumentException("Add at least one title word to look for.");
        if (locations == null || locations.isEmpty()) throw new IllegalArgumentException("Add at least one location.");
        if (titleBlock == null || keywords == null) throw new IllegalArgumentException("Settings are incomplete.");
        for (String t : new String[] {dailyTime, reportTime})
            if (t == null || !t.matches("([01]\\d|2[0-3]):[0-5]\\d")) throw new IllegalArgumentException("Use a 24-hour time such as 09:00.");
    }
}
