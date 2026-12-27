package app.jobhunt.server;

/** A problem the person can act on. The message is shown on screen; the code is for the app. */
final class ApiError extends RuntimeException {
    final int status;
    final String code;

    ApiError(int status, String code, String message) { super(message); this.status = status; this.code = code; }
}
