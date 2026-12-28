package app.jobhunt.server.common;

/** A problem the person can act on. The message is shown on screen; the code is for the app. */
public final class ApiError extends RuntimeException {
    public final int status;
    public final String code;

    public ApiError(int status, String code, String message) { super(message); this.status = status; this.code = code; }
}
