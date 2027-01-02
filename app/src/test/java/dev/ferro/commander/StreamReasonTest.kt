package dev.ferro.commander

import dev.ferro.commander.core.*
import java.io.IOException
import org.junit.Assert.*
import org.junit.Test

class StreamReasonTest {
    private fun text(e: Exception) = (describeStreamEnd(e) as UiText.Resource).id

    @Test fun everyReasonHasItsOwnText() {
        val texts = StreamGrants.End.entries.map { text(StreamGrants.Refused(it)) } + listOf(
            text(ConnectionLost(ErrorCode.CONNECTION_LOST, "Samba")),
            text(StorageError(ErrorCode.FILE_CHANGED_REFRESH)),
            text(StorageError(ErrorCode.SMB_LOGON_FAILURE)),
        )
        assertEquals(texts.size, texts.toSet().size)
        assertEquals(text(StorageError(ErrorCode.FILE_CHANGED_REFRESH)), text(StorageError(ErrorCode.FILE_LENGTH_CHANGED)))
        assertEquals(R.string.msg_stream_interrupted, text(IOException()))
        assertEquals(R.string.msg_stream_interrupted, text(ConnectionLost(ErrorCode.PROTOCOL_TIMEOUT, "SFTP")))
    }
}
