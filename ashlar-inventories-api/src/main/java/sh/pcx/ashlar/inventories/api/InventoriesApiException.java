package sh.pcx.ashlar.inventories.api;

/** What this API throws, or fails a future with. */
public class InventoriesApiException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * Made by Ashlar Inventories.
     *
     * @param message what went wrong, in English
     */
    public InventoriesApiException(String message) {
        super(message);
    }

    /**
     * Made by Ashlar Inventories.
     *
     * @param message what went wrong, in English
     * @param cause   the error behind it
     */
    public InventoriesApiException(String message, Throwable cause) {
        super(message, cause);
    }
}
