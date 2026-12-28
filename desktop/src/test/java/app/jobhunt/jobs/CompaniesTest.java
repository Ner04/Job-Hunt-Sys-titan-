package app.jobhunt.jobs;

import static org.junit.jupiter.api.Assertions.*;

import app.jobhunt.common.Settings;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

class CompaniesTest {
    @Test void putsWantedCompaniesFirst() throws Exception {
        var s = new ObjectMapper().readValue("{\"maxYears\":9,\"titleAllow\":[\"x\"],\"titleBlock\":[],\"locations\":[\"x\"],\"keywords\":{},\"dailySearch\":true,\"dailyTime\":\"09:00\",\"wanted\":[\"razorpay\"],\"types\":[\"Product-based\"],\"fields\":[\"Fintech\"]}", Settings.class);
        assertEquals(106, Companies.boost("razorpaysoftwareprivatelimited", s));
        assertEquals(3, Companies.boost("GitLab", s));
        assertEquals(0, Companies.boost("Never heard of it", s));
    }
}
