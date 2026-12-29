package sh.pcx.ashlar.inventories.unit.config

import org.junit.jupiter.api.DisplayName
import sh.pcx.ashlar.inventories.internal.config.MessagesConfig
import sh.pcx.ashlar.inventories.internal.lang.LangGen
import sh.pcx.mortar.model.lang.BundleSource
import sh.pcx.mortar.testkit.MessagesContract

/** The kit's messages contract: every message renders in every shipped language with its placeholders. */
@DisplayName("Messages contract")
class MessagesContractTest : MessagesContract() {
    override fun bundle(): BundleSource<*> = LangGen.BUNDLE
    override fun bundledLanguages(): List<String> = MessagesConfig.BUNDLED_LANGUAGES
}
