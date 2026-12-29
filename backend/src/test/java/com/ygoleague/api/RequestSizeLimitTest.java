package com.ygoleague.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/** Request bodies are capped (YGO-289): a large JSON body was read whole before any check. */
class RequestSizeLimitTest {

    private final RequestSizeLimit filter = new RequestSizeLimit();

    @Test
    void aBodyOverTheLimitIsRefusedBeforeItIsRead() throws Exception {
        MockHttpServletResponse res = run(post("/api/decks/import/preview", new byte[(int) RequestSizeLimit.LIMIT + 1]));
        assertEquals(413, res.getStatus());
        assertEquals(200, run(post("/api/decks/import/preview", new byte[1000])).getStatus());
    }

    @Test
    void adminToolsGetMoreRoomAndUploadsTheirOwnLimit() throws Exception {
        assertEquals(200, run(post("/api/admin/bundles", new byte[(int) RequestSizeLimit.LIMIT + 1])).getStatus());
        MockHttpServletRequest upload = post("/api/me/cosmetics/mat/uploads", new byte[(int) RequestSizeLimit.LIMIT + 1]);
        upload.setContentType("multipart/form-data; boundary=x");
        assertEquals(200, run(upload).getStatus());
    }

    @Test
    void aBodyOfUnknownLengthIsCutOffPastTheLimit() throws Exception {
        MockHttpServletRequest chunked = new MockHttpServletRequest("POST", "/api/decks/import/preview") {
            @Override
            public long getContentLengthLong() {
                return -1;
            }
        };
        chunked.setContentType("application/json");
        chunked.setContent(new byte[(int) RequestSizeLimit.LIMIT + 1]);
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(chunked, new MockHttpServletResponse(), chain);
        var in = chain.getRequest().getInputStream();
        assertThrows(IOException.class, () -> in.readAllBytes());
    }

    private static MockHttpServletRequest post(String uri, byte[] body) {
        MockHttpServletRequest req = new MockHttpServletRequest("POST", uri);
        req.setContentType("application/json");
        req.setContent(body);
        return req;
    }

    private MockHttpServletResponse run(MockHttpServletRequest req) throws Exception {
        MockHttpServletResponse res = new MockHttpServletResponse();
        filter.doFilter(req, res, new MockFilterChain());
        return res;
    }
}
