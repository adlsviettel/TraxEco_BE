package com.trax.eco.factoryapi.controller;

import java.util.List;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.trax.eco.factoryapi.client.FactoryApiClient;
import com.trax.eco.factoryapi.client.FactoryApiClient.BinaryFile;
import com.trax.eco.factoryapi.config.FactoryApiProperties;
import com.trax.eco.factoryapi.security.FaAccess;
import com.trax.eco.factoryapi.security.FaAccess.FaForbiddenException;
import com.trax.eco.factoryapi.service.FaSyncService;
import com.trax.eco.security.annotation.CurrentUser;
import com.trax.eco.security.services.UserDetailsImpl;

/**
 * Tải tài liệu trực tiếp từ adidas khi người dùng bấm (luôn là bản mới nhất).
 * Sau khi tải ZIP, làm mới luôn tech spec của PO đó trong DB (chạy nền).
 */
@RestController
@RequestMapping("/api/factory-api/docs")
public class FaDocController {

    private static final String SAFE_ID = "^[A-Za-z0-9_\\-.]{1,40}$";

    private final FactoryApiClient client;
    private final FactoryApiProperties props;
    private final FaAccess access;
    private final FaSyncService sync;

    public FaDocController(FactoryApiClient client, FactoryApiProperties props, FaAccess access, FaSyncService sync) {
        this.client = client;
        this.props = props;
        this.access = access;
        this.sync = sync;
    }

    @GetMapping("/{poNumber}/zip")
    public ResponseEntity<byte[]> zip(@PathVariable String poNumber,
            @RequestParam(required = false) Boolean onlyP8N,
            @RequestParam(required = false) Boolean dispatch,
            @CurrentUser UserDetailsImpl user) {
        requireSafe(poNumber);
        access.requireView(user, FaAccess.PAGE_SPECS);
        if (Boolean.TRUE.equals(dispatch)) {
            if (!props.allowDispatch()) {
                throw new FaForbiddenException("dispatch=true (upload SFTP/S3 của adidas) đang bị chặn. Bật factory-api.allow-dispatch=true nếu thật sự cần.");
            }
            access.requireManageSync(user);
        }
        BinaryFile f = client.getTechDocZip(poNumber, onlyP8N, dispatch);
        sync.refreshOneQuietly(poNumber);
        return file(f);
    }

    @GetMapping("/p8n/{recipeId}")
    public ResponseEntity<byte[]> p8n(@PathVariable String recipeId, @CurrentUser UserDetailsImpl user) {
        requireSafe(recipeId);
        access.requireView(user, FaAccess.PAGE_SPECS);
        return file(client.getP8nPdf(recipeId));
    }

    private static void requireSafe(String id) {
        if (id == null || !id.matches(SAFE_ID)) {
            throw new IllegalArgumentException("Mã không hợp lệ: " + id);
        }
    }

    private static ResponseEntity<byte[]> file(BinaryFile f) {
        HttpHeaders h = new HttpHeaders();
        h.setContentType(f.contentType());
        h.setContentDisposition(ContentDisposition.attachment().filename(f.filename()).build());
        h.setContentLength(f.data().length);
        h.setAccessControlExposeHeaders(List.of(HttpHeaders.CONTENT_DISPOSITION));
        return ResponseEntity.ok().headers(h).body(f.data());
    }
}
