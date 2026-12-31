package app.jobhunt.applying.forms;

import app.jobhunt.applying.Browser;
import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/** An application form on one kind of job board. */
public interface Form {
    /** Opens the form and returns its questions, or null when the job is no longer open. */
    List<Question> open(String board, String id) throws IOException;
    /** True when the page really shows the answer afterwards. */
    boolean fill(Question q, String answer) throws IOException;
    void resume(Path file) throws IOException;
    /** Boxes the form insists on that are still empty. */
    List<String> missing() throws IOException;
    boolean submit() throws IOException;
    /** state: sent, person (a check that only a person may do), wrong (the form complained) or waiting. */
    JsonNode result() throws IOException;
    /** Some forms ask for the country next to the phone number. */
    default void country(String name) throws IOException { }

    static Form of(String source, Browser b) {
        return switch (source) {
            case "greenhouse" -> new GreenhouseForm(b);
            case "lever", "ashby" -> new PageForm(b, source);
            default -> throw new IllegalArgumentException("jobHunt cannot fill in this company's form yet.");
        };
    }
}
