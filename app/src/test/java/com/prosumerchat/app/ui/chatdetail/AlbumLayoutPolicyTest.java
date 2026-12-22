package com.prosumerchat.app.ui.chatdetail;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class AlbumLayoutPolicyTest {

    @Test
    public void computeSingleImageSize_handlesLandscapeSquarePortraitAndExtremeTall() {
        int chatW = 1000;
        int chatH = 1500;

        // Ngang 1600x800 -> rộng 500 (50%), cao 250
        AlbumLayoutPolicy.SizePx landscape = AlbumLayoutPolicy.computeSingleImageSize(chatW, chatH, 1600, 800);
        assertEquals(500, landscape.widthPx);
        assertEquals(250, landscape.heightPx);
        assertFalse(landscape.croppedExtremeTall);

        // Vuông 1000x1000 -> rộng 500, cao 500
        AlbumLayoutPolicy.SizePx square = AlbumLayoutPolicy.computeSingleImageSize(chatW, chatH, 1000, 1000);
        assertEquals(500, square.widthPx);
        assertEquals(500, square.heightPx);
        assertFalse(square.croppedExtremeTall);

        // Dọc 900x1600 -> rộng 500, cao 889 <= 900 (60%)
        AlbumLayoutPolicy.SizePx portrait = AlbumLayoutPolicy.computeSingleImageSize(chatW, chatH, 900, 1600);
        assertEquals(500, portrait.widthPx);
        assertEquals(889, portrait.heightPx);
        assertFalse(portrait.croppedExtremeTall);

        // Rất dài 500x3000 (tỉ lệ 1:6 > 1:3) -> bị đánh dấu cắt xem trước, cao tối đa 900 (60%)
        AlbumLayoutPolicy.SizePx extreme = AlbumLayoutPolicy.computeSingleImageSize(chatW, chatH, 500, 3000);
        assertTrue(extreme.croppedExtremeTall);
        assertEquals(900, extreme.heightPx);
        assertEquals(300, extreme.widthPx);
    }

    @Test
    public void resolveAlbumLayoutType_andRecalcOnRecall() {
        assertEquals(AlbumLayoutPolicy.AlbumLayoutType.TWO_COLUMNS_3_2,
                AlbumLayoutPolicy.resolveAlbumLayoutType(2, false));
        assertEquals(AlbumLayoutPolicy.AlbumLayoutType.TWO_ROWS_1_1,
                AlbumLayoutPolicy.resolveAlbumLayoutType(2, true));
        assertEquals(AlbumLayoutPolicy.AlbumLayoutType.ONE_LEFT_TWO_RIGHT_1_1,
                AlbumLayoutPolicy.resolveAlbumLayoutType(3, false));
        assertEquals(AlbumLayoutPolicy.AlbumLayoutType.GRID_2X2_1_1,
                AlbumLayoutPolicy.resolveAlbumLayoutType(4, false));
        assertEquals(AlbumLayoutPolicy.AlbumLayoutType.GRID_2X2_OVERFLOW_1_1,
                AlbumLayoutPolicy.resolveAlbumLayoutType(7, false));
        assertEquals(3, AlbumLayoutPolicy.computeOverflowExtraCount(7));

        // Thu hồi 1 ảnh trong cụm 2 ảnh -> tự chuyển về SINGLE
        assertEquals(AlbumLayoutPolicy.AlbumLayoutType.SINGLE,
                AlbumLayoutPolicy.resolveAlbumLayoutType(1, false));
    }
}
