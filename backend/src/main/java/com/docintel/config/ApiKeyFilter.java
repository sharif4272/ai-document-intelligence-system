package com.docintel.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Minimal API-key authentication for all {@code /api/**} endpoints.
 *
 * <p>The key is read from the {@code X-API-Key} header. For URLs the browser loads directly
 * (e.g. the original-file preview inside an iframe) an {@code apiKey} query parameter is also accepted.
 * When {@code app.security.api-key} is empty, the filter is disabled (local development).
 */
@Component
public class ApiKeyFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-API-Key";

    private final byte[] expectedKey;

    public ApiKeyFilter(AppProperties props) {
        String key = props.security().apiKey();
        this.expectedKey = (key == null || key.isBlank()) ? null : key.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        // Only protect the API; Swagger, health checks and CORS pre-flight requests stay open.
        return expectedKey == null
                || !request.getRequestURI().startsWith("/api/")
                || HttpMethod.OPTIONS.matches(request.getMethod());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String provided = request.getHeader(HEADER);
        if (provided == null) {
            provided = request.getParameter("apiKey");
        }
        // Constant-time comparison prevents timing attacks on the key.
        if (provided != null && MessageDigest.isEqual(expectedKey, provided.getBytes(StandardCharsets.UTF_8))) {
            chain.doFilter(request, response);
            return;
        }
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.getWriter().write("{\"title\":\"Unauthorized\",\"status\":401,"
                + "\"detail\":\"Missing or invalid X-API-Key header\"}");
    }
}
