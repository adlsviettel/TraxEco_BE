package com.trax.eco.factoryapi.client;

/** Lỗi HTTP trả về từ adidas Factory API (hoặc mock). */
public class FaUpstreamException extends RuntimeException {

    private final int status;
    private final String body;

    public FaUpstreamException(int status, String body) {
        super("Factory API responded " + status);
        this.status = status;
        this.body = body;
    }

    public int getStatus() {
        return status;
    }

    public String getBody() {
        return body;
    }
}
