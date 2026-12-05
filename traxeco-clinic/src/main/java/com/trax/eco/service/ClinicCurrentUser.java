package com.trax.eco.service;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * Resolves the code of the user performing the current request.
 * Priority: authenticated JWT principal (set by AuthTokenFilter) -> explicit User-Id header -> "Admin".
 * The gateway does not inject a User-Id header and the FE never sends one, so without this every
 * created_by column would be written as "Admin".
 */
@Component
public class ClinicCurrentUser {

    public String resolve(String headerUserId) {
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth != null && auth.isAuthenticated() && auth.getName() != null
                    && !auth.getName().isBlank() && !"anonymousUser".equalsIgnoreCase(auth.getName())) {
                return truncate(auth.getName().trim());
            }
        } catch (Exception ignored) {
            // fall through to header
        }
        if (headerUserId != null && !headerUserId.isBlank()) {
            return truncate(headerUserId.trim());
        }
        return "Admin";
    }

    private String truncate(String s) {
        // created_by columns in clinic tables are nvarchar(20)
        return s.length() > 20 ? s.substring(0, 20) : s;
    }
}
