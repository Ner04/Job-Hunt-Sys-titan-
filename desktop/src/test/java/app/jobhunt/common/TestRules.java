package app.jobhunt.common;

import static org.junit.jupiter.api.Assertions.*;

import app.jobhunt.common.TestRules;
import java.util.List;
import java.util.Map;

/** Search rules shared by the tests. */
public final class TestRules {
    public static final Settings RULES = new Settings(5, 4.0, List.of("engineer", "developer"), List.of("staff", "intern"), List.of("india", "pune"), Map.of("java", 4, "sql", 1), true, "09:00", null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null);
}
