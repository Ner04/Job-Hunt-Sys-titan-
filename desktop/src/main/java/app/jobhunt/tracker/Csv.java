package app.jobhunt.tracker;

import java.util.ArrayList;
import java.util.List;

final class Csv {
    static String line(Object... cells) {
        var out = new ArrayList<String>();
        for (Object c : cells) {
            String s = c == null ? "" : c.toString();
            // A cell that starts like this would run as a formula in Excel.
            if (s.matches("(?s)[=+\\-@\\t\\r].*")) s = "'" + s;
            out.add(s.matches("(?s).*[\",\n\r].*") ? '"' + s.replace("\"", "\"\"") + '"' : s);
        }
        return String.join(",", out) + "\r\n";
    }

    static List<List<String>> parse(String s) {
        var out = new ArrayList<List<String>>();
        var row = new ArrayList<String>();
        var cell = new StringBuilder();
        boolean quoted = false;
        if (s.startsWith("\uFEFF")) s = s.substring(1);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (quoted) {
                if (c != '"') cell.append(c);
                else if (i + 1 < s.length() && s.charAt(i + 1) == '"') { cell.append('"'); i++; }
                else quoted = false;
            } else if (c == '"' && cell.isEmpty()) quoted = true;
            else if (c == ',') { row.add(cell.toString()); cell.setLength(0); }
            else if (c == '\n') { row.add(cell.toString()); cell.setLength(0); out.add(row); row = new ArrayList<>(); }
            else if (c != '\r') cell.append(c);
        }
        if (!cell.isEmpty() || !row.isEmpty()) { row.add(cell.toString()); out.add(row); }
        return out;
    }
}
