package com.prosumerchat.app.ui.sharedmedia;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.prosumerchat.app.data.local.room.MessageEntity;
import com.prosumerchat.app.ui.sharedmedia.SharedMediaFilterPolicy.DocResult;
import com.prosumerchat.app.ui.sharedmedia.SharedMediaFilterPolicy.DocType;
import com.prosumerchat.app.ui.sharedmedia.SharedMediaFilterPolicy.FilterState;
import com.prosumerchat.app.ui.sharedmedia.SharedMediaFilterPolicy.LinkItem;
import com.prosumerchat.app.ui.sharedmedia.SharedMediaFilterPolicy.SortOrder;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

public class SharedMediaFilterPolicyTest {

    private static MessageEntity file(String id, String name, String mime, String senderId, String senderName,
                                      long ts, long size, boolean pinned) {
        MessageEntity m = new MessageEntity();
        m.setMessageId(id);
        m.setChatId("c1");
        m.setType("FILE");
        m.setFileName(name);
        m.setMimeType(mime);
        m.setSenderId(senderId);
        m.setSenderName(senderName);
        m.setTimestamp(ts);
        m.setFileSize(size);
        m.setDocPinned(pinned);
        return m;
    }

    private static List<String> ids(List<MessageEntity> list) {
        List<String> out = new ArrayList<>();
        for (MessageEntity m : list) {
            out.add(m.getMessageId());
        }
        return out;
    }

