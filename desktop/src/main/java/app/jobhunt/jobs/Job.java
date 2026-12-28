package app.jobhunt.jobs;

/** One opening as published by a job board, in the same shape whichever board it came from. */
public record Job(String source, String board, String extId, String company, String title,
                  String location, String url, String description, String posted) {}
