package com.sendro.share

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException

class TransferProtocolTest {
    private fun header(nameBytes: ByteArray, size: Long = 0L): DataInputStream {
        val bytes = ByteArrayOutputStream().also { buffer ->
            DataOutputStream(buffer).apply {
                writeInt(nameBytes.size)
                write(nameBytes)
                writeLong(size)
            }
        }.toByteArray()
        return DataInputStream(ByteArrayInputStream(bytes))
    }

    @Test fun readsUnicodeFileNamesAndZeroLengthFiles() {
        val parsed = readIncomingTransferHeader(header("تقرير-📄.txt".toByteArray(Charsets.UTF_8)))
        assertEquals("تقرير-📄.txt", parsed.name)
        assertEquals(0L, parsed.size)
    }

    @Test fun rejectsEmptyFileName() {
        assertThrows(IOException::class.java) {
            readIncomingTransferHeader(DataInputStream(ByteArrayInputStream(byteArrayOf(0, 0, 0, 0))))
        }
    }

    @Test fun rejectsFileNameLongerThanProtocolLimit() {
        assertThrows(IOException::class.java) {
            readIncomingTransferHeader(header(ByteArray(513) { 65 }))
        }
    }

    @Test fun acceptsFileNameAtMaximumProtocolLength() {
        val maximumName = "a".repeat(512)
        val parsed = readIncomingTransferHeader(header(maximumName.toByteArray(Charsets.UTF_8)))
        assertEquals(maximumName, parsed.name)
    }

    @Test fun acceptsMultibyteFileNameAt512ByteLimit() {
        val maximumUtf8Name = "é".repeat(256)
        val encoded = maximumUtf8Name.toByteArray(Charsets.UTF_8)
        assertEquals(512, encoded.size)

        val parsed = readIncomingTransferHeader(header(encoded))
        assertEquals(maximumUtf8Name, parsed.name)
    }

    @Test fun rejectsMultibyteFileNameAbove512ByteLimit() {
        val oversizedUtf8Name = "€".repeat(171)
        val encoded = oversizedUtf8Name.toByteArray(Charsets.UTF_8)
        assertEquals(513, encoded.size)

        assertThrows(IOException::class.java) {
            readIncomingTransferHeader(header(encoded))
        }
    }

    @Test fun rejectsNegativeFileNameLength() {
        val bytes = ByteArrayOutputStream().also { buffer ->
            DataOutputStream(buffer).writeInt(-1)
        }.toByteArray()
        assertThrows(IOException::class.java) {
            readIncomingTransferHeader(DataInputStream(ByteArrayInputStream(bytes)))
        }
    }

    @Test fun rejectsTruncatedFileName() {
        val bytes = byteArrayOf(0, 0, 0, 3, 65, 66)
        assertThrows(IOException::class.java) {
            readIncomingTransferHeader(DataInputStream(ByteArrayInputStream(bytes)))
        }
    }

    @Test fun rejectsMalformedUtf8FileName() {
        assertThrows(IOException::class.java) {
            readIncomingTransferHeader(header(byteArrayOf(0xC3.toByte(), 0x28)))
        }
    }

    @Test fun rejectsNegativeFileSize() {
        assertThrows(IOException::class.java) {
            readIncomingTransferHeader(header("file.bin".toByteArray(), -1L))
        }
    }

    @Test fun rejectsTruncatedFileSize() {
        val name = "file.bin".toByteArray()
        val bytes = ByteArrayOutputStream().also { buffer ->
            DataOutputStream(buffer).apply {
                writeInt(name.size)
                write(name)
                writeInt(0)
            }
        }.toByteArray()
        assertThrows(IOException::class.java) {
            readIncomingTransferHeader(DataInputStream(ByteArrayInputStream(bytes)))
        }
    }
}
