package vn.fpoly.coffee.util;



public final class ApiProblem extends RuntimeException {
    private static final long serialVersionUID = 1L;
    private final int status;

    private ApiProblem(int status, String message) {
        super(message);
        this.status = status;
    }

    public int status() { return status; }
    public static ApiProblem fail(int status, String message) { return new ApiProblem(status, message); }
}
