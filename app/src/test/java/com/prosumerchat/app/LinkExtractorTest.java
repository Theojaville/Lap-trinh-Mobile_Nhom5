package com.prosumerchat.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.prosumerchat.app.domain.LinkExtractor;

import org.junit.Test;

import java.util.List;

public class LinkExtractorTest {

    @Test
    public void extractUrls_findsMultipleUniqueLinksAndTrimsPunctuation() {
        String text = "Xem tài liệu tại https://cloudinary.com/documentation, và repo https://github.com/nhom5/app.";
        List<String> urls = LinkExtractor.extractUrls(text);

        assertEquals(2, urls.size());
        assertEquals("https://cloudinary.com/documentation", urls.get(0));
        assertEquals("https://github.com/nhom5/app", urls.get(1));
    }

    @Test
    public void extractUrls_noLinks_returnsEmptyList() {
        assertTrue(LinkExtractor.extractUrls("Chào cả nhóm").isEmpty());
        assertTrue(LinkExtractor.extractUrls(null).isEmpty());
    }
}
