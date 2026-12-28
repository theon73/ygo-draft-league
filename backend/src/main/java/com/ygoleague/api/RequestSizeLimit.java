package com.ygoleague.api;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Locale;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * A cap on request bodies (YGO-289). Spring limits multipart uploads (spring.servlet.multipart, a sleeve or mat) but
 * nothing else: a JSON body was read whole before any check ran, so a few 100 MB bodies sent at once ran the server out
 * of memory. Every request body here is far smaller: the largest, a pasted deck list, is at most 50,000 characters.
 * Admin tools get more room. Runs before sign-in (just after {@link OriginSecret}), so a body too large is refused
 * before anything reads it.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class RequestSizeLimit extends OncePerRequestFilter {

    static final long LIMIT = 1L << 20;          // 1 MB
    static final long ADMIN_LIMIT = 16L << 20;   // 16 MB, under /api/admin/

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String type = request.getContentType();
        if (type != null && type.toLowerCase(Locale.ROOT).startsWith("multipart/")) {   // limited by its own settings
            chain.doFilter(request, response);
            return;
        }
        long limit = request.getRequestURI().startsWith("/api/admin/") ? ADMIN_LIMIT : LIMIT;
        long length = request.getContentLengthLong();
        if (length > limit) {
            response.sendError(HttpServletResponse.SC_REQUEST_ENTITY_TOO_LARGE, "That request is too large");
            return;
        }
        // No length given (a chunked body): counted as it's read, and cut off past the limit.
        chain.doFilter(length < 0 ? new Capped(request, limit) : request, response);
    }

    /** A request whose body fails to read past {@code limit} bytes. */
    static final class Capped extends HttpServletRequestWrapper {
        private final long limit;
        private ServletInputStream in;

        Capped(HttpServletRequest request, long limit) {
            super(request);
            this.limit = limit;
        }

        @Override
        public ServletInputStream getInputStream() throws IOException {
            if (in == null) in = new CountingStream(super.getInputStream(), limit);
            return in;
        }
    }

    private static final class CountingStream extends ServletInputStream {
        private final ServletInputStream in;
        private final long limit;
        private long read;

        CountingStream(ServletInputStream in, long limit) {
            this.in = in;
            this.limit = limit;
        }

        private void count(long n) throws IOException {
            if (n > 0 && (read += n) > limit) throw new IOException("Request body over " + limit + " bytes");
        }

        @Override
        public int read() throws IOException {
            int b = in.read();
            if (b >= 0) count(1);
            return b;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int n = in.read(b, off, len);
            count(n);
            return n;
        }

        @Override
        public boolean isFinished() {
            return in.isFinished();
        }

        @Override
        public boolean isReady() {
            return in.isReady();
        }

        @Override
        public void setReadListener(ReadListener listener) {
            in.setReadListener(listener);
        }
    }
}
