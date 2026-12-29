package sh.pcx.ashlar.inventories.internal.config.settings

import sh.pcx.mortar.config.Comment
import sh.pcx.mortar.config.Default

/** `versioning` in config.yml. */
data class VersioningSection(
    @Default("true")
    val enabled: Boolean,

    @Comment("Maximum versions kept per player per group")
    @Default("10")
    val maxVersionsPerPlayer: Int,

    @Comment("Minimum seconds between versions (prevent spam)")
    @Default("300")
    val minIntervalSeconds: Int,

    @Comment("Auto-delete versions older than this (days)")
    @Default("7")
    val retentionDays: Int,

    @Comment("When to create versions")
    val triggerOn: VersioningTriggerOnSection,
)

/** `versioning.trigger-on` in config.yml. */
data class VersioningTriggerOnSection(
    @Default("true")
    val worldChange: Boolean,

    @Default("true")
    val disconnect: Boolean,

    @Default("true")
    val manual: Boolean,
)
