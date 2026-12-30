package sh.pcx.ashlar.inventories.api;

/** Ashlar Inventories is not installed or not running. */
public class NotRunningException extends InventoriesApiException {

    private static final long serialVersionUID = 1L;

    /**
     * Made by Ashlar Inventories.
     *
     * @param message what went wrong, in English
     */
    public NotRunningException(String message) {
        super(message);
    }
}
