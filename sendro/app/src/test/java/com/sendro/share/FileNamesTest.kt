package com.sendro.share

import org.junit.Assert.assertEquals
import org.junit.Test

class FileNamesTest {
    @Test fun stripsPathSegments() { assertEquals("photo.jpg", sanitizeIncomingName("../../photo.jpg")) }
    @Test fun replacesUnsupportedCharacters() { assertEquals("my_file_.txt", sanitizeIncomingName("my:file?.txt")) }
    @Test fun suppliesFallbackForBlankName() { assertEquals("received_file", sanitizeIncomingName("../")) }

    @Test fun preservesArabicIncomingFileNames() {
        assertEquals("تقرير-2026.pdf", sanitizeIncomingName("تقرير-2026.pdf"))
    }

    @Test fun stripsWindowsPathSegmentsFromIncomingNames() {
        assertEquals("photo.jpg", sanitizeIncomingName("C:\\Users\\Public\\photo.jpg"))
    }

    @Test fun makesWindowsReservedDeviceNamesPortable() {
        assertEquals("_CON.txt", sanitizeIncomingName("CON.txt"))
        assertEquals("_Lpt1.log", sanitizeIncomingName("Lpt1.log"))
        assertEquals("normal.txt", sanitizeIncomingName("normal.txt"))
    }

    @Test fun removesAmbiguousTrailingDotsAndSpaces() {
        assertEquals("report", sanitizeIncomingName("report... "))
        assertEquals("received_file", sanitizeIncomingName("... "))
    }

    @Test fun encodesUnicodeFileNamesAsUtf8() {
        assertEquals("ملف.txt", String(encodeTransferFileName("ملف.txt"), Charsets.UTF_8))
    }

    @Test fun rejectsMalformedUtf8FileNames() {
        org.junit.Assert.assertThrows(java.nio.charset.CharacterCodingException::class.java) {
            decodeTransferFileName(byteArrayOf(0xC3.toByte(), 0x28))
        }
    }

    @Test fun rejectsFileNamesLongerThanProtocolLimit() {
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            encodeTransferFileName("a".repeat(513))
        }
    }

    @Test fun rejectsMalformedUnicodeBeforeUtf8Encoding() {
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            encodeTransferFileName("\uD800")
        }
    }

    @Test fun rejectsDecodedNamesOverProtocolLimit() {
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            decodeTransferFileName(ByteArray(513) { 0x61 })
        }
    }

    @Test fun decodesValidUtf8FileNames() {
        assertEquals("تقرير-2026.pdf", decodeTransferFileName("تقرير-2026.pdf".toByteArray(Charsets.UTF_8)))
    }

    @Test fun rejectsEmptyFileNames() {
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            encodeTransferFileName("")
        }
    }

    @Test fun readsValidIncomingTransferHeader() {
        val name = "تقرير.pdf".toByteArray(Charsets.UTF_8)
        val bytes = java.io.ByteArrayOutputStream().also { buffer ->
            java.io.DataOutputStream(buffer).apply {
                writeInt(name.size)
                write(name)
                writeLong(1234L)
            }
        }.toByteArray()

        val header = readIncomingTransferHeader(java.io.DataInputStream(bytes.inputStream()))
        assertEquals("تقرير.pdf", header.name)
        assertEquals(1234L, header.size)
    }

    @Test fun rejectsIncomingHeaderWithInvalidNameLength() {
        val bytes = java.io.ByteArrayOutputStream().also { buffer ->
            java.io.DataOutputStream(buffer).writeInt(513)
        }.toByteArray()
        org.junit.Assert.assertThrows(java.io.IOException::class.java) {
            readIncomingTransferHeader(java.io.DataInputStream(bytes.inputStream()))
        }
    }

    @Test fun rejectsIncomingHeaderWithMalformedUtf8() {
        val bytes = java.io.ByteArrayOutputStream().also { buffer ->
            java.io.DataOutputStream(buffer).apply {
                writeInt(2)
                write(byteArrayOf(0xC3.toByte(), 0x28))
                writeLong(1L)
            }
        }.toByteArray()
        org.junit.Assert.assertThrows(java.io.IOException::class.java) {
            readIncomingTransferHeader(java.io.DataInputStream(bytes.inputStream()))
        }
    }

    @Test fun rejectsIncomingHeaderWithNegativeSize() {
        val name = "file.txt".toByteArray(Charsets.UTF_8)
        val bytes = java.io.ByteArrayOutputStream().also { buffer ->
            java.io.DataOutputStream(buffer).apply {
                writeInt(name.size)
                write(name)
                writeLong(-1L)
            }
        }.toByteArray()
        org.junit.Assert.assertThrows(java.io.IOException::class.java) {
            readIncomingTransferHeader(java.io.DataInputStream(bytes.inputStream()))
        }
    }

    @Test fun rejectsTruncatedIncomingHeader() {
        val bytes = java.io.ByteArrayOutputStream().also { buffer ->
            java.io.DataOutputStream(buffer).apply {
                writeInt(4)
                write(byteArrayOf(0x61, 0x62))
            }
        }.toByteArray()
        org.junit.Assert.assertThrows(java.io.EOFException::class.java) {
            readIncomingTransferHeader(java.io.DataInputStream(bytes.inputStream()))
        }
    }

    @Test fun rejectsNegativeFileSize() {
        org.junit.Assert.assertFalse(canFitIncomingFile(-1, 1024L * 1024L * 1024L))
    }

    @Test fun requiresSafetyReserveAfterIncomingFile() {
        assertEquals(false, canFitIncomingFile(100L, STORAGE_SAFETY_RESERVE_BYTES + 99L))
        assertEquals(true, canFitIncomingFile(100L, STORAGE_SAFETY_RESERVE_BYTES + 100L))
    }

    @Test fun rejectsWhenAvailableStorageIsBelowReserve() {
        assertEquals(false, canFitIncomingFile(0L, STORAGE_SAFETY_RESERVE_BYTES - 1L))
    }
}
