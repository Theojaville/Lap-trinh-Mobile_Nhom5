package com.prosumerchat.app.ui.avatar;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class CropTransformPolicyTest {

    @Test
    public void rotate90_wrapsAround360() {
        assertEquals(90, CropTransformPolicy.rotate90(0));
        assertEquals(180, CropTransformPolicy.rotate90(90));
        assertEquals(270, CropTransformPolicy.rotate90(180));
        assertEquals(0, CropTransformPolicy.rotate90(270));
    }

    @Test
    public void computeMinScale_coversCropSideAfterRotation() {
        // Ảnh ngang 2000x1000, khung cắt 500x500 -> scale tối thiểu = 0.5
        assertEquals(0.5f, CropTransformPolicy.computeMinScale(2000f, 1000f, 500f, 0), 0.001f);
        // Xoay 90° -> rộng hiệu dụng = 1000, cao = 2000 -> vẫn cần 0.5 để cạnh 1000 phủ 500
        assertEquals(0.5f, CropTransformPolicy.computeMinScale(2000f, 1000f, 500f, 90), 0.001f);
    }

    @Test
    public void clampOffset_preventsEmptyBorderGaps() {
        float minScale = CropTransformPolicy.computeMinScale(2000f, 1000f, 500f, 0);
        // Chưa phóng to -> chiều dọc vừa khít 500 (maxDy = 0), chiều ngang 1000 (maxDx = 250)
        float[] clamped1 = CropTransformPolicy.clampOffset(400f, 120f, 2000f, 1000f, 0, minScale, 500f);
        assertEquals(250f, clamped1[0], 0.01f);
        assertEquals(0f, clamped1[1], 0.01f);

        // Phóng to 2x -> 2000x1000 -> maxDx = 750, maxDy = 250
        float[] clamped2 = CropTransformPolicy.clampOffset(-900f, -300f, 2000f, 1000f, 0, minScale * 2f, 500f);
        assertEquals(-750f, clamped2[0], 0.01f);
        assertEquals(-250f, clamped2[1], 0.01f);
    }

    @Test
    public void computeCropRectInRotatedImage_staysWithinBoundsOnZoomAndEdgePan() {
        float[] rect = CropTransformPolicy.computeCropRectInRotatedImage(1000f, 2000f, 1.0f, 500f, 1000f, 500f);
        assertTrue(rect[0] >= 0f && rect[0] + rect[2] <= 1000f);
        assertTrue(rect[1] >= 0f && rect[1] + rect[2] <= 2000f);
        assertEquals(500f, rect[2], 0.01f);
    }
}
