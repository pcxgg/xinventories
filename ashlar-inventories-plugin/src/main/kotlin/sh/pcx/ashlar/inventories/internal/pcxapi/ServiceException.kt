package sh.pcx.ashlar.inventories.internal.pcxapi

/**
 * Why an admin's request to the PCX service (`language download`, `report`) did not work. The
 * message is plain English for that admin. Never thrown by the start-up checks, which fail
 * silently.
 *
 * @property retryAfterSeconds seconds to wait before trying again; 0 unless [Kind.RATE_LIMITED]
 */
class ServiceException(
    val kind: Kind,
    message: String,
    val retryAfterSeconds: Long = 0
) : Exception(message, null, false, false) {

    /** What kind of failure, for the command's choice of message. */
    enum class Kind {
        /** No connection, a timeout, or the service had a problem of its own (5xx). */
        UNREACHABLE,

        /** The thing asked for does not exist. */
        NOT_FOUND,

        /** Too many reports; [retryAfterSeconds] says how long to wait. */
        RATE_LIMITED,

        /** The service refused the request (4xx). */
        REFUSED,

        /** The answer was not what the contract promises (a checksum, a size, a missing field). */
        BAD_ANSWER,

        /** The plugin was asked for something malformed before anything was sent. */
        INVALID
    }
}
