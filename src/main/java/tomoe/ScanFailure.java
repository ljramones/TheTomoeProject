package tomoe;

/** A read or conversion error with a message suitable for a local diagnostic, without absolute paths. */
class ScanFailure extends Exception {
    ScanFailure(String message) {
        super(message);
    }
}
