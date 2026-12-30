package sh.pcx.ashlar.inventories.api;

/**
 * The storage cannot be reached, or a record in it cannot be read. It does not mean that there is nothing
 * stored: never hand out a fresh inventory because of it.
 */
public class StorageUnavailableException extends InventoriesApiException {

    private static final long serialVersionUID = 1L;

    /**
     * Made by Ashlar Inventories.
     *
     * @param message what went wrong, in English
     * @param cause   the error behind it
     */
    public StorageUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
