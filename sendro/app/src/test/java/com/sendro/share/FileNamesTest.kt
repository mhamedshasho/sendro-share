package com.sendro.share

import org.junit.Assert.assertEquals
import org.junit.Test

class FileNamesTest {
    @Test fun stripsPathSegments() { assertEquals("photo.jpg", sanitizeIncomingName("../../photo.jpg")) }
    @Test fun replacesUnsupportedCharacters() { assertEquals("my_file_.txt", sanitizeIncomingName("my:file?.txt")) }
    @Test fun suppliesFallbackForBlankName() { assertEquals("received_file", sanitizeIncomingName("../")) }
}
