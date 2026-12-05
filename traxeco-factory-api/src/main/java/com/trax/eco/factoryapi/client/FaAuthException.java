package com.trax.eco.factoryapi.client;

/** Lỗi khi gọi OAuth2 Token Endpoint (sai ClientId/Secret, sai scope/resource, hoặc tokenUrl lỗi). */
public class FaAuthException extends RuntimeException {

    private final int status;
    private final String errorCode;
    private final String rawBody;

    public FaAuthException(int status, String errorCode, String message, String rawBody) {
        super(message);
        this.status = status;
        this.errorCode = errorCode;
        this.rawBody = rawBody;
    }

    public int getStatus() {
        return status;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public String getRawBody() {
        return rawBody;
    }
}
