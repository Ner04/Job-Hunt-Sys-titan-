package app.jobhunt.server.recruiters;

import static org.junit.jupiter.api.Assertions.*;

import app.jobhunt.server.account.Keys;
import app.jobhunt.server.common.ApiError;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;

class RecruitersTest {
    private static final String HEAD = "name,company,title,email,location,source\n", WEB = ",https://acme.com/jobs\n";
    @TempDir Path dir;
    private Recruiters r;

    @BeforeEach void open() throws Exception { r = new Recruiters(dir.resolve("r.db"), new Keys(dir)); }
    @AfterEach void shut() throws Exception { r.close(); }

    private static String error(Executable e) { return assertThrows(ApiError.class, e).code; }
    @SuppressWarnings("unchecked") private List<Map<String, Object>> people(String user, String q) throws Exception { return (List<Map<String, Object>>) r.search(user, q).get("people"); }
    private long first(String user) throws Exception { return ((Number) people(user, "").getFirst().get("id")).longValue(); }
    private void many(int n) throws Exception {
        var s = new StringBuilder(HEAD);
        for (int i = 0; i < n; i++) s.append("Person,Acme,,p").append(i).append("@acme.com,Noida").append(WEB);
        assertEquals(List.of(), r.load(s.toString()));
    }

    @Test void tidiesEveryRowIntoOneFormat() throws Exception {
        assertEquals(List.of(), r.load("\uFEFF" + HEAD + "PRIYA  SHARMA,Acme,Technical Recruiter,Priya@Acme.com,noida" + WEB + "\"Rao, Dev\",ACME,,dev@acme.com,Pune,permission by email 1 Dec 2026\n"));
        r.grant("u", 30);
        for (var p : people("u", "")) r.show("u", ((Number) p.get("id")).longValue());
        assertEquals(List.of("Priya Sharma", "Rao, Dev"), people("u", "").stream().map(p -> p.get("name")).sorted().toList());
        assertEquals(List.of("Acme", "Acme"), people("u", "").stream().map(p -> p.get("company")).toList());
        assertEquals("priya@acme.com", people("u", "noida technical").getFirst().get("email"));
        assertEquals("Recruiter", people("u", "pune").getFirst().get("title"));
    }
    @Test void refusesRowsThatShouldNotBeKept() throws Exception {
        var bad = r.load(HEAD + "A,Acme,,a@gmail.com,Noida" + WEB + "B,Acme,,b@acme.com,Noida,https://www.linkedin.com/in/b\nC,Acme,,c@acme.com,Noida,\nD,Acme,,nonsense,Noida" + WEB + "E,Acme,,e@acme.com,Noida,a friend\n");
        assertEquals(5, bad.size());
        assertTrue(bad.get(0).startsWith("Row 2: this is a personal address"));
        assertTrue(people("u", "").isEmpty());
        assertThrows(IllegalArgumentException.class, () -> r.load("name,email\nA,a@acme.com\n"));
    }
    @Test void sameEmailIsUpdatedNotRepeated() throws Exception {
        r.load(HEAD + "Priya,Acme,,p@acme.com,Noida" + WEB);
        r.load(HEAD + "Priya,Beta,,P@acme.com,Noida" + WEB);
        assertEquals(List.of("Beta"), people("u", "").stream().map(p -> p.get("company")).toList());
    }
    @Test void emailsNeedThePlan() throws Exception {
        many(1);
        var p = people("u", "").getFirst();
        assertNull(p.get("name")); assertNull(p.get("email"));
        assertEquals("plan", error(() -> r.show("u", first("u"))));
        r.grant("u", 30); r.show("u", first("u"));
        assertEquals("p0@acme.com", people("u", "").getFirst().get("email"));
        assertNull(people("other", "").getFirst().get("email"));
        r.grant("u", 0); // what was already opened stays open
        assertNotNull(people("u", "").getFirst().get("email"));
    }
    @Test void countsEachContactOnceAndStopsAtTheDailyLimit() throws Exception {
        many(25); r.grant("u", 30);
        var ids = people("u", "").stream().map(p -> ((Number) p.get("id")).longValue()).toList();
        for (int i = 0; i < Recruiters.PER_DAY; i++) { r.show("u", ids.get(i)); r.show("u", ids.get(i)); }
        assertEquals((long) Recruiters.PER_MONTH - Recruiters.PER_DAY, ((Map<?, ?>) r.search("u", "").get("plan")).get("left"));
        assertEquals("limit", error(() -> r.show("u", ids.get(Recruiters.PER_DAY))));
    }
    @Test void removedPeopleStayOut() throws Exception {
        many(1);
        assertTrue(r.remove("P0@acme.com"));
        assertEquals(List.of("Row 2: this person asked to be left out"), r.load(HEAD + "Person,Acme,,p0@acme.com,Noida" + WEB));
        assertTrue(people("u", "").isEmpty());
    }
    @Test void twoReportsHideAnAddress() throws Exception {
        many(1);
        long id = first("a");
        assertEquals("not_shown", error(() -> r.wrong("a", id)));
        for (String u : List.of("a", "b")) { r.grant(u, 30); r.show(u, id); r.wrong(u, id); r.wrong(u, id); assertEquals(u.equals("a") ? 1 : 0, people("c", "").size()); }
        assertEquals(List.of("p0@acme.com"), r.summary().get("wrong"));
    }
    @Test void searchTreatsSymbolsAsText() throws Exception {
        many(1);
        assertEquals(0, people("u", "%").size());
        assertEquals(0, people("u", "' OR 1=1 --").size());
        assertEquals(1, people("u", "acme").size());
    }
}
