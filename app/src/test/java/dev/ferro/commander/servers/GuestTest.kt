package dev.ferro.commander.servers

import dev.ferro.commander.core.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/** A Samba share that needs no login. */
@RunWith(Parameterized::class)
class GuestTest(private val kind: String) {
    companion object {
        @JvmStatic @Parameterized.Parameters(name = "{0}") fun kinds() = listOf("SMB3", "SMB2")
    }

    @get:Rule val temp = TemporaryFolder()

    @Test fun copiesInBothDirections() {
        Servers.require()
        // The server has seen the owner of the other files by now.
        val served = Server.valueOf(kind)
        served.connect().close()
        val profile = RemoteProfile(Servers.host!!, "Public", port = served.ports[0], guest = true)
        SmbStorage.connect(profile, charArrayOf()).use { server ->
            val local = LocalStorage("local", "Local", temp.root)
            val files = FileStore(listOf(local, server))
            val source = local.root.child("guest-$kind.txt")
            local.create(source).use { it.write("round trip".toByteArray()) }
            local.setModified(source, 1_700_000_000_000)
            files.transfer(listOf(source), server.root, move = true)
            val copy = server.stat(server.root.child(source.name))!!
            assertEquals(10L, copy.size)
            assertEquals(1_700_000_000_000, copy.modified)
            files.transfer(listOf(copy.at), local.root, move = true)
            assertEquals("round trip", local.resolve(source).readText())
            assertNull(server.stat(copy.at))
        }
    }
}
