package sh.pcx.ashlar.inventories.unit.platform

import org.junit.jupiter.api.DisplayName
import sh.pcx.ashlar.inventories.testkit.DescriptorContract

/** The kit's descriptor contract on xInventories' plugin.yml. */
@DisplayName("Descriptor contract (plugin.yml)")
class DescriptorContractTest : DescriptorContract() {

    /** One jar for 1.20.5 to 26.3: the oldest server it supports reads api-version 1.20. */
    override fun apiVersion(): String = "1.20"
}
