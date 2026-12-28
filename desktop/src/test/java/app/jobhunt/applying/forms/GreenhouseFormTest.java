package app.jobhunt.applying.forms;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.Test;

class GreenhouseFormTest {
    @Test void readsTheQuestionsAGreenhouseFormAsks() throws Exception {
        var list = GreenhouseForm.parse(new ObjectMapper().readTree("""
                {"questions":[{"label":"First Name","required":true,"fields":[{"name":"first_name","type":"input_text","values":[]}]},
                 {"label":"Resume/CV","required":true,"fields":[{"name":"resume","type":"input_file"},{"name":"resume_text","type":"textarea"}]},
                 {"label":"Visa?","required":true,"fields":[{"name":"question_1","type":"multi_value_single_select","values":[{"label":"Yes","value":1},{"label":"No","value":0}]}]},
                 {"label":"Tools","required":false,"fields":[{"name":"question_2[]","type":"multi_value_multi_select","values":[{"label":"Kafka","value":7}]}]}],
                 "location_questions":[{"label":"Location","required":true,"fields":[{"name":"location","type":"input_text"}]},{"label":"Latitude","fields":[{"name":"latitude","type":"input_hidden"}]}],
                 "compliance":[{"type":"eeoc","questions":[{"label":"Gender","required":false,"fields":[{"name":"gender","type":"multi_value_single_select","values":[{"label":"Male","value":"1"}]}]}]}],"demographic_questions":null}"""));
        assertEquals(List.of("first_name", "resume", "question_1", "question_2", "location", "gender"), list.stream().map(Question::name).toList());
        assertEquals(List.of("text", "file", "one", "many", "text", "one"), list.stream().map(Question::kind).toList());
        assertEquals(List.of("Yes", "No"), list.get(2).options());
    }
}
