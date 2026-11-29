package co.fumigaplagas.operations.domain;

/** Violacion de una regla del dominio operations. El adaptador REST traduce kind a HTTP (404, 409, 422). */
public final class OperationsException extends RuntimeException {
    public enum Kind { NOT_FOUND, CONFLICT, INVALID }

    private final Kind kind;
    private final String code;

    private OperationsException(Kind kind, String code, String message) {
        super(message);
        this.kind = kind;
        this.code = code;
    }

    public static OperationsException notFound(String code, String message) { return new OperationsException(Kind.NOT_FOUND, code, message); }
    public static OperationsException conflict(String code, String message) { return new OperationsException(Kind.CONFLICT, code, message); }
    public static OperationsException invalid(String code, String message) { return new OperationsException(Kind.INVALID, code, message); }

    public Kind kind() { return kind; }
    public String code() { return code; }
}
