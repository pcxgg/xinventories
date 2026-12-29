package sh.pcx.ashlar.inventories.internal.config.settings

import sh.pcx.mortar.config.Comment
import sh.pcx.mortar.config.Default

/** `backup` in config.yml. */
data class BackupSection(
    @Comment("Enable automatic backups")
    @Default("true")
    val autoBackup: Boolean,

    @Comment("Interval in hours")
    @Default("24")
    val intervalHours: Int,

    @Comment("Maximum backups to keep (0 = unlimited)")
    @Default("7")
    val maxBackups: Int,

    @Comment("Compress backups")
    @Default("true")
    val compression: Boolean,

    @Comment("Backup directory")
    @Default("backups")
    val directory: String,
)
