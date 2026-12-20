package tomoe;

/** A fatal error with a message suitable for a local diagnostic, without absolute paths. */
final class ScanFailure extends Exception {
    ScanFailure(String message) {
        super(message);
    }
}
