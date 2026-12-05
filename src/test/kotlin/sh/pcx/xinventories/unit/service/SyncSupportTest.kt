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
        for (mode in listOf(SyncMode.PLUGIN_MESSAGING, SyncMode.MYSQL_NOTIFY)) {
            val error = SyncSupport.modeError(mode)
            assertNotNull(error)
            assertTrue(error!!.contains("not implemented") && error.contains("OFF"), error)
        }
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
