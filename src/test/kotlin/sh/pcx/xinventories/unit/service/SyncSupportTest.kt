package sh.pcx.xinventories.unit.service

import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.xinventories.internal.config.SyncMode
import sh.pcx.xinventories.internal.model.ConflictStrategy
import sh.pcx.xinventories.internal.service.SyncSupport

@DisplayName("SyncSupport")
class SyncSupportTest {

    @Test
    @DisplayName("only REDIS sync starts; the other modes are refused with the reason")
    fun onlyRedis() {
        assertNull(SyncSupport.modeError(SyncMode.REDIS))
        val notifyError = SyncSupport.modeError(SyncMode.MYSQL_NOTIFY)
        assertNotNull(notifyError)
        assertTrue(notifyError!!.contains("not implemented") && notifyError.contains("OFF"), notifyError)
        val messagingError = SyncSupport.modeError(SyncMode.PLUGIN_MESSAGING)
        assertNotNull(messagingError)
        assertTrue(messagingError!!.contains("removed") && messagingError.contains("OFF"), messagingError)
    }

    @Test
    @DisplayName("conflict strategies other than last-write-wins are warned about")
    fun conflictStrategies() {
        assertNull(SyncSupport.conflictWarning(ConflictStrategy.LAST_WRITE_WINS))
        ConflictStrategy.entries.filter { it != ConflictStrategy.LAST_WRITE_WINS }.forEach {
            assertNotNull(SyncSupport.conflictWarning(it), "$it")
        }
    }
}