    @Test
    public void docTypeOf_extensionCaseInsensitive_thenMime_thenOther() {
        assertEquals(DocType.PDF, SharedMediaFilterPolicy.docTypeOf("BaoCao.PDF", null));
        assertEquals(DocType.WORD, SharedMediaFilterPolicy.docTypeOf("a.Docx", "application/octet-stream"));
        assertEquals(DocType.EXCEL, SharedMediaFilterPolicy.docTypeOf("bang.xlsx", null));
        assertEquals(DocType.POWERPOINT, SharedMediaFilterPolicy.docTypeOf("slide.PPTX", null));
        assertEquals(DocType.ZIP, SharedMediaFilterPolicy.docTypeOf("src.7z", null));
        // Không có đuôi -> dựa vào MIME
        assertEquals(DocType.PDF, SharedMediaFilterPolicy.docTypeOf("taiLieu", "Application/PDF"));
        assertEquals(DocType.WORD, SharedMediaFilterPolicy.docTypeOf(null,
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document"));
        assertEquals(DocType.ZIP, SharedMediaFilterPolicy.docTypeOf("archive", "application/zip"));
        // Không đuôi, không MIME, hoặc tệp ẩn ".pdf" -> Khác
        assertEquals(DocType.OTHER, SharedMediaFilterPolicy.docTypeOf("README", null));
        assertEquals(DocType.OTHER, SharedMediaFilterPolicy.docTypeOf(".pdf", ""));
        assertEquals(DocType.OTHER, SharedMediaFilterPolicy.docTypeOf("ghichu.txt", "text/plain"));
    }

    @Test
    public void normalizeQuery_stripsWildcardsAccentsAndClamps() {
        assertEquals("bao cao", SharedMediaFilterPolicy.normalizeQuery("  Báo_Cáo%  "));
        assertEquals("duong", SharedMediaFilterPolicy.normalizeQuery("ĐƯỜNG"));
        assertEquals("", SharedMediaFilterPolicy.normalizeQuery(null));
        StringBuilder longText = new StringBuilder();
        for (int i = 0; i < 300; i++) {
            longText.append('a');
        }
        assertEquals(SharedMediaFilterPolicy.MAX_QUERY_LENGTH,
                SharedMediaFilterPolicy.normalizeQuery(longText.toString()).length());
    }

    @Test
    public void filterDocuments_typeSenderAndAccentInsensitiveQuery() {
        List<MessageEntity> src = Arrays.asList(
                file("1", "Báo cáo tháng.pdf", null, "u1", "An", 100, 10, false),
                file("2", "bang-luong.xlsx", null, "u2", "Bình", 200, 20, false),
                file("3", "baocao-cu.PDF", null, "u2", "Bình", 300, 30, false));

        DocResult pdf = SharedMediaFilterPolicy.filterDocuments(src,
                FilterState.initial().withDocType(DocType.PDF));
        assertEquals(Arrays.asList("3", "1"), ids(pdf.others));

        DocResult bySender = SharedMediaFilterPolicy.filterDocuments(src,
                FilterState.initial().withSender("u2"));
        assertEquals(Arrays.asList("3", "2"), ids(bySender.others));

        DocResult query = SharedMediaFilterPolicy.filterDocuments(src,
                FilterState.initial().withQuery("BAO CAO"));
        assertEquals(Arrays.asList("1"), ids(query.others));

        DocResult senderName = SharedMediaFilterPolicy.filterDocuments(src,
                FilterState.initial().withQuery("binh"));
        assertEquals(2, senderName.others.size());

        DocResult none = SharedMediaFilterPolicy.filterDocuments(src,
                FilterState.initial().withQuery("khong-co"));
        assertTrue(none.isEmpty());
    }

    @Test
    public void filterDocuments_pinnedFirstAndCappedAtTen() {
        List<MessageEntity> src = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            src.add(file("p" + i, "f" + i + ".pdf", null, "u1", "An", i, 1, true));
        }
        src.add(file("x", "x.pdf", null, "u1", "An", 1000, 1, false));
        DocResult r = SharedMediaFilterPolicy.filterDocuments(src, FilterState.initial());
        assertEquals(SharedMediaFilterPolicy.MAX_PINNED_DOCS, r.pinned.size());
        assertEquals("p11", r.pinned.get(0).getMessageId());
        // 2 tệp ghim vượt hạn mức rơi xuống danh sách thường, xếp theo thời gian
        assertEquals(Arrays.asList("x", "p1", "p0"), ids(r.others));
        assertTrue(SharedMediaFilterPolicy.canPinMore(9));
        assertFalse(SharedMediaFilterPolicy.canPinMore(10));
    }

    @Test
    public void sortOrders_nameAndSize() {
        List<MessageEntity> src = Arrays.asList(
                file("1", "beta.pdf", null, "u1", "An", 1, 500, false),
                file("2", "Alpha.pdf", null, "u1", "An", 2, 100, false),
                file("3", "Ánh.pdf", null, "u1", "An", 3, 900, false));
        assertEquals(Arrays.asList("2", "3", "1"), ids(SharedMediaFilterPolicy.filterDocuments(src,
                FilterState.initial().withSort(SortOrder.NAME)).others));
        assertEquals(Arrays.asList("3", "1", "2"), ids(SharedMediaFilterPolicy.filterDocuments(src,
                FilterState.initial().withSort(SortOrder.SIZE)).others));
        assertEquals(Arrays.asList("1", "2", "3"), ids(SharedMediaFilterPolicy.filterDocuments(src,
                FilterState.initial().withSort(SortOrder.OLDEST)).others));
    }

    @Test
    public void domainAndLinkFilter() {
        assertEquals("github.com", SharedMediaFilterPolicy.domainOf("https://www.GitHub.com/a/b?x=1"));
        assertEquals("example.org", SharedMediaFilterPolicy.domainOf("http://user@example.org:8080/p"));
        assertEquals("", SharedMediaFilterPolicy.domainOf(null));
        List<LinkItem> links = Arrays.asList(
                new LinkItem("https://github.com/x", "u1", "An", 1),
                new LinkItem("https://docs.google.com/d", "u2", "Bình", 2));
        assertEquals(1, SharedMediaFilterPolicy.filterLinks(links,
                FilterState.initial().withQuery("google")).size());
        assertEquals(1, SharedMediaFilterPolicy.filterLinks(links,
                FilterState.initial().withSender("u1")).size());
        assertEquals("https://docs.google.com/d", SharedMediaFilterPolicy.filterLinks(links,
                FilterState.initial()).get(0).url);
    }

    @Test
    public void filterState_clearKeepsSortAndSendersAreUnique() {
        FilterState s = FilterState.initial().withQuery("abc").withDocType(DocType.ZIP)
                .withSender("u1").withSort(SortOrder.SIZE);
        assertTrue(s.isFiltering());
        FilterState cleared = s.cleared();
        assertFalse(cleared.isFiltering());
        assertEquals(SortOrder.SIZE, cleared.sort);

        Map<String, String> senders = SharedMediaFilterPolicy.sendersOf(Arrays.asList(
                file("1", "a", null, "u1", "An", 1, 1, false),
                file("2", "b", null, "u1", "An", 2, 1, false),
                file("3", "c", null, "u2", " ", 3, 1, false)));
        assertEquals(2, senders.size());
        assertEquals("u2", senders.get("u2"));
    }
}
