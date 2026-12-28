// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.x7ucamera;

import static org.junit.Assert.*;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class LegacyCameraValuesTest {
    @Rule public final TemporaryFolder directory = new TemporaryFolder();

    private LegacyCameraValues values() {
        return new LegacyCameraValues(directory.getRoot().getPath());
    }

    private Path oldFile() {
        return directory.getRoot().toPath().resolve("shared_prefs")
                .resolve("com.oplus.camera_preferences_x7u_unlock.xml");
    }

    private void write(String xml) throws Exception {
        Files.createDirectories(oldFile().getParent());
        Files.writeString(oldFile(), xml);
    }

    @Test public void absenceRemainsAbsenceIncludingParentDirectory() throws Exception {
        var reader = values();
        for (var key : CameraSessionKeys.LEGACY) assertNull(reader.read(key, String.class));
        assertFalse(Files.exists(oldFile().getParent()));
        Files.createDirectory(oldFile().getParent());
        assertNull(values().read(CameraSessionKeys.CENTER, String.class));
        assertFalse(Files.exists(oldFile()));
    }

    @Test public void successfulReadPreservesBytesAndTimestampAndRejectsOtherKeys() throws Exception {
        write("<?xml version='1.0' encoding='utf-8' standalone='yes' ?><map>"
                + "<string name='pref_assist_center_indicator'>on</string>"
                + "<int name='pref_global_exposure_compensation_key_highPixel' value='-3'/>"
                + "<string name='pref_master_video_format_key'>log</string></map>");
        var before = Files.readAllBytes(oldFile());
        var time = Files.getLastModifiedTime(oldFile());
        var reader = values();
        assertEquals("on", reader.read(CameraSessionKeys.CENTER, String.class));
        assertEquals(-3, reader.read(CameraSessionKeys.HIGH_PIXEL_EV, Integer.class));
        assertEquals(-3, reader.read(CameraSessionKeys.HIGH_PIXEL_EV, int.class));
        assertNull(reader.read(CameraSessionKeys.HIGH_PIXEL_EV, String.class));
        assertNull(reader.read("pref_master_video_format_key", String.class));
        assertArrayEquals(before, Files.readAllBytes(oldFile()));
        assertEquals(time, Files.getLastModifiedTime(oldFile()));
    }

    @Test public void ignoresUnknownTypesOversizeAndDtdWithoutWritingBack() throws Exception {
        write("<map><other name='pref_assist_center_indicator'>on</other></map>");
        assertNull(values().read(CameraSessionKeys.CENTER, String.class));
        write("<map><string name='pref_assist_center_indicator'>" + "a".repeat(16 * 1024) + "</string></map>");
        assertNull(values().read(CameraSessionKeys.CENTER, String.class));
        write("<!DOCTYPE map><map><string name='pref_assist_center_indicator'>on</string></map>");
        assertNull(values().read(CameraSessionKeys.CENTER, String.class));
        assertTrue(Files.readString(oldFile()).startsWith("<!DOCTYPE map>"));
    }
}
