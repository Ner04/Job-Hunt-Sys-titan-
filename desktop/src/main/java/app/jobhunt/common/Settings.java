package app.jobhunt.common;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;
import java.util.Map;

@JsonIgnoreProperties(ignoreUnknown = true)
public record Settings(int maxYears, Double myYears, List<String> titleAllow, List<String> titleBlock, List<String> locations,
                       Map<String, Integer> keywords, boolean dailySearch, String dailyTime,
                       Boolean reminders, Boolean report, String reportTime, Boolean reportEmail, List<String> ignoreSenders,
                       List<String> roles, List<String> places, Double payNow, Double payLow, Double payHigh, List<String> types, List<String> fields, List<String> wanted,
                       Integer dailyCap, Boolean bell, Boolean warn, Boolean askPay, Boolean askPersonal, Boolean askLong, Map<String, Integer> caps) {

    /** Fills in anything missing from settings saved by an older version. */
    public Settings {
        if (myYears == null) myYears = 4.0;
        if (reminders == null) reminders = true;
        if (report == null) report = true;
        if (reportTime == null) reportTime = "21:00";
        if (reportEmail == null) reportEmail = false;
        if (ignoreSenders == null) ignoreSenders = List.of();
        if (roles == null) roles = List.of();
        if (places == null) places = List.of();
        if (types == null) types = List.of();
        if (fields == null) fields = List.of();
        if (wanted == null) wanted = List.of();
        if (dailyCap == null) dailyCap = 10;
        if (bell == null) bell = true;
        if (warn == null) warn = true;
        if (askPay == null) askPay = true;
        if (askPersonal == null) askPersonal = true;
        if (askLong == null) askLong = true;
        // Amazon turns down more than ten open applications at a time.
        if (caps == null) caps = Map.of("Amazon", 10);
    }

    /** Throws IllegalArgumentException with a message fit for the screen. */
    public void check() {
        if (maxYears < 0 || maxYears > 40 || myYears < 0 || myYears > 50) throw new IllegalArgumentException("Years of experience must be between 0 and 40.");
        if (titleAllow == null || titleAllow.isEmpty()) throw new IllegalArgumentException("Add at least one title word to look for.");
        if (locations == null || locations.isEmpty()) throw new IllegalArgumentException("Add at least one location.");
        if (titleBlock == null || keywords == null) throw new IllegalArgumentException("Settings are incomplete.");
        for (Double pay : new Double[] {payNow, payLow, payHigh}) if (pay != null && (pay < 0 || pay > 10_000)) throw new IllegalArgumentException("Write salaries in lakhs a year, such as 20.");
        if (payLow != null && payHigh != null && payHigh <= payLow) throw new IllegalArgumentException("The higher salary should be more than the lower one.");
        for (var c : caps.entrySet()) if (c.getKey().isBlank() || c.getValue() == null || c.getValue() < 1 || c.getValue() > 500) throw new IllegalArgumentException("Write each company limit as a name and a number, such as Amazon: 10.");
        if (dailyCap < 1 || dailyCap > 50) throw new IllegalArgumentException("Choose between 1 and 50 applications a day.");
        for (String t : new String[] {dailyTime, reportTime})
            if (t == null || !t.matches("([01]\\d|2[0-3]):[0-5]\\d")) throw new IllegalArgumentException("Use a 24-hour time such as 09:00.");
    }
}
