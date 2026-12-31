package net.gallerytheater;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The logic checks (sorting, ffmpeg's descriptions, EXIF, copying, the picture decoder, the sound's timing). */
public class LogicTest {
    @Test
    void everything() throws Exception {
        assertEquals(0, LocalTests.run(""), "logic checks failed (see the PASS/FAIL lines above)");
    }
}
